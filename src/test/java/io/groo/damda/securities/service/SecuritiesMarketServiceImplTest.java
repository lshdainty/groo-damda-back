package io.groo.damda.securities.service;

import io.groo.core.exception.ExternalServiceException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.cache.SecuritiesQuoteCache;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.support.StockMasterStubs;
import io.groo.damda.securities.support.TestConnections;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
import io.groo.damda.securities.type.SecuritiesMarketState;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 파사드 — 마스터 해석 1회 · 선택 · 캔들 · 환율 · 장 상태 캐시. 시세 캐시 자체는 {@code SecuritiesQuoteCacheTest} 가 본다.
 */
class SecuritiesMarketServiceImplTest {

    private static final long USER = 1L;

    private final ManualClock clock = new ManualClock(1_000_000L);
    private final SecuritiesCacheProperties properties = new SecuritiesCacheProperties();
    private final StockMasterRepository repository = mock(StockMasterRepository.class);
    private final StockMasterStubs masters = new StockMasterStubs(repository);
    private SecuritiesGateway toss;
    private SecuritiesGateway namu;
    private SecuritiesMarketServiceImpl sut;

    private static SecuritiesGateway gateway(SecuritiesBroker broker, Set<CandleInterval> intervals) {
        SecuritiesGateway g = mock(SecuritiesGateway.class);
        given(g.broker()).willReturn(broker);
        given(g.capabilities()).willReturn(EnumSet.of(SecuritiesCapability.PRICES, SecuritiesCapability.CANDLES,
            SecuritiesCapability.EXCHANGE_RATE, SecuritiesCapability.MARKET_STATUS));
        given(g.candleIntervals()).willReturn(intervals);
        given(g.getPrices(anyLong(), anyList(), any())).willReturn(PriceBatch.of(List.of()));
        return g;
    }

    @BeforeEach
    void setUp() {
        toss = gateway(SecuritiesBroker.TOSS, Set.of(CandleInterval.MINUTE_1, CandleInterval.DAY_1));
        namu = gateway(SecuritiesBroker.NAMU,
            Set.of(CandleInterval.MINUTE_1, CandleInterval.DAY_1, CandleInterval.WEEK_1));
        build(SecuritiesBroker.TOSS, SecuritiesBroker.NAMU);
    }

    private void build(SecuritiesBroker primary, SecuritiesBroker... others) {
        SecuritiesGateways gateways = new SecuritiesGateways(List.of(toss, namu),
            TestConnections.service(primary, others));
        sut = new SecuritiesMarketServiceImpl(gateways, new SecuritiesQuoteCache(properties, clock),
            new StockMasterResolver(repository), properties, clock);
    }

    private void givenMaster(String symbol, StockMarket market, String currency) {
        masters.add(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
            market, symbol, null, null, symbol, symbol, StockSecurityType.STOCK, currency)));
    }

    @Nested
    @DisplayName("시세")
    class Prices {

        @Test
        @DisplayName("종목 마스터를 질의 1회로 풀어 해석된 종목으로 넘긴다 · 마스터에 없는 종목은 미해석으로 넘긴다")
        @SuppressWarnings("unchecked")
        void resolvesOnce() {
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            givenMaster("AAPL", StockMarket.NAS, "USD");

            sut.getPrices(USER, List.of(InstrumentRef.of("005930"), InstrumentRef.of("NAS", "AAPL"),
                InstrumentRef.of("NOPE")), null);

            verify(repository, times(1)).findAllActiveBySymbolIn(anyCollection());
            ArgumentCaptor<List<ResolvedInstrument>> captor = ArgumentCaptor.forClass(List.class);
            verify(toss).getPrices(eq(USER), captor.capture(), any());
            assertThat(captor.getValue()).containsExactly(
                new ResolvedInstrument("KOSPI", "005930", "KR", "KRW", InstrumentKind.STOCK, "STOCK", null),
                new ResolvedInstrument("NAS", "AAPL", "US", "USD", InstrumentKind.STOCK, "STOCK", null),
                ResolvedInstrument.unresolved("NOPE"));
        }

        @Test
        @DisplayName("미국 통합 시장 US — 마스터의 거래소를 해석 결과에 실어 게이트웨이로 넘긴다(응답 exchangeCode 의 출처)")
        @SuppressWarnings("unchecked")
        void carriesExchangeCode() {
            masters.add(StockMaster.derive(new io.groo.damda.stock.domain.StockMasterValues(StockMarket.US, "AAPL",
                "US0378331005", "애플", "NH", "APPLE INC", StockSecurityType.STOCK, "USD", "NASDAQ", 4, null, "KIS")));

            sut.getPrices(USER, List.of(InstrumentRef.of("US", "AAPL")), null);

            ArgumentCaptor<List<ResolvedInstrument>> captor = ArgumentCaptor.forClass(List.class);
            verify(toss).getPrices(eq(USER), captor.capture(), any());
            assertThat(captor.getValue()).containsExactly(
                new ResolvedInstrument("US", "AAPL", "US", "USD", InstrumentKind.STOCK, "STOCK", "NASDAQ"));
        }

        @Test
        @DisplayName("빈 목록이면 증권사를 고르지도 않는다 — 연결이 없어도 403 이 아니라 빈 목록")
        void emptySkipsSelection() {
            build(null);

            assertThat(sut.getPrices(USER, List.of(), null)).isEmpty();
            assertThat(sut.getFreshPrices(USER, List.of(), null)).isEmpty();
        }

        @Test
        @DisplayName("증권사를 지정하면 그 게이트웨이로, 스냅샷용은 지난 값 없이")
        void routesByBroker() {
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            given(namu.getPrices(eq(USER), anyList(), any())).willReturn(PriceBatch.of(List.of(new PriceQuote(
                "005930", new BigDecimal("70000"), "KRW", null, "KOSPI", null, SecuritiesMarketState.REGULAR, "t", false))));

            assertThat(sut.getFreshPrices(USER, List.of(InstrumentRef.of("005930")), SecuritiesBroker.NAMU))
                .singleElement().satisfies(q -> assertThat(q.price()).isEqualByComparingTo("70000"));
            verify(toss, never()).getPrices(anyLong(), anyList(), any());
        }

        @Test
        @DisplayName("자산 평가 증권사 — 시세와 환율을 둘 다 주는 기본 증권사(가격과 환율을 같은 곳으로 묶는다)")
        void valuationBroker() {
            assertThat(sut.valuationBroker(USER)).isEqualTo(SecuritiesBroker.TOSS);

            given(toss.capabilities()).willReturn(EnumSet.of(SecuritiesCapability.PRICES));
            assertThat(sut.valuationBroker(USER)).isEqualTo(SecuritiesBroker.NAMU);
        }
    }

    @Nested
    @DisplayName("금현물(4c)")
    class Gold {

        private static final String GOLD_1KG = "M04020000";
        private final ResolvedInstrument goldInstrument =
            new ResolvedInstrument("KRX_GOLD", GOLD_1KG, "KR", "KRW", InstrumentKind.GOLD, "COMMODITY", null);

        @BeforeEach
        void goldMaster() {
            masters.add(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(StockMarket.KRX_GOLD, GOLD_1KG,
                null, null, "금 99.99_1Kg", "Gold 99.99 1kg", StockSecurityType.COMMODITY, "KRW")));
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            given(namu.instrumentKinds()).willReturn(EnumSet.of(InstrumentKind.STOCK, InstrumentKind.GOLD));
            given(toss.instrumentKinds()).willReturn(EnumSet.of(InstrumentKind.STOCK));
            given(namu.getPrices(eq(USER), anyList(), any())).willReturn(PriceBatch.of(List.of(new PriceQuote(
                GOLD_1KG, new BigDecimal("152340"), "KRW", new BigDecimal("151000"), "KRX_GOLD", null, null, "t", false))));
        }

        @Test
        @DisplayName("KRX_GOLD 시장은 GOLD 로 풀려 금을 주는 증권사(나무)로 간다 — 주식은 기본 증권사(토스) 그대로")
        @SuppressWarnings("unchecked")
        void splitsByKind() {
            List<PriceQuote> quotes = sut.getPrices(USER,
                List.of(InstrumentRef.of("005930"), InstrumentRef.of(GOLD_1KG)), null);

            ArgumentCaptor<List<ResolvedInstrument>> toToss = ArgumentCaptor.forClass(List.class);
            ArgumentCaptor<List<ResolvedInstrument>> toNamu = ArgumentCaptor.forClass(List.class);
            verify(toss).getPrices(eq(USER), toToss.capture(), any());
            verify(namu).getPrices(eq(USER), toNamu.capture(), any());
            assertThat(toToss.getValue()).extracting(ResolvedInstrument::symbol).containsExactly("005930");
            assertThat(toNamu.getValue()).containsExactly(goldInstrument);
            assertThat(quotes).extracting(PriceQuote::symbol).contains(GOLD_1KG);
            // 한 사용자의 마스터 해석은 여전히 1회다.
            verify(repository, times(1)).findAllActiveBySymbolIn(anyCollection());
        }

        @Test
        @DisplayName("금을 주는 연결이 없으면 — 주식과 섞였으면 금만 빼고, 금만 물었으면 409")
        void noGoldBroker() {
            build(SecuritiesBroker.TOSS);

            assertThat(sut.getPrices(USER, List.of(InstrumentRef.of("005930"), InstrumentRef.of(GOLD_1KG)), null))
                .isEmpty(); // 토스 mock 은 빈 묶음 — 예외 없이 주식 경로는 끝까지 간다
            verify(toss).getPrices(eq(USER), anyList(), any());
            assertThatThrownBy(() -> sut.getPrices(USER, List.of(InstrumentRef.of(GOLD_1KG)), null))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
            verify(namu, never()).getPrices(anyLong(), anyList(), any());
        }

        @Test
        @DisplayName("증권사를 지정하면 그 증권사만 — 토스를 지정해 금을 물으면 409, 연결이 하나도 없으면 403")
        void designatedBroker() {
            assertThatThrownBy(() -> sut.getPrices(USER, List.of(InstrumentRef.of(GOLD_1KG)), SecuritiesBroker.TOSS))
                .isInstanceOf(InvalidValueException.class);
            assertThat(sut.getFreshPrices(USER, List.of(InstrumentRef.of(GOLD_1KG)), SecuritiesBroker.NAMU))
                .singleElement().satisfies(q -> {
                    assertThat(q.price()).isEqualByComparingTo("152340");
                    assertThat(q.marketCode()).isEqualTo("KRX_GOLD");
                });

            build(null);
            assertThatThrownBy(() -> sut.getPrices(USER, List.of(InstrumentRef.of(GOLD_1KG)), null))
                .isInstanceOf(ExternalServiceException.class);
        }

        @Test
        @DisplayName("한 종목 조회(캔들 등)는 금을 아직 받지 않는다 — 409 로 끊고 증권사를 부르지 않는다")
        void singleInstrumentRejectsGold() {
            assertThatThrownBy(() -> sut.getCandles(USER,
                new CandleQuery(GOLD_1KG, CandleInterval.DAY_1, 10, null, null), null))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
            verify(toss, never()).getCandles(anyLong(), any(), any());
        }
    }

    @Nested
    @DisplayName("환율 캐시")
    class Fx {

        @Test
        @DisplayName("성공은 설정값(10분) 동안 기억한다 — 증권사 유효 기간이 더 짧으면 그만큼만")
        void successTtl() {
            given(namu.getExchangeRate(USER, "USD", "KRW")).willReturn(FxResult.of(new BigDecimal("1383.5")));
            given(toss.getExchangeRate(USER, "USD", "KRW"))
                .willReturn(FxResult.of(new BigDecimal("1380.5"), Duration.ofSeconds(60)));

            ExchangeRate first = sut.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.NAMU);
            assertThat(first.rate()).isEqualByComparingTo("1383.5");
            assertThat(first.asOf()).isNotNull();
            sut.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.TOSS);

            clock.advance(61_000);
            sut.getExchangeRate(USER, "usd", "krw", SecuritiesBroker.NAMU); // 대소문자가 달라도 같은 키
            sut.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.TOSS);
            verify(namu, times(1)).getExchangeRate(anyLong(), any(), any());
            verify(toss, times(2)).getExchangeRate(anyLong(), any(), any());

            clock.advance(600_000);
            sut.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.NAMU);
            verify(namu, times(2)).getExchangeRate(anyLong(), any(), any());
        }

        @Test
        @DisplayName("못 구한 것은 1분, 429 는 5분 — 뜻이 다르니 쉬는 시간도 다르다")
        void failureAndRateLimitTtl() {
            given(namu.getExchangeRate(USER, "USD", "KRW")).willReturn(FxResult.MISSING);
            given(namu.getExchangeRate(USER + 1, "USD", "KRW")).willReturn(FxResult.RATE_LIMITED);

            assertThat(sut.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.NAMU).rate()).isNull();
            assertThat(sut.getExchangeRate(USER + 1, "USD", "KRW", SecuritiesBroker.NAMU).asOf()).isNull();
            clock.advance(61_000);
            sut.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.NAMU);     // 실패 기억이 풀렸다
            sut.getExchangeRate(USER + 1, "USD", "KRW", SecuritiesBroker.NAMU); // 429 백오프는 아직

            verify(namu, times(2)).getExchangeRate(USER, "USD", "KRW");
            verify(namu, times(1)).getExchangeRate(USER + 1, "USD", "KRW");
        }

        @Test
        @DisplayName("증권사가 던지면 담지 않고 올린다(키 만료 안내가 사라지지 않게) · 사용자끼리 안 나눈다")
        void throwsAreNotCached() {
            given(toss.getExchangeRate(USER, "USD", "KRW"))
                .willThrow(new ExternalServiceException(DeskErrorCode.SECURITIES_AUTH_EXPIRED))
                .willReturn(FxResult.of(BigDecimal.TEN));
            given(toss.getExchangeRate(USER + 1, "USD", "KRW")).willReturn(FxResult.of(BigDecimal.ONE));

            assertThatThrownBy(() -> sut.getExchangeRate(USER, "USD", "KRW", null))
                .isInstanceOf(ExternalServiceException.class);
            assertThat(sut.getExchangeRate(USER, "USD", "KRW", null).rate()).isEqualByComparingTo("10");
            assertThat(sut.getExchangeRate(USER + 1, "USD", "KRW", null).rate()).isEqualByComparingTo("1");
        }
    }

    @Nested
    @DisplayName("캔들")
    class Candles {

        private final CandleQuery daily = new CandleQuery("005930", CandleInterval.DAY_1, 200, null, null);

        @Test
        @DisplayName("같은 요청은 20초 캐시로 답한다 · 사용자 · 주기가 다르면 나눠 쓰지 않는다")
        void cached() {
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            given(toss.getCandles(anyLong(), any(), any())).willReturn(CandlePage.empty());

            sut.getCandles(USER, daily, null);
            sut.getCandles(USER, daily, null);
            sut.getCandles(USER + 1, daily, null);
            sut.getCandles(USER, new CandleQuery("005930", CandleInterval.MINUTE_1, 200, null, null), null);
            verify(toss, times(3)).getCandles(anyLong(), any(), any());

            clock.advance(20_000);
            sut.getCandles(USER, daily, null);
            verify(toss, times(4)).getCandles(anyLong(), any(), any());
        }

        @Test
        @DisplayName("주봉 — 기본(토스)이 못 그리면 그릴 수 있는 나무로 · 토스를 지정하면 400 SEC_014")
        void weeklyFallsBackOrRejects() {
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            given(namu.getCandles(anyLong(), any(), any())).willReturn(CandlePage.empty());
            CandleQuery weekly = new CandleQuery("005930", CandleInterval.WEEK_1, 200, null, null);

            sut.getCandles(USER, weekly, null);
            verify(namu).getCandles(eq(USER),
                eq(new ResolvedInstrument("KOSPI", "005930", "KR", "KRW", InstrumentKind.STOCK, "STOCK", null)), eq(weekly));

            assertThatThrownBy(() -> sut.getCandles(USER, weekly, SecuritiesBroker.TOSS))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_INTERVAL_UNSUPPORTED);
        }
    }

    @Test
    @DisplayName("장 상태 — 60초 동안 기억한다")
    void marketStatusCached() {
        given(toss.getMarketStatus(USER, MarketRegion.KR)).willReturn(new MarketStatus(MarketRegion.KR,
            SecuritiesMarketState.REGULAR, "2026-12-14", null, null, null, "t"));

        sut.getMarketStatus(USER, MarketRegion.KR, null);
        clock.advance(59_000);
        assertThat(sut.getMarketStatus(USER, MarketRegion.KR, null).state()).isEqualTo(SecuritiesMarketState.REGULAR);
        clock.advance(2_000);
        sut.getMarketStatus(USER, MarketRegion.KR, null);

        verify(toss, times(2)).getMarketStatus(USER, MarketRegion.KR);
    }
}
