package io.groo.damda.securities.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.Orderbook;
import io.groo.damda.securities.service.dto.OrderbookLevel;
import io.groo.damda.securities.service.dto.QuoteBundle;
import io.groo.damda.securities.service.dto.QuoteDetail;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.service.dto.SecuritiesTrade;
import io.groo.damda.securities.service.cache.SecuritiesQuoteCache;
import io.groo.damda.securities.support.StockMasterStubs;
import io.groo.damda.securities.support.TestConnections;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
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

import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 파사드 4b — 상세 묶음 캐시(신선 20초 · 지난 상세 10분 · 호가는 지난 값 없음), 같은 응답의 종목 정보로 종목 정보 캐시
 * 채우기, 호가는 신선 묶음 먼저, 종목 정보 캐시(6시간 · 모자란 것만), 체결 · 투자자는 캐시 없이 위임.
 */
class SecuritiesMarketService4bTest {

    private static final long USER = 1L;

    private final ManualClock clock = new ManualClock(1_000_000L);
    private final SecuritiesCacheProperties properties = new SecuritiesCacheProperties();
    private final StockMasterRepository repository = mock(StockMasterRepository.class);
    private final StockMasterStubs masters = new StockMasterStubs(repository);
    private SecuritiesGateway namu;
    private SecuritiesMarketServiceImpl sut;

    private static final ResolvedInstrument SAMSUNG =
        new ResolvedInstrument("KOSPI", "005930", "KR", "KRW", io.groo.damda.securities.type.InstrumentKind.STOCK,
            "STOCK", null);

    @BeforeEach
    void setUp() {
        namu = mock(SecuritiesGateway.class);
        given(namu.broker()).willReturn(SecuritiesBroker.NAMU);
        given(namu.capabilities()).willReturn(EnumSet.allOf(SecuritiesCapability.class));
        SecuritiesGateway toss = mock(SecuritiesGateway.class);
        given(toss.broker()).willReturn(SecuritiesBroker.TOSS);
        given(toss.capabilities()).willReturn(EnumSet.noneOf(SecuritiesCapability.class));
        SecuritiesGateways gateways = new SecuritiesGateways(List.of(toss, namu),
            TestConnections.service(SecuritiesBroker.NAMU));
        sut = new SecuritiesMarketServiceImpl(gateways, new SecuritiesQuoteCache(properties, clock),
            new StockMasterResolver(repository), properties, clock);
        masters.add(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(StockMarket.KOSPI, "005930", null, null,
            "005930", "005930", StockSecurityType.STOCK, "KRW")));
    }

    private static QuoteBundle bundle(String price, boolean withOrderbook) {
        QuoteDetail q = new QuoteDetail("005930", "KOSPI", null, "삼성전자", "KRW", price, null, null, null, null, null,
            null, null, null, "t", false);
        Orderbook ob = withOrderbook
            ? new Orderbook("t", "KRW", List.of(new OrderbookLevel(price, "1")), List.of()) : null;
        InstrumentInfo info = new InstrumentInfo("005930", "KOSPI", null, "삼성전자", "STOCK", "KRW", "전기전자", null, null,
            null, null, List.of());
        return new QuoteBundle(q, ob, info);
    }

    @Nested
    @DisplayName("상세 묶음")
    class Quote {

        @Test
        @DisplayName("마스터로 해석한 종목(증권 구분 포함)을 넘기고 20초 안에는 상류를 다시 부르지 않는다")
        void freshCache() {
            given(namu.getQuote(USER, SAMSUNG)).willReturn(bundle("70000", true));

            sut.getQuote(USER, InstrumentRef.of("005930"), null);
            clock.advance(19_000);
            QuoteBundle second = sut.getQuote(USER, InstrumentRef.of("005930"), null);

            assertThat(second.quote().price()).isEqualTo("70000");
            verify(namu, times(1)).getQuote(USER, SAMSUNG);
        }

        @Test
        @DisplayName("신선 기간이 지나 상류가 실패하면 10분 안의 지난 상세를 stale 로 · 호가는 버린다 · 10분 넘으면 던진다")
        void staleOnFailure() {
            given(namu.getQuote(USER, SAMSUNG)).willReturn(bundle("70000", true))
                .willThrow(BrokerRateLimitException.selfThrottled(SecuritiesBroker.NAMU))
                .willThrow(new IllegalStateException("down"));

            sut.getQuote(USER, InstrumentRef.of("005930"), SecuritiesBroker.NAMU);
            clock.advance(21_000);
            QuoteBundle stale = sut.getQuote(USER, InstrumentRef.of("005930"), SecuritiesBroker.NAMU);

            assertThat(stale.quote().stale()).isTrue();
            assertThat(stale.quote().price()).isEqualTo("70000");
            assertThat(stale.orderbook()).isNull();

            clock.advance(600_000);
            assertThatThrownBy(() -> sut.getQuote(USER, InstrumentRef.of("005930"), SecuritiesBroker.NAMU))
                .isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("처음부터 실패면 그대로 던진다 — 안내(키 만료 등)를 삼키지 않는다")
        void throwsWithoutStale() {
            given(namu.getQuote(USER, SAMSUNG)).willThrow(new IllegalStateException("down"));

            assertThatThrownBy(() -> sut.getQuote(USER, InstrumentRef.of("005930"), null))
                .isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("호가 · 종목 정보")
    class OrderbookAndInfo {

        @Test
        @DisplayName("신선 묶음에 호가가 있으면 상류를 안 부른다 · 없으면 getOrderbook")
        void orderbookFromBundle() {
            given(namu.getQuote(USER, SAMSUNG)).willReturn(bundle("70000", true));
            sut.getQuote(USER, InstrumentRef.of("005930"), null);

            assertThat(sut.getOrderbook(USER, InstrumentRef.of("005930"), null).asks()).hasSize(1);
            verify(namu, never()).getOrderbook(anyLong(), any());

            clock.advance(21_000);
            given(namu.getOrderbook(USER, SAMSUNG)).willReturn(null);
            assertThat(sut.getOrderbook(USER, InstrumentRef.of("005930"), null)).isNull();
            verify(namu).getOrderbook(USER, SAMSUNG);
        }

        @Test
        @DisplayName("상세가 같은 응답의 종목 정보를 채워 두면 종목 정보 경로는 상류를 부르지 않는다")
        void infoFromQuote() {
            given(namu.getQuote(USER, SAMSUNG)).willReturn(bundle("70000", false));
            sut.getQuote(USER, InstrumentRef.of("005930"), null);

            List<InstrumentInfo> infos = sut.getInstruments(USER, List.of(InstrumentRef.of("005930")), null);

            assertThat(infos).singleElement().extracting(InstrumentInfo::sector).isEqualTo("전기전자");
            verify(namu, never()).getInstrumentInfo(anyLong(), anyList());
        }

        @Test
        @DisplayName("캐시에 없는 것만 한 번에 묻고 6시간 기억한다 · 결과는 요청 순서 · 못 받은 종목은 빠진다")
        @SuppressWarnings("unchecked")
        void infoCache() {
            masters.add(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(StockMarket.NAS, "AAPL", null, null,
                "AAPL", "AAPL", StockSecurityType.STOCK, "USD")));
            InstrumentInfo apple = new InstrumentInfo("AAPL", "NAS", null, "애플", "STOCK", "USD", null, null, null, null,
                null, List.of());
            given(namu.getInstrumentInfo(eq(USER), anyList())).willReturn(List.of(apple));

            List<InstrumentRef> refs = List.of(InstrumentRef.of("005930"), InstrumentRef.of("AAPL"));
            assertThat(sut.getInstruments(USER, refs, null)).containsExactly(apple);
            clock.advance(6 * 3600_000L - 1);
            assertThat(sut.getInstruments(USER, List.of(InstrumentRef.of("AAPL")), null)).containsExactly(apple);

            ArgumentCaptor<List<ResolvedInstrument>> asked = ArgumentCaptor.forClass(List.class);
            verify(namu, times(1)).getInstrumentInfo(eq(USER), asked.capture());
            assertThat(asked.getValue()).extracting(ResolvedInstrument::symbol).containsExactly("005930", "AAPL");
            assertThat(sut.getInstruments(USER, List.of(), null)).isEmpty();
        }
    }

    @Test
    @DisplayName("체결 · 투자자별은 캐시 없이 위임한다")
    void tradesAndInvestors() {
        given(namu.getTrades(USER, SAMSUNG, 5)).willReturn(List.of(new SecuritiesTrade("1", "1", "t", "KRW")));

        assertThat(sut.getTrades(USER, InstrumentRef.of("005930"), 5, null)).hasSize(1);
        assertThat(sut.getTrades(USER, InstrumentRef.of("005930"), 5, null)).hasSize(1);
        sut.getInvestorTrading(USER, InstrumentRef.of("005930"), 3, null);

        verify(namu, times(2)).getTrades(USER, SAMSUNG, 5);
        verify(namu).getInvestorTrading(USER, SAMSUNG, 3);
    }

    @Test
    @DisplayName("지정한 증권사가 연결돼 있지 않으면 403 · 기능이 없으면 409")
    void selection() {
        assertThatThrownBy(() -> sut.getQuote(USER, InstrumentRef.of("005930"), SecuritiesBroker.TOSS))
            .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED);
        given(namu.capabilities()).willReturn(EnumSet.of(SecuritiesCapability.PRICES));
        assertThatThrownBy(() -> sut.getTrades(USER, InstrumentRef.of("005930"), 1, SecuritiesBroker.NAMU))
            .isInstanceOf(InvalidValueException.class)
            .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
    }
}
