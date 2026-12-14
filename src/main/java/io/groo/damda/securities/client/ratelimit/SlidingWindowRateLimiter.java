package io.groo.damda.securities.client.ratelimit;

import io.groo.damda.common.time.Sleeper;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 증권사 호출 유량 조절기 — 키({@link RateLimitKey})마다 <b>1초 슬라이딩 창</b>에 허용 건수를 센다.
 *
 * <h2>왜 필요한가</h2>
 * 나무는 AppKey 하나당 모든 REST 를 합쳐 초당 5건이 한도이고 올려 주지 않는다. 우리는 그 한도를 모른 채
 * 보유 종목마다 시세를 35ms 간격으로 연달아 불러서 6번째쯤부터 429({@code IGW42902})를 맞았다
 * (운영 ERROR 로그의 97%). 증권사 공식 SDK 는 같은 문제를 "1초 슬라이딩 창 초당 4회" 로 스스로 조절한다 —
 * 그 방식을 그대로 옮겼다. 고정 창(초 단위 버킷)이 아닌 이유: 0.9초에 4건 · 1.1초에 4건이면 고정 창으로는
 * 둘 다 통과인데 실제 0.2초 사이에 8건이 나가 한도를 넘는다.
 *
 * <h2>규칙</h2>
 * <ul>
 *   <li>{@link #acquire} — 자리가 날 때까지 <b>최대 maxWait</b> 만 기다린다. 그 안에 자리가 날 수 없다는 게
 *       보이면(창이 꽉 찼거나 벌점 중) 기다리지 않고 바로 false 다. 무한 대기는 없다 — 톰캣 스레드를 붙잡는다.</li>
 *   <li>{@link #penalize} — 상류가 429 를 줬으면 그 키를 한동안 막는다. 공식 안내가 "즉시 재시도하지 말라" 다.
 *       우리 창이 비어 있어도 상류의 창은 우리와 어긋나 있을 수 있어(다른 인스턴스 · 직전 재기동 · 시계 차이)
 *       429 는 "지금 상류가 막혔다" 는 확정 신호로 본다.</li>
 *   <li>키는 서로 독립이다. 한 사용자가 한도를 다 써도 다른 사용자는 그대로 부른다.</li>
 * </ul>
 *
 * <h2>메모리 구현인 이유</h2>
 * 운영 백엔드가 1대다. 인스턴스가 늘면 인스턴스마다 따로 세므로 실제 유량이 배수가 된다 — 그때 Redis 로 옮긴다.
 *
 * <p>오래 안 쓴 키는 {@link #IDLE_EVICT_AFTER} 뒤 정리한다(사용자 수만큼만 남는다).
 * 시계는 밖에서 받는다 — 테스트가 진짜로 자지 않고 창이 밀리는 것을 본다.
 */
public class SlidingWindowRateLimiter {

    /** 이만큼 아무 호출도 · 벌점도 없던 키는 지운다. 창(1초)보다 훨씬 길면 되고, 짧을수록 메모리가 빨리 준다. */
    static final Duration IDLE_EVICT_AFTER = Duration.ofMinutes(10);

    /** 정리를 도는 간격. 매 호출마다 전체를 훑지 않는다. */
    static final Duration SWEEP_INTERVAL = Duration.ofMinutes(1);

    private final int permitsPerWindow;
    private final long windowMillis;
    private final Clock clock;
    private final Sleeper sleeper;
    private final Map<RateLimitKey, Window> windows = new ConcurrentHashMap<>();
    private final AtomicLong nextSweepAt;

    /**
     * @param permitsPerWindow 창 하나 안에서 허용할 건수(1 이상)
     * @param window           창 길이
     */
    public SlidingWindowRateLimiter(int permitsPerWindow, Duration window, Clock clock, Sleeper sleeper) {
        if (permitsPerWindow < 1) {
            throw new IllegalArgumentException("permitsPerWindow 는 1 이상이어야 한다: " + permitsPerWindow);
        }
        if (window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("window 는 0 보다 길어야 한다: " + window);
        }
        this.permitsPerWindow = permitsPerWindow;
        this.windowMillis = window.toMillis();
        this.clock = clock;
        this.sleeper = sleeper;
        this.nextSweepAt = new AtomicLong(clock.millis() + SWEEP_INTERVAL.toMillis());
    }

    public int permitsPerWindow() {
        return permitsPerWindow;
    }

    /**
     * 자리 하나를 얻는다.
     *
     * @param maxWait 기다릴 수 있는 최대 시간. 0 이면 지금 자리가 있을 때만 true
     * @return 얻었으면 true — 호출해도 된다. false 면 <b>호출하지 말 것</b>(대기 예산 안에 자리가 안 나거나,
     *         기다리는 중 인터럽트됐다)
     */
    public boolean acquire(RateLimitKey key, Duration maxWait) {
        long start = clock.millis();
        sweepIfDue(start);
        long budget = maxWait == null || maxWait.isNegative() ? 0 : maxWait.toMillis();
        long deadline = start + budget;
        while (true) {
            Window w = windows.computeIfAbsent(key, k -> new Window());
            long waitMillis;
            synchronized (w) {
                if (w.retired) {
                    // 정리와 엇갈렸다 — 지도에서 빠진 창에 기록하면 새 창과 둘로 갈려 한도를 넘는다.
                    continue;
                }
                long now = clock.millis();
                w.refresh(now, windowMillis);
                long readyAt = w.readyAt(now, permitsPerWindow, windowMillis);
                if (readyAt <= now) {
                    w.grants.addLast(now);
                    w.lastTouched = now;
                    return true;
                }
                if (readyAt > deadline) {
                    // 기다려도 예산 안에 자리가 안 난다 — 기다리지 말고 바로 돌려준다.
                    return false;
                }
                waitMillis = readyAt - now;
            }
            // 잠은 잠금 밖에서 잔다 — 같은 키의 다른 호출이 판정을 받을 수 있게.
            try {
                sleeper.sleep(waitMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /**
     * 이 키를 {@code duration} 동안 막는다(이미 더 길게 막혀 있으면 그대로). 그 사이 {@link #acquire} 는
     * 대기 예산 안에서 풀리길 기다리거나 false 다.
     */
    public void penalize(RateLimitKey key, Duration duration) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            return;
        }
        while (true) {
            Window w = windows.computeIfAbsent(key, k -> new Window());
            synchronized (w) {
                if (w.retired) {
                    continue;
                }
                long now = clock.millis();
                w.refresh(now, windowMillis);
                w.blockedUntil = Math.max(w.blockedUntil, now + duration.toMillis());
                w.lastTouched = now;
                return;
            }
        }
    }

    /** 지금 들고 있는 키 수 — 정리가 도는지 테스트가 본다. */
    int trackedKeys() {
        return windows.size();
    }

    private void sweepIfDue(long now) {
        long due = nextSweepAt.get();
        if (now < due || !nextSweepAt.compareAndSet(due, now + SWEEP_INTERVAL.toMillis())) {
            return;
        }
        long idleMillis = IDLE_EVICT_AFTER.toMillis();
        windows.forEach((key, w) -> {
            synchronized (w) {
                if (w.isIdle(now, idleMillis)) {
                    w.retired = true;
                    windows.remove(key, w);
                }
            }
        });
    }

    /** 키 하나의 상태. 모든 접근은 이 객체로 잠근다. */
    private static final class Window {
        /** 창 안에서 내준 자리의 시각(오래된 것이 앞). */
        final ArrayDeque<Long> grants = new ArrayDeque<>();
        long blockedUntil;
        long lastTouched;
        boolean retired;

        /**
         * 창에서 밀려난 자리를 걷는다. 시계가 뒤로 갔으면(서버 시각 보정) 상태를 비운다 — 안 비우면
         * 미래 시각에 찍힌 자리 · 벌점이 남아 그 키가 시계가 따라잡을 때까지 통째로 막힌다.
         */
        void refresh(long now, long windowMillis) {
            if (now < lastTouched) {
                grants.clear();
                blockedUntil = 0;
            }
            while (!grants.isEmpty() && now - grants.peekFirst() >= windowMillis) {
                grants.pollFirst();
            }
        }

        /** 다음 자리가 나는 시각. 벌점이 끝나고 · 창에서 가장 오래된 자리가 빠지는 때 중 늦은 쪽. */
        long readyAt(long now, int permits, long windowMillis) {
            long at = Math.max(now, blockedUntil);
            if (grants.size() >= permits) {
                at = Math.max(at, grants.peekFirst() + windowMillis);
            }
            return at;
        }

        boolean isIdle(long now, long idleMillis) {
            return blockedUntil <= now && now - lastTouched >= idleMillis;
        }
    }
}
