package io.groo.damda.securities.service.cache;

import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 계좌 목록 캐시 — 증권사 × 사용자 키 · TTL · 같은 키 동시 요청은 상류 한 번(single-flight) · 비우기.
 */
public class SecuritiesAccountCacheTest {

    private static final long USER = 1L;
    private static final SecuritiesAccount TOSS_77 =
        new SecuritiesAccount(SecuritiesBroker.TOSS, "77", "123-45", "BROKERAGE", null);

    private final ManualClock clock = new ManualClock(0);
    private final SecuritiesCacheProperties properties = new SecuritiesCacheProperties();
    private final SecuritiesAccountCache sut = new SecuritiesAccountCache(properties, clock);

    /** 부른 횟수를 세는 상류. */
    private static final class Upstream implements Supplier<List<SecuritiesAccount>> {
        final AtomicInteger calls = new AtomicInteger();
        final List<SecuritiesAccount> answer;

        Upstream(SecuritiesAccount... answer) {
            this.answer = List.of(answer);
        }

        @Override
        public List<SecuritiesAccount> get() {
            calls.incrementAndGet();
            return answer;
        }
    }

    @Test
    @DisplayName("기본 TTL 은 300초 — 그 안은 상류를 다시 부르지 않고, 지나면 다시 부른다")
    void ttl() {
        Upstream upstream = new Upstream(TOSS_77);

        assertThat(sut.load(SecuritiesBroker.TOSS, USER, upstream)).containsExactly(TOSS_77);
        clock.advance(299_999);
        assertThat(sut.load(SecuritiesBroker.TOSS, USER, upstream)).containsExactly(TOSS_77);
        assertThat(upstream.calls).hasValue(1);

        clock.advance(1);
        sut.load(SecuritiesBroker.TOSS, USER, upstream);
        assertThat(upstream.calls).as("TTL 이 지나면 다시 부른다").hasValue(2);
    }

    @Test
    @DisplayName("TTL 0 이하면 끈 것 — 매번 상류로")
    void disabled() {
        properties.setAccountListTtlSeconds(0);
        Upstream upstream = new Upstream(TOSS_77);

        sut.load(SecuritiesBroker.TOSS, USER, upstream);
        sut.load(SecuritiesBroker.TOSS, USER, upstream);

        assertThat(upstream.calls).hasValue(2);
    }

    @Test
    @DisplayName("키는 증권사 × 사용자 — 남의 목록 · 다른 증권사 목록을 내주지 않는다")
    void separatedByUserAndBroker() {
        SecuritiesAccount namu = new SecuritiesAccount(SecuritiesBroker.NAMU, "333", "333", "01", true);
        SecuritiesAccount other = new SecuritiesAccount(SecuritiesBroker.TOSS, "88", "999", "BROKERAGE", null);

        sut.load(SecuritiesBroker.TOSS, USER, new Upstream(TOSS_77));

        assertThat(sut.load(SecuritiesBroker.NAMU, USER, new Upstream(namu))).containsExactly(namu);
        assertThat(sut.load(SecuritiesBroker.TOSS, 2L, new Upstream(other))).containsExactly(other);
        assertThat(sut.load(SecuritiesBroker.TOSS, USER, new Upstream())).containsExactly(TOSS_77);
        assertThat(sut.size()).isEqualTo(3);
    }

    @Test
    @DisplayName("빈 목록도 기억한다(계좌 없는 연결은 정상) · null 은 빈 목록 · 돌려준 목록은 고칠 수 없다")
    void emptyAndImmutable() {
        Upstream empty = new Upstream();
        assertThat(sut.load(SecuritiesBroker.TOSS, USER, empty)).isEmpty();
        sut.load(SecuritiesBroker.TOSS, USER, empty);
        assertThat(empty.calls).hasValue(1);

        assertThat(sut.load(SecuritiesBroker.NAMU, USER, () -> null)).isEmpty();
        assertThatThrownBy(() -> sut.load(SecuritiesBroker.TOSS, USER, empty).add(TOSS_77))
            .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("실패는 담지 않는다 — 다음 요청이 다시 부른다")
    void failureIsNotCached() {
        assertThatThrownBy(() -> sut.load(SecuritiesBroker.TOSS, USER, () -> {
            throw new IllegalStateException("상류 502");
        })).hasMessage("상류 502");

        Upstream upstream = new Upstream(TOSS_77);
        assertThat(sut.load(SecuritiesBroker.TOSS, USER, upstream)).containsExactly(TOSS_77);
        assertThat(upstream.calls).hasValue(1);
    }

    @Test
    @DisplayName("비우면 다음 요청이 상류를 다시 부른다 — 그 사용자 · 증권사만")
    void evict() {
        Upstream toss = new Upstream(TOSS_77);
        Upstream namu = new Upstream();
        sut.load(SecuritiesBroker.TOSS, USER, toss);
        sut.load(SecuritiesBroker.NAMU, USER, namu);

        sut.evict(USER, SecuritiesBroker.TOSS);
        sut.load(SecuritiesBroker.TOSS, USER, toss);
        sut.load(SecuritiesBroker.NAMU, USER, namu);

        assertThat(toss.calls).hasValue(2);
        assertThat(namu.calls).as("다른 증권사는 그대로").hasValue(1);
    }

    @Test
    @DisplayName("상류를 부르는 사이 비우면 그 결과는 담지 않는다 — 옛 키로 받은 목록이 비운 뒤에 들어앉지 않게")
    void evictDuringFlightDropsResult() {
        List<SecuritiesAccount> first = sut.load(SecuritiesBroker.TOSS, USER, () -> {
            sut.evict(USER, SecuritiesBroker.TOSS); // 재등록이 상류 호출 도중에 커밋됐다
            return List.of(TOSS_77);
        });
        assertThat(first).as("부른 요청 자신은 받은 값을 낸다").containsExactly(TOSS_77);

        Upstream next = new Upstream();
        assertThat(sut.load(SecuritiesBroker.TOSS, USER, next)).isEmpty();
        assertThat(next.calls).as("담기지 않았으니 다시 부른다").hasValue(1);
    }

    @Test
    @DisplayName("상류 안에서 같은 키로 다시 들어와도 멈추지 않는다(자기 자신을 기다리지 않는다)")
    void reentrantDoesNotDeadlock() {
        Upstream inner = new Upstream(TOSS_77);

        List<SecuritiesAccount> result = sut.load(SecuritiesBroker.TOSS, USER,
            () -> sut.load(SecuritiesBroker.TOSS, USER, inner));

        assertThat(result).containsExactly(TOSS_77);
        assertThat(inner.calls).hasValue(1);
    }

    @Test
    @DisplayName("같은 키 동시 세 요청 → 상류 1회, 셋 다 같은 목록 (보유 · 원화 · 달러 예수금이 한꺼번에 기본 계좌를 묻는 화면)")
    void singleFlight() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Supplier<List<SecuritiesAccount>> slow = () -> {
            calls.incrementAndGet();
            await(release);
            return List.of(TOSS_77);
        };

        List<List<SecuritiesAccount>> results = runConcurrently(3, release,
            () -> sut.load(SecuritiesBroker.TOSS, USER, slow));

        assertThat(calls).hasValue(1);
        assertThat(results).hasSize(3).allSatisfy(r -> assertThat(r).containsExactly(TOSS_77));
    }

    @Test
    @DisplayName("동시 요청 중 상류가 실패하면 기다리던 요청도 같은 예외를 받는다(감싸지 않는다) · 상류는 1회")
    void singleFlightSharesFailure() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        IllegalStateException boom = new IllegalStateException("자리를 못 얻었다");
        Supplier<List<SecuritiesAccount>> failing = () -> {
            calls.incrementAndGet();
            await(release);
            throw boom;
        };

        List<Throwable> errors = new ArrayList<>();
        runConcurrently(3, release, () -> {
            try {
                return sut.load(SecuritiesBroker.TOSS, USER, failing);
            } catch (RuntimeException e) {
                synchronized (errors) {
                    errors.add(e);
                }
                return List.of();
            }
        });

        assertThat(calls).hasValue(1);
        assertThat(errors).hasSize(3).allSatisfy(e -> assertThat(e).isSameAs(boom));
    }

    /**
     * {@code n} 개 스레드로 {@code task} 를 동시에 돌린다. 모든 스레드가 상류(latch)나 앞선 요청(join)에서 멈춘 것을 본 뒤
     * {@code release} 를 연다 — 그래야 셋이 정말로 겹친 것이다.
     */
    public static <T> List<T> runConcurrently(int n, CountDownLatch release, java.util.concurrent.Callable<T> task)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        List<Thread> threads = new ArrayList<>();
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    synchronized (threads) {
                        threads.add(Thread.currentThread());
                    }
                    return task.call();
                }));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline && !allParked(threads, n)) {
                Thread.onSpinWait();
            }
            release.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(5, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static boolean allParked(List<Thread> threads, int n) {
        synchronized (threads) {
            return threads.size() == n && threads.stream().allMatch(t ->
                t.getState() == Thread.State.WAITING || t.getState() == Thread.State.TIMED_WAITING);
        }
    }

    public static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch 시간 초과");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
