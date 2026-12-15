package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesMarketState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;

/**
 * 나무 게이트웨이 — 장 상태 코드 매핑 · 대표 종목 · 못 다루는 것들. 시세 · 캔들 · 환율의 세부 매핑은
 * {@code NamuQueryServiceImplTest} · {@code NamuCandleQueryTest} · {@code NamuFxRate*Test} 가 파사드를 거쳐 본다.
 */
class NamuSecuritiesGatewayTest {

    private static final long USER = 1L;

    private final NamuUpstreamFixture up = new NamuUpstreamFixture(USER);
    private final ManualClock clock = new ManualClock(1_000_000L);
    private final NamuSecuritiesGateway sut = up.gateway(clock);

    @ParameterizedTest(name = "국내 market_status {0} → {1}")
    @DisplayName("국내 장 상태 — 대표 종목(005930) 현재가의 market_status 를 나무 어휘로")
    @CsvSource({"0,PRE", "1,REGULAR", "2,AFTER", "A,SINGLE_PRICE", "C,HALTED", "D,BEFORE_OPEN",
        "E,CLOSED", "F,CLOSED", "X,CLOSED"})
    void krStatus(String code, SecuritiesMarketState expected) {
        NamuUpstreamFixture.respond(up.expect("/krstock/quote/v1/currentPrice")
                .andExpect(jsonPath("$.Input_0.iem_cd").value("005930"))
                .andExpect(jsonPath("$.Input_0.market_cd").value("KRX")),
            """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":{"stck_prpr":"70000","market_status":"%s"}}
            """.formatted(code));

        MarketStatus status = sut.getMarketStatus(USER, MarketRegion.KR);

        assertThat(status.market()).isEqualTo(MarketRegion.KR);
        assertThat(status.state()).isEqualTo(expected);
        // 나무엔 장 일정 API 가 없다 — 상태만 채운다.
        assertThat(status.regularOpen()).isNull();
        assertThat(status.asOf()).isNotNull();
        up.server.verify();
    }

    @ParameterizedTest(name = "미국 marketperiod_cls {0} → {1}")
    @DisplayName("미국 장 상태 — 대표 종목(AAPL) 현재가의 marketperiod_cls · 모르는 값은 null")
    @CsvSource(value = {"0,PRE", "1,REGULAR", "2,AFTER", "3,DAYTIME", "9,"}, nullValues = "")
    void usStatus(String code, SecuritiesMarketState expected) {
        NamuUpstreamFixture.respond(up.expect("/gbstock/quote/v1/current")
                .andExpect(jsonPath("$.Input_0.iem_cd").value("AAPL")),
            """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":{"trdprc":"185.70","marketperiod_cls":"%s"}}
            """.formatted(code));

        assertThat(sut.getMarketStatus(USER, MarketRegion.US).state()).isEqualTo(expected);
    }

    @Test
    @DisplayName("시세 — 마스터에 없는 종목은 상류를 부르지 않고 건너뛴다(실패로 세지 않는다)")
    void skipsUnaskable() {
        PriceBatch batch = sut.getPrices(USER, List.of(ResolvedInstrument.unresolved("NOPE")),
            new Deadline(clock.millis() + 4_000));

        assertThat(batch.quotes()).isEmpty();
        assertThat(batch.failed()).isZero();
        up.server.verify();
    }

    @Test
    @DisplayName("금현물(4c) — 금현물 현재가(goldCurrent)를 iem_cd 그대로 묻고 g 당 원화 시세로 옮긴다 · 장 상태는 없다")
    void goldPrice() {
        NamuUpstreamFixture.respond(up.expect("/krgold/quote/v1/goldCurrent")
                .andExpect(jsonPath("$.Input_0.iem_cd").value("M04020000")),
            """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":{"iem_cd":"M04020000","iem_nm":"금 99.99_1Kg",
             "stck_prpr":"152340","stck_prdy_clpr":"151000","prdy_vrss":"1340","prdy_vrss_sign":"2"}}
            """);

        PriceBatch batch = sut.getPrices(USER,
            List.of(new ResolvedInstrument("KRX_GOLD", "M04020000", "KR", "KRW", InstrumentKind.GOLD, "COMMODITY", null)),
            new Deadline(clock.millis() + 4_000));

        assertThat(batch.quotes()).singleElement().satisfies(q -> {
            assertThat(q.symbol()).isEqualTo("M04020000");
            assertThat(q.marketCode()).isEqualTo("KRX_GOLD");
            assertThat(q.price()).isEqualByComparingTo("152340");
            assertThat(q.previousClose()).isEqualByComparingTo("151000");
            assertThat(q.currency()).isEqualTo("KRW");
            assertThat(q.marketState()).isNull();
            assertThat(q.stale()).isFalse();
        });
        assertThat(sut.instrumentKinds()).containsExactlyInAnyOrder(InstrumentKind.STOCK, InstrumentKind.GOLD);
        up.server.verify();
    }

    @Test
    @DisplayName("금현물 — 전일 종가가 비면 등락폭 · 부호로 되짚는다(하락 5 → 현재가 + 폭) · 시세 블록이 없으면 실패로 센다")
    void goldPreviousCloseFallbackAndEmpty() {
        NamuUpstreamFixture.respond(up.expect("/krgold/quote/v1/goldCurrent"),
            """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":{"stck_prpr":"150000","prdy_vrss":"2000","prdy_vrss_sign":"5"}}
            """);
        NamuUpstreamFixture.respond(up.expect("/krgold/quote/v1/goldCurrent"),
            """
            {"rsp_cd":"00000","rsp_msg":"ok"}
            """);

        PriceBatch batch = sut.getPrices(USER, List.of(
                new ResolvedInstrument("KRX_GOLD", "M04020000", "KR", "KRW", InstrumentKind.GOLD),
                new ResolvedInstrument("KRX_GOLD", "M04020100", "KR", "KRW", InstrumentKind.GOLD)),
            new Deadline(clock.millis() + 4_000));

        assertThat(batch.quotes()).singleElement()
            .satisfies(q -> assertThat(q.previousClose()).isEqualByComparingTo("152000"));
        assertThat(batch.failed()).isEqualTo(1);
        up.server.verify();
    }

    @Test
    @DisplayName("캔들 — 마스터에 없는 종목은 400(시세와 달리 빈 차트로 얼버무리지 않는다)")
    void candlesNeedMaster() {
        assertThatThrownBy(() -> sut.getCandles(USER, ResolvedInstrument.unresolved("ZZZ"),
            new CandleQuery("ZZZ", CandleInterval.DAY_1, 10, null, null)))
            .isInstanceOf(InvalidValueException.class)
            .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_SYMBOL_INVALID);
        assertThat(sut.candleIntervals()).contains(CandleInterval.WEEK_1);
    }

    @Test
    @DisplayName("환율 — 원화가 아닌 상대 통화 · 달러가 아닌 기준 통화는 상류에 나가지 않고 '못 구함'")
    void fxOnlyUsdKrw() {
        assertThat(sut.getExchangeRate(USER, "USD", "JPY")).isEqualTo(FxResult.MISSING);
        assertThat(sut.getExchangeRate(USER, "EUR", "KRW")).isEqualTo(FxResult.MISSING);
        up.server.verify();
    }

    @Test
    @DisplayName("4b — 마스터에 없는 종목의 상세는 국내 · 해외를 가를 수 없어 400 SEC_006(상류를 부르지 않는다)")
    void unresolvedQuoteRejected() {
        assertThatThrownBy(() -> sut.getQuote(USER, io.groo.damda.securities.service.dto.ResolvedInstrument
                .unresolved("NOPE")))
            .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_SYMBOL_INVALID);
    }
}
