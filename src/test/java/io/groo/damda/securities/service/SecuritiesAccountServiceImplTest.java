package io.groo.damda.securities.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.HoldingSummary;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.support.TestConnections;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 계좌 파사드 — 증권사 필수(400) · 미연결(403) · 미지원(409) · 원화 환산 합계(같은 증권사 환율, 못 구하면 null) · 기간 검사.
 */
class SecuritiesAccountServiceImplTest {

    private static final long USER = 1L;
    private static final LocalDate D1 = LocalDate.of(2026, 3, 1);
    private static final LocalDate D2 = LocalDate.of(2026, 3, 31);

    private SecuritiesGateway toss;
    private SecuritiesGateway namu;
    private SecuritiesMarketService market;
    private SecuritiesAccountServiceImpl sut;

    @BeforeEach
    void setUp() {
        toss = mock(SecuritiesGateway.class);
        given(toss.broker()).willReturn(SecuritiesBroker.TOSS);
        given(toss.capabilities()).willReturn(EnumSet.complementOf(EnumSet.of(SecuritiesCapability.REALIZED_PNL)));
        namu = mock(SecuritiesGateway.class);
        given(namu.broker()).willReturn(SecuritiesBroker.NAMU);
        given(namu.capabilities()).willReturn(EnumSet.allOf(SecuritiesCapability.class));
        market = mock(SecuritiesMarketService.class);
        sut = new SecuritiesAccountServiceImpl(new SecuritiesGateways(List.of(toss, namu),
            TestConnections.service(SecuritiesBroker.TOSS)), market);
    }

    private static HoldingSummary summary(String currency, String purchase, String eval, String profit, String daily) {
        return new HoldingSummary(currency, purchase, eval, profit, null, daily, null, 1);
    }

    @Nested
    @DisplayName("증권사 고르기")
    class Selection {

        @Test
        @DisplayName("증권사가 없으면 400 SEC_016 — 기본 증권사로 고르지 않는다")
        void brokerRequired() {
            assertThatThrownBy(() -> sut.getAccounts(USER, null))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_BROKER_REQUIRED);
            assertThatThrownBy(() -> sut.getHoldings(USER, null, null))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_BROKER_REQUIRED);
            verify(toss, never()).getAccounts(any());
        }

        @Test
        @DisplayName("연결 안 된 증권사는 403 SEC_004 · 연결됐지만 기능이 없으면 409 SEC_013")
        void notConnectedOrUnsupported() {
            assertThatThrownBy(() -> sut.getCash(USER, SecuritiesBroker.NAMU, null, "KRW"))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED);
            assertThatThrownBy(() -> sut.getRealizedPnl(USER, SecuritiesBroker.TOSS, null, D1, D2))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
        }

        @Test
        @DisplayName("위임 — 계좌 · 예수금 · 거래내역 · 주문 · 주문 하나")
        void delegates() {
            CashBalance cash = new CashBalance(SecuritiesBroker.TOSS, "77", "KRW", null, null, "1", null, "t");
            given(toss.getCash(USER, "77", "KRW")).willReturn(cash);
            TransactionQuery tq = new TransactionQuery("77", D1, D2, null, 20);
            OrderQuery oq = new OrderQuery(null, D1, D2, null, 20);
            CursorResponse<SecuritiesOrder> orders = CursorResponse.of(List.of(), 20, false, (String) null);
            given(toss.getOrders(USER, "77", oq)).willReturn(orders);

            assertThat(sut.getCash(USER, SecuritiesBroker.TOSS, "77", "KRW")).isSameAs(cash);
            sut.getAccounts(USER, SecuritiesBroker.TOSS);
            sut.getTransactions(USER, SecuritiesBroker.TOSS, tq);
            assertThat(sut.getOrders(USER, SecuritiesBroker.TOSS, "77", oq)).isSameAs(orders);
            sut.getOrder(USER, SecuritiesBroker.TOSS, "77", "o1");

            verify(toss).getAccounts(USER);
            verify(toss).getTransactions(USER, tq);
            verify(toss).getOrder(USER, "77", "o1");
        }
    }

    @Nested
    @DisplayName("기간")
    class Period {

        @Test
        @DisplayName("거래내역 · 실현손익은 기간 필수, from > to 면 400 · 주문은 기간이 선택이지만 뒤집히면 400")
        void validates() {
            assertThatThrownBy(() -> sut.getTransactions(USER, SecuritiesBroker.TOSS,
                new TransactionQuery(null, null, D2, null, 20)))
                .extracting("errorCode").isEqualTo(DeskErrorCode.INVALID_DATE_VALUE);
            assertThatThrownBy(() -> sut.getRealizedPnl(USER, SecuritiesBroker.TOSS, null, D2, D1))
                .extracting("errorCode").isEqualTo(DeskErrorCode.INVALID_DATE_VALUE);
            assertThatThrownBy(() -> sut.getOrders(USER, SecuritiesBroker.TOSS, null,
                new OrderQuery(null, D2, D1, null, 20)))
                .extracting("errorCode").isEqualTo(DeskErrorCode.INVALID_DATE_VALUE);
            verify(toss, never()).getTransactions(any(), any());
        }
    }

    @Nested
    @DisplayName("원화 환산 합계")
    class TotalKrw {

        private HoldingsOverview overview(HoldingSummary... byCurrency) {
            return new HoldingsOverview(SecuritiesBroker.TOSS, "77", List.of(), List.of(byCurrency), null, "t");
        }

        @Test
        @DisplayName("원화 + 달러 — 같은 증권사 환율로 환산해 더하고 수익률은 합계로 다시 계산한다")
        void krwAndUsd() {
            given(toss.getHoldings(USER, "77")).willReturn(overview(
                summary("KRW", "1000000", "1100000", "100000", "10000"),
                summary("USD", "1000", "1200", "200", "20")));
            given(market.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.TOSS))
                .willReturn(new ExchangeRate("USD", "KRW", new BigDecimal("1400"), "t"));

            HoldingSummary total = sut.getHoldings(USER, SecuritiesBroker.TOSS, "77").totalKrw();

            assertThat(total.currency()).isEqualTo("KRW");
            assertThat(new BigDecimal(total.purchaseAmount())).isEqualByComparingTo("2400000");
            assertThat(new BigDecimal(total.evalAmount())).isEqualByComparingTo("2780000");
            assertThat(new BigDecimal(total.profitLoss())).isEqualByComparingTo("380000");
            assertThat(total.profitRate()).isEqualTo("15.83");
            assertThat(new BigDecimal(total.dailyProfitLoss())).isEqualByComparingTo("38000");
            assertThat(total.dailyProfitRate()).isEqualTo("1.39");
            assertThat(total.count()).isEqualTo(2);
        }

        @Test
        @DisplayName("원화만이면 환율을 묻지 않는다 · 일간 손익을 모르면 그 칸만 null")
        void krwOnly() {
            given(toss.getHoldings(USER, "77")).willReturn(overview(summary("KRW", "100", "110", "10", null)));

            HoldingSummary total = sut.getHoldings(USER, SecuritiesBroker.TOSS, "77").totalKrw();

            assertThat(total.profitRate()).isEqualTo("10.00");
            assertThat(total.dailyProfitLoss()).isNull();
            assertThat(total.dailyProfitRate()).isNull();
            verifyNoInteractions(market);
        }

        @Test
        @DisplayName("환율을 못 구하거나 증권사가 던지면 합계만 null — 보유는 그대로 낸다 · 보유가 없으면 null")
        void missingRate() {
            given(toss.getHoldings(USER, "77")).willReturn(overview(
                summary("KRW", "100", "110", "10", "1"), summary("USD", "1", "1", "0", "0")));
            given(market.getExchangeRate(USER, "USD", "KRW", SecuritiesBroker.TOSS))
                .willReturn(new ExchangeRate("USD", "KRW", null, null))
                .willThrow(new IllegalStateException("down"));

            assertThat(sut.getHoldings(USER, SecuritiesBroker.TOSS, "77").totalKrw()).isNull();
            HoldingsOverview second = sut.getHoldings(USER, SecuritiesBroker.TOSS, "77");
            assertThat(second.totalKrw()).isNull();
            assertThat(second.byCurrency()).hasSize(2);

            given(toss.getHoldings(USER, null)).willReturn(overview());
            assertThat(sut.getHoldings(USER, SecuritiesBroker.TOSS, null).totalKrw()).isNull();
            given(market.getExchangeRate(any(), anyString(), anyString(), any())).willReturn(null);
        }
    }
}
