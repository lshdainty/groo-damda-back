package io.groo.damda.toss.service;

import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesMarketState;
import io.groo.damda.toss.support.TossUpstreamFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static io.groo.damda.toss.support.TossUpstreamFixture.BASE;
import static io.groo.damda.toss.support.TossUpstreamFixture.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 토스 게이트웨이 — 진짜 토스 L1 · HTTP 클라이언트에 가짜 상류(문서 예시 고정 응답)를 붙여 본다.
 *
 * <p>지키는 것: 시세 다건 1콜 + 서버가 채우는 전일 종가(시장 날짜마다 종목당 1콜) · 캔들 커서 통과 · 환율 유효 기간 ·
 * 장 일정으로 계산하는 장 상태(세션 경계).
 */
class TossSecuritiesGatewayTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final TossUpstreamFixture up = new TossUpstreamFixture();
    /** 게이트웨이가 보는 "지금" — 유량 조절기 시계와 따로 민다. */
    private final ManualClock now = new ManualClock(at("2026-03-25T10:00:00+09:00"));
    private final TossSecuritiesGateway sut = new TossSecuritiesGateway(up.marketApi, up.marketInfoApi,
        new SecuritiesCacheProperties(), now);

    private static long at(String iso) {
        return java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli();
    }

    private void moveTo(String iso) {
        now.advance(at(iso) - now.millis());
    }

    /** 고정 응답 묶음에서 예시 하나를 꺼내 상류 본문으로. */
    private static String example(String operationId, String name) {
        JsonNode examples = MAPPER.readTree(TossUpstreamFixture.fixture(operationId));
        return MAPPER.writeValueAsString(examples.get(name));
    }

    private static final ResolvedInstrument SAMSUNG =
        new ResolvedInstrument("KOSPI", "005930", "KR", "KRW", InstrumentKind.STOCK);
    private static final ResolvedInstrument APPLE =
        new ResolvedInstrument("NAS", "AAPL", "US", "USD", InstrumentKind.STOCK);

    private Deadline later() {
        return new Deadline(now.millis() + 4_000);
    }

    private void expectPrices(String body) {
        up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/prices")))
            .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void expectDailyCandles(String symbol) {
        up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/candles")))
            .andExpect(queryParam("symbol", symbol))
            .andExpect(queryParam("interval", "1d"))
            .andExpect(queryParam("count", "3"))
            .andRespond(withSuccess(example("getCandles", "dailyCandles"), MediaType.APPLICATION_JSON));
    }

    @Nested
    @DisplayName("시세 + 전일 종가")
    class Prices {

        @Test
        @DisplayName("다건 1콜로 받고, 전일 종가는 일봉에서 '그 시장의 오늘이 아닌 가장 최근 봉' 의 종가를 채운다")
        void fillsPreviousClose() {
            expectPrices(example("getPrices", "krStock"));
            expectDailyCandles("005930");

            PriceBatch batch = sut.getPrices(USER, List.of(SAMSUNG), later());

            assertThat(batch.quotes()).singleElement().satisfies(q -> {
                assertThat(q.symbol()).isEqualTo("005930");
                assertThat(q.marketCode()).isEqualTo("KOSPI");
                assertThat(q.price()).isEqualByComparingTo("72000");
                // 일봉 3-25(오늘) · 3-24 중 오늘이 아닌 가장 최근 = 3-24 종가
                assertThat(q.previousClose()).isEqualByComparingTo("71600");
                assertThat(q.asOf()).isEqualTo("2026-03-25T10:00:00+09:00");
                assertThat(q.stale()).isFalse();
            });
            up.server.verify();
        }

        @Test
        @DisplayName("같은 시장 날짜엔 일봉을 다시 받지 않는다 — 날이 바뀌면 다시 받는다")
        void refetchesWhenMarketDateChanges() {
            expectPrices(example("getPrices", "krStock"));
            expectDailyCandles("005930");
            expectPrices(example("getPrices", "krStock"));
            expectPrices(example("getPrices", "krStock"));
            expectDailyCandles("005930");

            sut.getPrices(USER, List.of(SAMSUNG), later());
            moveTo("2026-03-25T15:00:00+09:00");
            sut.getPrices(USER, List.of(SAMSUNG), later());          // 같은 날 — 일봉 콜 없음
            moveTo("2026-03-26T09:10:00+09:00");
            PriceBatch nextDay = sut.getPrices(USER, List.of(SAMSUNG), later());

            // 3-26 기준으로는 3-25 봉이 '오늘이 아닌 가장 최근' 이다.
            assertThat(nextDay.quotes().get(0).previousClose()).isEqualByComparingTo("72000");
            up.server.verify();
        }

        @Test
        @DisplayName("오늘은 그 시장의 날짜로 가른다 — 미국 종목은 뉴욕 날짜(한국 날짜로 가르면 오늘 봉을 전일로 집는다)")
        void usesMarketZone() {
            // 한국 3-26 01:00 = 뉴욕 3-25 12:00 — 뉴욕으로는 3-25 가 오늘이다.
            moveTo("2026-03-26T01:00:00+09:00");
            expectPrices(example("getPrices", "usStock"));
            up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/candles")))
                .andRespond(withSuccess("""
                    {"result":{"candles":[
                      {"timestamp":"2026-03-25T00:00:00-04:00","openPrice":"1","highPrice":"1","lowPrice":"1",
                       "closePrice":"185.70","volume":"1","currency":"USD"},
                      {"timestamp":"2026-03-24T00:00:00-04:00","openPrice":"1","highPrice":"1","lowPrice":"1",
                       "closePrice":"183.20","volume":"1","currency":"USD"}],"nextBefore":null}}
                    """, MediaType.APPLICATION_JSON));

            assertThat(sut.getPrices(USER, List.of(APPLE), later()).quotes()).singleElement()
                .satisfies(q -> assertThat(q.previousClose()).isEqualByComparingTo("183.20"));
        }

        @Test
        @DisplayName("차트 그룹이 429 면 남은 종목의 일봉은 부르지 않는다 — 가격은 그대로 낸다")
        void chartRateLimitStopsPreviousCloses() {
            expectPrices("""
                {"result":[{"symbol":"005930","timestamp":"t","lastPrice":"72000","currency":"KRW"},
                           {"symbol":"000660","timestamp":"t","lastPrice":"120000","currency":"KRW"}]}
                """);
            up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/candles")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
            up.server.expect(never(), requestTo(startsWith(BASE + "/api/v1/candles")));

            PriceBatch batch = sut.getPrices(USER, List.of(SAMSUNG,
                new ResolvedInstrument("KOSPI", "000660", "KR", "KRW", InstrumentKind.STOCK)), later());

            assertThat(batch.quotes()).extracting(PriceQuote::previousClose).containsExactly(null, null);
            assertThat(batch.quotes()).extracting(q -> q.price().toPlainString()).containsExactly("72000", "120000");
            assertThat(batch.rateLimited()).isFalse();
        }

        @Test
        @DisplayName("시세 자체가 429 면 묶음 전체를 유량 제한으로 알린다 · 응답에 없는 종목은 실패로 센다")
        void priceRateLimit() {
            up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/prices")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
            assertThat(sut.getPrices(USER, List.of(SAMSUNG), later()).rateLimited()).isTrue();
        }

        @Test
        @DisplayName("마스터에 없는 종목도 심볼로 묻는다(예전과 같다) · 예산이 지났으면 일봉을 부르지 않는다")
        void unresolvedAndBudget() {
            expectPrices("""
                {"result":[{"symbol":"0101N0","timestamp":"t","lastPrice":"10000","currency":"KRW"}]}
                """);

            PriceBatch batch = sut.getPrices(USER, List.of(ResolvedInstrument.unresolved("0101N0"),
                ResolvedInstrument.unresolved("ZZZ")), new Deadline(now.millis()));

            assertThat(batch.quotes()).singleElement().satisfies(q -> {
                assertThat(q.marketCode()).isNull();
                assertThat(q.previousClose()).isNull();
            });
            assertThat(batch.failed()).isEqualTo(1);
            up.server.verify();
        }
    }

    @Test
    @DisplayName("캔들 — 토스가 준 봉과 커서(nextBefore)를 그대로 옮긴다")
    void candles() {
        up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/candles")))
            .andExpect(queryParam("before", "c999"))
            .andExpect(queryParam("adjusted", "true"))
            .andRespond(withSuccess(example("getCandles", "dailyCandles"), MediaType.APPLICATION_JSON));

        CandlePage page = sut.getCandles(USER, SAMSUNG,
            new CandleQuery("005930", CandleInterval.DAY_1, 50, "c999", true));

        assertThat(page.candles()).hasSize(2);
        assertThat(page.candles().get(0).closePrice()).isEqualTo("72000");
        assertThat(page.nextCursor()).isEqualTo("2026-03-24T00:00:00+09:00");
        assertThat(sut.candleIntervals()).containsExactlyInAnyOrder(CandleInterval.MINUTE_1, CandleInterval.DAY_1);
    }

    @Test
    @DisplayName("환율 — 문서의 validUntil 까지 남은 시간을 싣는다 · 429 는 유량 제한으로")
    void exchangeRate() {
        moveTo("2026-03-25T09:30:30+09:00");
        up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/exchange-rate")))
            .andRespond(withSuccess(example("getExchangeRate", "usdToKrwUp"), MediaType.APPLICATION_JSON));
        up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/exchange-rate")))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        FxResult ok = sut.getExchangeRate(USER, "USD", "KRW");
        assertThat(ok.rate()).isEqualByComparingTo("1380.5");
        assertThat(ok.validFor()).isEqualTo(Duration.ofSeconds(30));

        up.clock.advance(5_000); // 조절기 벌점이 풀리게
        assertThat(sut.getExchangeRate(USER, "USD", "KRW")).isEqualTo(FxResult.RATE_LIMITED);
    }

    @Nested
    @DisplayName("장 상태 — 장 일정 + 지금 시각")
    class MarketStatusFromCalendar {

        private MarketStatus kr(String nowIso, String example) {
            moveTo(nowIso);
            up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/market-calendar/KR")))
                .andRespond(withSuccess(example("getKrMarketCalendar", example), MediaType.APPLICATION_JSON));
            MarketStatus status = sut.getMarketStatus(USER, MarketRegion.KR);
            up.server.verify();
            up.server.reset(); // 다음 시각을 같은 상류로 다시 묻는다(캐시는 파사드 몫이라 여기엔 없다)
            return status;
        }

        private MarketStatus us(String nowIso) {
            moveTo(nowIso);
            up.server.expect(once(), requestTo(startsWith(BASE + "/api/v1/market-calendar/US")))
                .andRespond(withSuccess(example("getUsMarketCalendar", "businessDay"), MediaType.APPLICATION_JSON));
            MarketStatus status = sut.getMarketStatus(USER, MarketRegion.US);
            up.server.verify();
            up.server.reset();
            return status;
        }

        @Test
        @DisplayName("국내 세션 경계 — 개장 전 · 프리 · 동시호가 · 정규 · 장 마감 동시호가 · 시간외 단일가 · 애프터 · 마감")
        void krBoundaries() {
            assertThat(kr("2026-03-25T07:59:59+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.BEFORE_OPEN);
            assertThat(kr("2026-03-25T08:00:00+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.PRE);
            assertThat(kr("2026-03-25T08:50:00+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.SINGLE_PRICE);
            assertThat(kr("2026-03-25T09:00:00+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.REGULAR);
            assertThat(kr("2026-03-25T15:19:59+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.REGULAR);
            assertThat(kr("2026-03-25T15:20:00+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.SINGLE_PRICE);
            assertThat(kr("2026-03-25T15:35:00+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.SINGLE_PRICE);
            assertThat(kr("2026-03-25T15:40:00+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.AFTER);
            assertThat(kr("2026-03-25T20:00:00+09:00", "businessDay").state()).isEqualTo(SecuritiesMarketState.CLOSED);
        }

        @Test
        @DisplayName("국내 — 정규장 시각 · 거래일 · 다음 거래일을 채운다")
        void krFields() {
            MarketStatus s = kr("2026-03-25T10:00:00+09:00", "businessDay");

            assertThat(s.market()).isEqualTo(MarketRegion.KR);
            assertThat(s.date()).isEqualTo("2026-03-25");
            assertThat(s.regularOpen()).isEqualTo("2026-03-25T09:00:00+09:00");
            assertThat(s.regularClose()).isEqualTo("2026-03-25T15:30:00+09:00");
            assertThat(s.nextBusinessDay()).isEqualTo("2026-03-26");
            assertThat(s.asOf()).isEqualTo("2026-03-25T10:00:00+09:00");
        }

        @Test
        @DisplayName("국내 휴장일 — 세션이 없어 마감 · NXT 프리가 없는 날은 08:30 이 개장 전")
        void krHolidayAndNoPre() {
            assertThat(kr("2026-05-05T10:00:00+09:00", "holidayToday").state()).isEqualTo(SecuritiesMarketState.CLOSED);
            assertThat(kr("2026-03-25T08:30:00+09:00", "nxtPreMarketHoliday").state())
                .isEqualTo(SecuritiesMarketState.BEFORE_OPEN);
        }

        @Test
        @DisplayName("미국 — 한국 낮은 주간거래, 한국 새벽은 전날 날짜의 정규장(이틀에 걸친 세션)")
        void usAcrossDates() {
            assertThat(us("2026-03-25T10:00:00+09:00").state()).isEqualTo(SecuritiesMarketState.DAYTIME);
            assertThat(us("2026-03-25T18:00:00+09:00").state()).isEqualTo(SecuritiesMarketState.PRE);
            MarketStatus night = us("2026-03-26T03:00:00+09:00");
            assertThat(night.state()).isEqualTo(SecuritiesMarketState.REGULAR);
            assertThat(night.date()).isEqualTo("2026-03-25");
            assertThat(us("2026-03-26T06:00:00+09:00").state()).isEqualTo(SecuritiesMarketState.AFTER);
        }
    }

    @Test
    @DisplayName("오프셋 없는 시각 · 숫자가 아닌 가격은 버린다(그 값만)")
    void toleratesGarbage() {
        assertThat(TossSecuritiesGateway.previousCloseOf(List.of(
                new io.groo.damda.toss.api.dto.TossMarketApiDto.Candle("bad", "1", "1", "1", "1", "1", "KRW"),
                new io.groo.damda.toss.api.dto.TossMarketApiDto.Candle("2026-03-24T00:00:00+09:00", "1", "1", "1",
                    "x", "1", "KRW"),
                new io.groo.damda.toss.api.dto.TossMarketApiDto.Candle("2026-03-23T00:00:00+09:00", "1", "1", "1",
                    "70000", "1", "KRW")),
            java.time.ZoneId.of("Asia/Seoul"), java.time.LocalDate.of(2026, 3, 25)))
            .isEqualByComparingTo("70000");
        assertThat(TossSecuritiesGateway.previousCloseOf(null, java.time.ZoneId.of("Asia/Seoul"),
            java.time.LocalDate.of(2026, 3, 25))).isNull();
        assertThat(Instant.ofEpochMilli(now.millis())).isNotNull();
    }
}
