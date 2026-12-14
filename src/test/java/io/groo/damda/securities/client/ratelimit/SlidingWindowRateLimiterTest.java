package io.groo.damda.securities.client.ratelimit;

import io.groo.damda.common.time.Sleeper;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 유량 조절기 — 1초 슬라이딩 창 · 대기 예산 · 벌점 · 키 독립 · 동시 호출.
 *
 * <p>시계는 손으로 민다({@link ManualClock}). 조절기가 자는 시간은 그 시계를 미는 것으로 대신해
 * 테스트가 진짜로 자지 않는다.
 */
class SlidingWindowRateLimiterTest {

    private static final RateLimitKey ALICE = RateLimitKey.of(SecuritiesBroker.NAMU, 1L);
    private static final RateLimitKey BOB = RateLimitKey.of(SecuritiesBroker.NAMU, 2L);
    private static final Duration NO_WAIT = Duration.ZERO;

    private final ManualClock clock = new ManualClock(1_000_000L);
    private final SlidingWindowRateLimiter limiter =
        new SlidingWindowRateLimiter(4, Duration.ofSeconds(1), clock, clock);

    @Test
    @DisplayName("창 안에서는 허용 건수까지만 — 다섯째는 거절")
    void limitsWithinWindow() {
        for (int i = 0; i < 4; i++) {
            assertThat(limiter.acquire(ALICE, NO_WAIT)).as("%d번째", i + 1).isTrue();
        }
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isFalse();
        assertThat(clock.slept()).isEmpty();
    }

    @Test
    @DisplayName("창이 밀리면 가장 오래된 자리가 빠진 만큼 다시 허용 — 고정 창이 아니라 슬라이딩")
    void slidesWindow() {
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isTrue();   // t=0
        clock.advance(300);
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isTrue();   // t=300
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isTrue();
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isTrue();
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isFalse();

        clock.advance(699);                                     // t=999 — 첫 자리가 아직 창 안
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isFalse();
        clock.advance(1);                                       // t=1000 — 첫 자리만 빠졌다
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isTrue();
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isFalse();  // 300 에 낸 셋은 아직 창 안
    }

    @Test
    @DisplayName("대기 예산 안에 자리가 나면 그만큼 기다렸다 true")
    void waitsWithinBudget() {
        for (int i = 0; i < 4; i++) {
            limiter.acquire(ALICE, NO_WAIT);
        }
        clock.advance(400);

        assertThat(limiter.acquire(ALICE, Duration.ofMillis(600))).isTrue();
        assertThat(clock.slept()).containsExactly(600L);
    }

    @Test
    @DisplayName("maxWait 를 넘어야 자리가 나면 자지 않고 바로 false — 무한 대기 없음")
    void failsFastBeyondBudget() {
        for (int i = 0; i < 4; i++) {
            limiter.acquire(ALICE, NO_WAIT);
        }

        assertThat(limiter.acquire(ALICE, Duration.ofMillis(999))).isFalse();
        assertThat(clock.slept()).isEmpty();
    }

    @Test
    @DisplayName("penalize — 창이 비어 있어도 벌점 동안 막고, 예산이 벌점보다 길면 풀릴 때까지 기다린다")
    void penalizeBlocksKey() {
        limiter.penalize(ALICE, Duration.ofMillis(2_000));

        assertThat(limiter.acquire(ALICE, Duration.ofMillis(1_200))).isFalse();
        assertThat(clock.slept()).isEmpty();

        clock.advance(1_000);
        assertThat(limiter.acquire(ALICE, Duration.ofMillis(1_200))).isTrue();
        assertThat(clock.slept()).containsExactly(1_000L);
    }

    @Test
    @DisplayName("penalize 는 더 긴 벌점을 짧은 것으로 줄이지 않는다 · 0 이하 벌점은 무시")
    void penaltyOnlyExtends() {
        limiter.penalize(ALICE, Duration.ofMillis(3_000));
        limiter.penalize(ALICE, Duration.ofMillis(500));
        limiter.penalize(BOB, Duration.ZERO);

        clock.advance(2_000);
        assertThat(limiter.acquire(ALICE, NO_WAIT)).isFalse();
        assertThat(limiter.acquire(BOB, NO_WAIT)).isTrue();
    }

    @Test
    @DisplayName("키는 서로 독립 — 한 사용자가 창을 다 쓰거나 벌점을 받아도 다른 사용자는 그대로")
    void keysAreIndependent() {
        for (int i = 0; i < 4; i++) {
            limiter.acquire(ALICE, NO_WAIT);
        }
        limiter.penalize(ALICE, Duration.ofSeconds(5));

        assertThat(limiter.acquire(BOB, NO_WAIT)).isTrue();
        assertThat(limiter.acquire(RateLimitKey.of(SecuritiesBroker.TOSS, 1L), NO_WAIT))
            .as("같은 사용자라도 증권사가 다르면 다른 키").isTrue();
        assertThat(limiter.acquire(new RateLimitKey(SecuritiesBroker.NAMU, 1L, "order"), NO_WAIT))
            .as("그룹이 다르면 다른 키").isTrue();
    }

    @Test
    @DisplayName("동시 호출 — 시계가 멈춘 채 32개가 한꺼번에 와도 창 안에서는 정확히 4개만 통과")
    void concurrentCallsRespectLimit() throws Exception {
        int threads = 32;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return limiter.acquire(ALICE, NO_WAIT);
                }));
            }
            start.countDown();
            int granted = 0;
            for (Future<Boolean> f : results) {
                if (f.get(5, TimeUnit.SECONDS)) {
                    granted++;
                }
            }
            assertThat(granted).isEqualTo(4);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시 대기 — 진짜 시계로 초당 2건 창에 6건이 기다리면 3개 창에 나눠 통과한다")
    void concurrentWaitersAreSpreadAcrossWindows() throws Exception {
        SlidingWindowRateLimiter real =
            new SlidingWindowRateLimiter(2, Duration.ofMillis(200), Clock.systemUTC(), Sleeper.THREAD);
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Long>> grantedAt = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                grantedAt.add(pool.submit(() -> {
                    start.await();
                    assertThat(real.acquire(ALICE, Duration.ofSeconds(2))).isTrue();
                    return System.currentTimeMillis();
                }));
            }
            long t0 = System.currentTimeMillis();
            start.countDown();
            long last = 0;
            for (Future<Long> f : grantedAt) {
                last = Math.max(last, f.get(5, TimeUnit.SECONDS));
            }
            // 6건 / 창당 2건 = 창 세 개 — 마지막은 적어도 창 두 개(400ms)가 지난 뒤다.
            assertThat(last - t0).isGreaterThanOrEqualTo(390L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("오래 안 쓴 키는 정리된다 — 벌점이 남은 키는 남긴다")
    void evictsIdleKeys() {
        limiter.acquire(ALICE, NO_WAIT);
        limiter.penalize(BOB, SlidingWindowRateLimiter.IDLE_EVICT_AFTER.multipliedBy(2));
        assertThat(limiter.trackedKeys()).isEqualTo(2);

        clock.advance(SlidingWindowRateLimiter.IDLE_EVICT_AFTER.plusSeconds(1).toMillis());
        limiter.acquire(RateLimitKey.of(SecuritiesBroker.NAMU, 3L), NO_WAIT); // 정리를 깨운다

        assertThat(limiter.trackedKeys()).as("ALICE 는 지워지고 BOB(벌점 중) · 새 키는 남는다").isEqualTo(2);
        assertThat(limiter.acquire(BOB, NO_WAIT)).as("벌점은 그대로").isFalse();
        assertThat(limiter.acquire(ALICE, NO_WAIT)).as("지워진 키는 새로 시작").isTrue();
    }

    @Test
    @DisplayName("시계가 뒤로 가면 그 키를 비운다 — 미래 시각의 자리 · 벌점이 키를 통째로 막지 않게")
    void clockGoingBackwardResetsKey() {
        Clock[] now = {Clock.fixed(Instant.ofEpochMilli(10_000), ZoneOffset.UTC)};
        Clock moving = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now[0].instant(); }
        };
        SlidingWindowRateLimiter l = new SlidingWindowRateLimiter(1, Duration.ofSeconds(1), moving, ms -> { });
        assertThat(l.acquire(ALICE, NO_WAIT)).isTrue();
        l.penalize(ALICE, Duration.ofHours(1));

        now[0] = Clock.fixed(Instant.ofEpochMilli(5_000), ZoneOffset.UTC);

        assertThat(l.acquire(ALICE, NO_WAIT)).isTrue();
    }

    @Test
    @DisplayName("기다리는 중 인터럽트되면 false 를 내고 인터럽트 표시를 남긴다")
    void interruptedWhileWaiting() {
        SlidingWindowRateLimiter l = new SlidingWindowRateLimiter(1, Duration.ofSeconds(1), clock, ms -> {
            throw new InterruptedException();
        });
        l.acquire(ALICE, NO_WAIT);
        try {
            assertThat(l.acquire(ALICE, Duration.ofSeconds(2))).isFalse();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("설정 검증 — 허용 건수 1 미만 · 0 이하 창은 거절")
    void rejectsBadConfig() {
        assertThatThrownBy(() -> new SlidingWindowRateLimiter(0, Duration.ofSeconds(1), clock, clock))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SlidingWindowRateLimiter(1, Duration.ZERO, clock, clock))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(limiter.permitsPerWindow()).isEqualTo(4);
    }
}
