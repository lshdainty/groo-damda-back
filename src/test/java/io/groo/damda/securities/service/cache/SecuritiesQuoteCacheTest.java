package io.groo.damda.securities.service.cache;

import io.groo.core.exception.ExternalServiceException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.AbstractSecuritiesGateway;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 증권사 무관 시세 캐시(L2) — 신선 · 지난 값 · 상한 · 스냅샷 전용 · 429 묶음 중단 · 사용자 분리.
 *
 * <p>게이트웨이는 손으로 만든 가짜다 — 종목마다 1콜(나무 모양)을 공통 규칙({@link PerInstrumentPrices})으로 돌고, 무엇을
 * 물었는지 남긴다. 그래서 캐시가 "언제 상류를 안 부르는지" 를 상류 호출 기록으로 본다.
 */
class SecuritiesQuoteCacheTest {

    private static final long USER = 1L;

    private final ManualClock clock = new ManualClock(1_000_000L);
    private final SecuritiesCacheProperties properties = new SecuritiesCacheProperties();
    private final SecuritiesQuoteCache sut = new SecuritiesQuoteCache(properties, clock);

    /** 종목별 대본 — 값이 숫자 문자열이면 그 가격, 예외면 던진다, 없으면 못 구함(null). */
    static class ScriptedGateway extends AbstractSecuritiesGateway {
        final SecuritiesBroker broker;
        final ManualClock clock;
        final Map<String, Object> script = new HashMap<>();
        final List<String> called = new ArrayList<>();
        final List<Duration> budgets = new ArrayList<>();
        Function<List<ResolvedInstrument>, PriceBatch> whole;

        ScriptedGateway(SecuritiesBroker broker, ManualClock clock) {
            this.broker = broker;
            this.clock = clock;
        }

        @Override
        public SecuritiesBroker broker() {
            return broker;
        }

        @Override
        public PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline) {
            if (whole != null) {
                return whole.apply(instruments);
            }
            return PerInstrumentPrices.run(instruments, deadline, clock, (i, budget) -> {
                called.add(i.symbol());
                budgets.add(budget);
                Object r = script.get(i.symbol());
                if (r instanceof RuntimeException e) {
                    throw e;
                }
                return r == null ? null : new PriceQuote(i.symbol(), new BigDecimal((String) r), "KRW", null,
                    i.marketCode(), null, null, "t" + clock.millis(), false);
            });
        }
    }

    private final ScriptedGateway namu = new ScriptedGateway(SecuritiesBroker.NAMU, clock);

    private static List<ResolvedInstrument> refs(String... symbols) {
        return java.util.Arrays.stream(symbols)
            .map(s -> new ResolvedInstrument("KOSPI", s, "KR", "KRW", InstrumentKind.STOCK)).toList();
    }

    private void prices(String... kv) {
        for (int i = 0; i < kv.length; i += 2) {
            namu.script.put(kv[i], kv[i + 1]);
        }
    }

    private static BrokerRateLimitException limited() {
        return BrokerRateLimitException.rejectedUpstream(SecuritiesBroker.NAMU, new RuntimeException("429"));
    }

    private List<String> symbols(PriceBatch b) {
        return b.quotes().stream().map(PriceQuote::symbol).toList();
    }

    @Nested
    @DisplayName("신선 · 지난 값")
    class FreshAndStale {

        @Test
        @DisplayName("신선 기간(나무 20초) 안이면 상류를 안 부른다")
        void freshHit() {
            prices("A", "101");
            sut.load(namu, USER, refs("A"), true);
            clock.advance(19_000);

            assertThat(sut.load(namu, USER, refs("A"), true).quotes()).singleElement()
                .satisfies(q -> assertThat(q.stale()).isFalse());
            assertThat(namu.called).containsExactly("A");
        }

        @Test
        @DisplayName("토스는 신선 기간이 5초다 — 증권사마다 다른 건 이것뿐")
        void tossFreshIsShorter() {
            ScriptedGateway toss = new ScriptedGateway(SecuritiesBroker.TOSS, clock);
            toss.script.put("A", "101");
            sut.load(toss, USER, refs("A"), true);
            clock.advance(6_000);
            sut.load(toss, USER, refs("A"), true);

            assertThat(toss.called).containsExactly("A", "A");
        }

        @Test
        @DisplayName("새로 못 받은 종목은 600초 안의 지난 값을 stale=true 로 낸다 — 결과는 요청 순서")
        void servesStale() {
            prices("A", "101", "B", "102", "C", "103");
            sut.load(namu, USER, refs("A", "B", "C"), true);
            namu.called.clear();

            clock.advance(30_000);
            prices("A", "201", "C", "203");
            namu.script.put("B", new IllegalStateException("502"));
            PriceBatch batch = sut.load(namu, USER, refs("A", "B", "C"), true);

            assertThat(symbols(batch)).containsExactly("A", "B", "C");
            assertThat(batch.quotes()).extracting(q -> q.price().toPlainString()).containsExactly("201", "102", "203");
            assertThat(batch.quotes()).extracting(PriceQuote::stale).containsExactly(false, true, false);
            assertThat(batch.failed()).isEqualTo(1);
        }

        @Test
        @DisplayName("지난 값이 상한(600초)보다 오래됐으면 뺀다")
        void dropsTooOld() {
            prices("A", "101");
            sut.load(namu, USER, refs("A"), true);
            clock.advance(600_000);
            namu.script.put("A", limited());

            assertThat(sut.load(namu, USER, refs("A"), true).quotes()).isEmpty();
        }

        @Test
        @DisplayName("스냅샷용(allowStale=false)은 지난 값을 쓰지 않는다 — 신선 캐시와 새로 받은 값만")
        void freshOnly() {
            prices("A", "101", "B", "102");
            sut.load(namu, USER, refs("A", "B"), true);
            clock.advance(10_000);
            assertThat(sut.load(namu, USER, refs("A", "B"), false).quotes()).hasSize(2); // 아직 신선

            clock.advance(20_000);
            namu.script.put("A", limited());
            assertThat(sut.load(namu, USER, refs("A", "B"), false).quotes()).isEmpty();
            // 같은 상태에서 화면 경로는 지난 값을 낸다.
            assertThat(sut.load(namu, USER, refs("A", "B"), true).quotes()).hasSize(2);
        }
    }

    @Nested
    @DisplayName("묶음 규칙")
    class BatchRules {

        @Test
        @DisplayName("중간에 429 면 남은 종목은 상류를 부르지 않는다 — 종목마다 429 를 또 맞던 회귀")
        void stopsAfterRateLimit() {
            prices("A", "101", "C", "103", "D", "104");
            namu.script.put("B", limited());

            PriceBatch batch = sut.load(namu, USER, refs("A", "B", "C", "D"), true);

            assertThat(namu.called).containsExactly("A", "B");
            assertThat(symbols(batch)).containsExactly("A");
            assertThat(batch.rateLimited()).isTrue();
        }

        @Test
        @DisplayName("조절기가 자리를 못 줘도(우리가 안 부름) 같은 길")
        void selfThrottled() {
            prices("B", "102");
            namu.script.put("A", BrokerRateLimitException.selfThrottled(SecuritiesBroker.NAMU));

            assertThat(sut.load(namu, USER, refs("A", "B"), true).quotes()).isEmpty();
            assertThat(namu.called).containsExactly("A");
        }

        @Test
        @DisplayName("예산이 지나면 거기서 멈춘다 — 받은 건 캐시에 남아 다음 폴링이 이어 받는다")
        void stopsAtBudget() {
            properties.setPriceBatchBudgetMs(1_000);
            namu.script.put("A", "101");
            namu.script.put("B", "102");
            ScriptedGateway slow = new ScriptedGateway(SecuritiesBroker.NAMU, clock) {
                @Override
                public PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline) {
                    return PerInstrumentPrices.run(instruments, deadline, clock, (i, budget) -> {
                        called.add(i.symbol());
                        clock.advance(1_500); // 한 종목이 예산을 다 쓴다
                        return new PriceQuote(i.symbol(), BigDecimal.ONE, "KRW", null, i.marketCode(), null, null, "t", false);
                    });
                }
            };

            PriceBatch first = sut.load(slow, USER, refs("A", "B"), true);
            assertThat(first.overBudget()).isTrue();
            assertThat(symbols(first)).containsExactly("A");

            PriceBatch second = sut.load(slow, USER, refs("A", "B"), true);
            assertThat(slow.called).containsExactly("A", "B"); // A 는 캐시, B 만 이어 받았다
            assertThat(symbols(second)).containsExactly("A", "B");
        }

        @Test
        @DisplayName("자리 대기는 남은 예산을 넘지 않는다")
        void budgetPassedDown() {
            prices("A", "101");
            sut.load(namu, USER, refs("A"), true);

            assertThat(namu.budgets).singleElement()
                .satisfies(d -> assertThat(d).isPositive().isLessThanOrEqualTo(Duration.ofMillis(4_000)));
        }

        @Test
        @DisplayName("같은 종목이 두 번 오면 한 번만 묻고 한 번만 낸다")
        void dedupes() {
            prices("A", "101");

            assertThat(sut.load(namu, USER, refs("A", "A"), true).quotes()).hasSize(1);
            assertThat(namu.called).containsExactly("A");
        }

        @Test
        @DisplayName("게이트웨이가 통째로 실패하고 낼 것이 없으면 그 예외를 올린다 — 키 만료 안내가 사라지지 않게")
        void rethrowsWhenNothingToServe() {
            ScriptedGateway toss = new ScriptedGateway(SecuritiesBroker.TOSS, clock);
            toss.whole = list -> {
                throw new ExternalServiceException(DeskErrorCode.SECURITIES_AUTH_EXPIRED);
            };

            assertThatThrownBy(() -> sut.load(toss, USER, refs("A"), true))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_AUTH_EXPIRED);
        }

        @Test
        @DisplayName("통째로 실패해도 지난 값이 있으면 그걸 낸다 · 유량 제한은 던지지 않고 깃발로")
        void wholeFailureFallsBackToStale() {
            ScriptedGateway toss = new ScriptedGateway(SecuritiesBroker.TOSS, clock);
            toss.script.put("A", "101");
            sut.load(toss, USER, refs("A"), true);
            clock.advance(10_000);

            toss.whole = list -> {
                throw new IllegalStateException("502");
            };
            assertThat(sut.load(toss, USER, refs("A"), true).quotes()).singleElement()
                .satisfies(q -> assertThat(q.stale()).isTrue());

            toss.whole = list -> {
                throw limited();
            };
            clock.advance(700_000);
            PriceBatch limitedBatch = sut.load(toss, USER, refs("A"), true);
            assertThat(limitedBatch.quotes()).isEmpty();
            assertThat(limitedBatch.rateLimited()).isTrue();
        }
    }

    @Nested
    @DisplayName("키 · 상한")
    class Keys {

        @Test
        @DisplayName("사용자가 다르면 나눠 쓰지 않는다 — 남의 키로 받은 시세다")
        void perUser() {
            prices("A", "101");
            sut.load(namu, USER, refs("A"), true);
            sut.load(namu, USER + 1, refs("A"), true);

            assertThat(namu.called).containsExactly("A", "A");
        }

        @Test
        @DisplayName("증권사가 다르면 나눠 쓰지 않는다 — 탭마다 그 증권사 값을 보인다")
        void perBroker() {
            ScriptedGateway toss = new ScriptedGateway(SecuritiesBroker.TOSS, clock);
            toss.script.put("A", "999");
            prices("A", "101");
            sut.load(namu, USER, refs("A"), true);

            assertThat(sut.load(toss, USER, refs("A"), true).quotes()).singleElement()
                .satisfies(q -> assertThat(q.price()).isEqualByComparingTo("999"));
        }

        @Test
        @DisplayName("시장이 다르면 다른 종목이다 — 같은 티커가 여러 시장에 걸린다")
        void perMarket() {
            prices("SPY", "500");
            sut.load(namu, USER, List.of(new ResolvedInstrument("AMS", "SPY", "US", "USD", InstrumentKind.STOCK)), true);
            sut.load(namu, USER, List.of(new ResolvedInstrument("LSE", "SPY", "GB", "GBP", InstrumentKind.STOCK)), true);

            assertThat(namu.called).containsExactly("SPY", "SPY");
        }

        @Test
        @DisplayName("상한을 넘으면 지난 값으로도 못 쓸 것부터 걷고, 그래도 넘치면 비운다")
        void boundedEntries() {
            properties.setQuoteMaxEntries(2);
            prices("A", "1", "B", "2", "C", "3");
            sut.load(namu, USER, refs("A", "B"), true);
            assertThat(sut.size()).isEqualTo(2);

            clock.advance(601_000); // A · B 는 이제 쓸모없다
            sut.load(namu, USER, refs("C"), true);
            assertThat(sut.size()).isEqualTo(1);

            sut.load(namu, USER, refs("A"), true);
            sut.load(namu, USER, refs("B"), true); // 셋째 — 다 살아 있어 통째로 비우고 담는다
            assertThat(sut.size()).isEqualTo(1);
        }
    }
}
