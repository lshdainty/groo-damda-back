package io.groo.damda.toss.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.EntityNotFoundException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.cache.SecuritiesAccountCache;
import io.groo.damda.securities.service.cache.SecuritiesAccountCacheTest;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.Holding;
import io.groo.damda.securities.service.dto.HoldingSummary;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.Orderbook;
import io.groo.damda.securities.service.dto.QuoteBundle;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.SecuritiesTrade;
import io.groo.damda.securities.service.dto.SecuritiesTransaction;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesOrderGroup;
import io.groo.damda.securities.type.SecuritiesOrderSide;
import io.groo.damda.securities.type.SecuritiesOrderStatus;
import io.groo.damda.securities.type.SecuritiesTransactionKind;
import io.groo.damda.toss.api.TossAccountApi;
import io.groo.damda.toss.api.TossHistoryApi;
import io.groo.damda.toss.api.TossMarketApi;
import io.groo.damda.toss.api.TossMarketInfoApi;
import io.groo.damda.toss.api.TossStockApi;
import io.groo.damda.toss.api.TossTradingTrendApi;
import io.groo.damda.toss.api.dto.TossAccountApiDto;
import io.groo.damda.toss.api.dto.TossHistoryApiDto;
import io.groo.damda.toss.api.dto.TossMarketApiDto;
import io.groo.damda.toss.api.dto.TossStockApiDto;
import io.groo.damda.toss.api.dto.TossTradingTrendApiDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 토스 게이트웨이 4b — 상세 · 호가 · 체결 · 투자자 · 종목 정보 · 계좌 계열이 토스 L1 을 어떻게 부르고 공통 DTO 로 무엇을
 * 옮기는지. L1 은 목이다(실제 JSON 이 Jackson 을 지나는 것은 {@code TossQueryResponseShapeTest} 가 문서 예시로 본다).
 */
class TossSecuritiesGateway4bTest {

    private static final long USER = 1L;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-25T01:00:00Z"), ZoneOffset.UTC);
    private static final ResolvedInstrument SAMSUNG =
        new ResolvedInstrument("KOSPI", "005930", "KR", "KRW", InstrumentKind.STOCK, "STOCK", null);
    private static final ResolvedInstrument APPLE =
        new ResolvedInstrument("NAS", "AAPL", "US", "USD", InstrumentKind.STOCK, "STOCK", null);

    private final TossMarketApi marketApi = mock(TossMarketApi.class);
    private final TossMarketInfoApi marketInfoApi = mock(TossMarketInfoApi.class);
    private final TossStockApi stockApi = mock(TossStockApi.class);
    private final TossTradingTrendApi trendApi = mock(TossTradingTrendApi.class);
    private final TossAccountApi accountApi = mock(TossAccountApi.class);
    private final TossHistoryApi historyApi = mock(TossHistoryApi.class);
    private final TossSecuritiesGateway sut = new TossSecuritiesGateway(marketApi, marketInfoApi, stockApi, trendApi,
        accountApi, historyApi, new SecuritiesCacheProperties(),
        new SecuritiesAccountCache(new SecuritiesCacheProperties(), CLOCK), CLOCK);

    private void givenAccounts(TossAccountApiDto.Account... accounts) {
        given(accountApi.getAccounts(USER)).willReturn(List.of(accounts));
    }

    @Nested
    @DisplayName("종목")
    class Instruments {

        @Test
        @DisplayName("상세 — 현재가 · 상하한가 · 전일 종가(일봉)를 한 상세로. 토스엔 시고저 · 이름이 없어 null, 호가는 따로")
        void quote() {
            given(marketApi.getPrices(USER, "005930")).willReturn(List.of(
                new TossMarketApiDto.PriceResponse("005930", "t", "70000", "KRW")));
            given(marketApi.getPriceLimit(USER, "005930")).willReturn(
                new TossMarketApiDto.PriceLimitResponse("t", "91000", "49000", "KRW"));
            given(marketApi.getCandles(eq(USER), eq("005930"), eq("1d"), eq(3), isNull(), isNull())).willReturn(
                new TossMarketApiDto.CandlePageResponse(List.of(
                    new TossMarketApiDto.Candle("2026-03-25T09:00:00+09:00", "1", "1", "1", "70000", "1", "KRW"),
                    new TossMarketApiDto.Candle("2026-03-24T09:00:00+09:00", "1", "1", "1", "69000", "1", "KRW")),
                    null));

            QuoteBundle b = sut.getQuote(USER, SAMSUNG);

            assertThat(b.orderbook()).isNull();
            assertThat(b.quote().price()).isEqualTo("70000");
            assertThat(b.quote().previousClose()).isEqualTo("69000");
            assertThat(b.quote().upperLimit()).isEqualTo("91000");
            assertThat(b.quote().lowerLimit()).isEqualTo("49000");
            assertThat(b.quote().marketCode()).isEqualTo("KOSPI");
            assertThat(b.quote().open()).isNull();
            assertThat(b.quote().name()).isNull();
            assertThat(b.quote().stale()).isFalse();
        }

        @Test
        @DisplayName("상세 — 현재가가 비면 가격 칸이 빈 상세(예외 아님) · 일봉은 부르지 않는다")
        void quoteWithoutPrice() {
            given(marketApi.getPrices(USER, "AAPL")).willReturn(List.of());

            QuoteBundle b = sut.getQuote(USER, APPLE);

            assertThat(b.quote().price()).isNull();
            assertThat(b.quote().currency()).isEqualTo("USD");
            verify(marketApi, never()).getCandles(any(), any(), any(), anyInt(), any(), any());
        }

        @Test
        @DisplayName("호가 — 단계를 공통 모양으로 · 상류가 비면 null")
        void orderbook() {
            given(marketApi.getOrderbook(USER, "005930")).willReturn(new TossMarketApiDto.OrderbookResponse("t", "KRW",
                List.of(new TossMarketApiDto.OrderbookEntry("70100", "5")), null));

            Orderbook o = sut.getOrderbook(USER, SAMSUNG);

            assertThat(o.asks()).singleElement().satisfies(l -> {
                assertThat(l.price()).isEqualTo("70100");
                assertThat(l.volume()).isEqualTo("5");
            });
            assertThat(o.bids()).as("없으면 빈 목록").isEmpty();
            assertThat(sut.getOrderbook(USER, APPLE)).isNull();
        }

        @Test
        @DisplayName("체결 — 0 이하면 count 를 싣지 않고(토스 기본), 넘치면 50 으로 자른다")
        void trades() {
            given(marketApi.getTrades(USER, "005930", 50)).willReturn(List.of(
                new TossMarketApiDto.Trade("70000", "3", "t", "KRW")));

            assertThat(sut.getTrades(USER, SAMSUNG, 100))
                .containsExactly(new SecuritiesTrade("70000", "3", "t", "KRW"));
            assertThat(sut.getTrades(USER, SAMSUNG, 0)).isEmpty();
            verify(marketApi).getTrades(USER, "005930", null);
        }

        @Test
        @DisplayName("투자자별 — 해외 종목이면 상류를 부르지 않고 빈 목록 · 당일 잠정의 개인 null 그대로 · 상한 100")
        void investorTrading() {
            given(trendApi.getStockInvestorTrading(USER, "005930", 100, null)).willReturn(
                new TossTradingTrendApiDto.StockInvestorTradingResponse(null, List.of(
                    new TossTradingTrendApiDto.StockInvestorTradingRecord("2026-10-23", null, null,
                        new TossTradingTrendApiDto.InvestorTradingVolume(null, null, "-300"),
                        new TossTradingTrendApiDto.StockInstitutionTradingVolume(null, null, "100", null),
                        null, null, null))));

            assertThat(sut.getInvestorTrading(USER, SAMSUNG, 500))
                .containsExactly(new InvestorTradingDay("2026-10-23", null, "-300", "100"));
            assertThat(sut.getInvestorTrading(USER, APPLE, 5)).isEmpty();
            verify(trendApi, never()).getStockInvestorTrading(eq(USER), eq("AAPL"), any(), any());
        }

        @Test
        @DisplayName("종목 정보 — 다건 1콜 + 종목마다 유의사항, 거래정지는 국내 krxTradingSuspended(해외는 null)")
        void instrumentInfo() {
            given(stockApi.getStocks(USER, "005930,AAPL")).willReturn(List.of(
                new TossStockApiDto.StockInfo("005930", "삼성전자", "Samsung", "KR1", "KOSPI", "STOCK", true, "NORMAL",
                    "KRW", "1975-06-11", null, "5969782550", null,
                    new TossStockApiDto.KrMarketDetail(false, true, true, false)),
                new TossStockApiDto.StockInfo("AAPL", "애플", "Apple", "US1", "NASDAQ", "STOCK", true, "NORMAL", "USD",
                    "1980-12-12", null, "15000000000", null, null)));
            given(stockApi.getStockWarnings(USER, "005930")).willReturn(List.of(
                new TossStockApiDto.StockWarning("VI", "KRX", "2026-03-25", null)));

            List<InstrumentInfo> infos = sut.getInstrumentInfo(USER, List.of(SAMSUNG, APPLE));

            assertThat(infos).hasSize(2);
            assertThat(infos.get(0).marketCode()).isEqualTo("KOSPI");
            assertThat(infos.get(0).tradingSuspended()).isTrue();
            assertThat(infos.get(0).listingDate()).isEqualTo("1975-06-11");
            assertThat(infos.get(0).warnings()).singleElement().extracting("warningType").isEqualTo("VI");
            assertThat(infos.get(1).tradingSuspended()).isNull();
            assertThat(infos.get(1).warnings()).isEmpty();
            assertThat(infos.get(1).sector()).as("토스엔 업종이 없다").isNull();
        }
    }

    @Nested
    @DisplayName("계좌 식별자 — accountSeq 문자열, 생략하면 첫 계좌")
    class Accounts {

        @Test
        @DisplayName("계좌 목록의 accountId 는 accountSeq 문자열이다")
        void accounts() {
            givenAccounts(new TossAccountApiDto.Account("123-45", 77L, "BROKERAGE"));

            assertThat(sut.getAccounts(USER)).containsExactly(
                new SecuritiesAccount(SecuritiesBroker.TOSS, "77", "123-45", "BROKERAGE", null));
        }

        @Test
        @DisplayName("주면 숫자인지만 본다(목록을 다시 부르지 않는다) · 숫자가 아니면 400 SEC_009")
        void explicitAccount() {
            assertThat(sut.resolveAccountSeq(USER, " 77 ")).isEqualTo(77L);
            assertThatThrownBy(() -> sut.resolveAccountSeq(USER, "abc"))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_ACCOUNT_NOT_FOUND);
            verifyNoInteractions(accountApi);
        }

        @Test
        @DisplayName("안 주면 첫 계좌, 계좌가 없으면 null(빈 결과)")
        void defaultAccount() {
            givenAccounts(new TossAccountApiDto.Account("1", 77L, "BROKERAGE"),
                new TossAccountApiDto.Account("2", 88L, "BROKERAGE"));
            assertThat(sut.resolveAccountSeq(USER, null)).isEqualTo(77L);

            given(accountApi.getAccounts(2L)).willReturn(List.of());
            assertThat(sut.resolveAccountSeq(2L, null)).isNull();
            assertThat(sut.getHoldings(2L, null).items()).isEmpty();
            assertThat(sut.getCash(2L, null, "KRW").orderable()).isNull();
            assertThat(sut.getTransactions(2L, new TransactionQuery(null, null, null, null, 20)).getContent()).isEmpty();
        }

        @Test
        @DisplayName("기본 계좌 고르기 · 계좌 목록이 한 캐시를 쓴다 — 몇 번을 물어도 accounts 는 1회")
        void defaultAccountUsesCachedList() {
            givenAccounts(new TossAccountApiDto.Account("1", 77L, "BROKERAGE"));

            sut.getAccounts(USER);
            sut.getHoldings(USER, null);
            sut.getCash(USER, null, "KRW");
            sut.getTransactions(USER, new TransactionQuery(null, null, null, null, 20));

            verify(accountApi, times(1)).getAccounts(USER);
        }

        @Test
        @DisplayName("화면이 보유 · 원화 · 달러 예수금을 accountId 없이 동시에 불러도 accounts 는 1회 — ACCOUNT 그룹 초당 1건")
        void concurrentDefaultAccountCallsUpstreamOnce() throws Exception {
            CountDownLatch release = new CountDownLatch(1);
            given(accountApi.getAccounts(USER)).willAnswer(inv -> {
                SecuritiesAccountCacheTest.await(release);
                return List.of(new TossAccountApiDto.Account("1", 77L, "BROKERAGE"));
            });
            AtomicInteger turn = new AtomicInteger();

            List<String> accountIds = SecuritiesAccountCacheTest.runConcurrently(3, release, () -> switch (turn.getAndIncrement()) {
                case 0 -> sut.getHoldings(USER, null).accountId();
                case 1 -> sut.getCash(USER, null, "KRW").accountId();
                default -> sut.getCash(USER, null, "USD").accountId();
            });

            assertThat(accountIds).containsOnly("77").hasSize(3);
            verify(accountApi, times(1)).getAccounts(USER);
            verify(accountApi).getBuyingPower(USER, 77L, "KRW");
            verify(accountApi).getBuyingPower(USER, 77L, "USD");
        }
    }

    @Nested
    @DisplayName("보유 — 수익률은 소수비율 ×100")
    class Holdings {

        @Test
        @DisplayName("종목 수익률 0.1077 → 10.77(%) · 통화별 요약은 토스 krw/usd 합 + 서버가 계산한 수익률")
        void holdings() {
            TossAccountApiDto.HoldingsOverview o = new TossAccountApiDto.HoldingsOverview(
                new TossAccountApiDto.Price("1000000", "1000.00"),
                new TossAccountApiDto.OverviewMarketValue(new TossAccountApiDto.Price("1100000", "1200.00"), null),
                new TossAccountApiDto.OverviewProfitLoss(new TossAccountApiDto.Price("100000", "200.00"), null,
                    "0.1516", null),
                new TossAccountApiDto.OverviewDailyProfitLoss(new TossAccountApiDto.Price("10000", "20.00"), "0.0185"),
                List.of(
                    new TossAccountApiDto.HoldingsItem("005930", "삼성전자", "KR", "KRW", "10", "110000", "100000",
                        new TossAccountApiDto.MarketValue("1000000", "1100000", null),
                        new TossAccountApiDto.ProfitLoss("100000", null, "0.1", null),
                        new TossAccountApiDto.DailyProfitLoss("10000", "0.0091"),
                        new TossAccountApiDto.Cost("150", null)),
                    new TossAccountApiDto.HoldingsItem("AAPL", "애플", "US", "USD", "5", "240", "200",
                        new TossAccountApiDto.MarketValue("1000.00", "1200.00", null),
                        new TossAccountApiDto.ProfitLoss("200.00", null, "0.1077", null),
                        new TossAccountApiDto.DailyProfitLoss("20.00", "0.0141"), null)));
            given(accountApi.getHoldings(USER, 77L, null)).willReturn(o);

            HoldingsOverview h = sut.getHoldings(USER, "77");

            assertThat(h.broker()).isEqualTo(SecuritiesBroker.TOSS);
            assertThat(h.accountId()).isEqualTo("77");
            assertThat(h.totalKrw()).as("원화 합계는 파사드가 붙인다").isNull();
            Holding apple = h.items().get(1);
            assertThat(apple.profitRate()).isEqualTo("10.77");
            assertThat(apple.dailyProfitRate()).isEqualTo("1.41");
            assertThat(apple.purchaseAmount()).isEqualTo("1000.00");
            assertThat(apple.evalAmount()).isEqualTo("1200.00");
            assertThat(apple.commission()).isNull();
            assertThat(h.items().get(0).profitRate()).isEqualTo("10");
            assertThat(h.items().get(0).commission()).isEqualTo("150");
            assertThat(h.byCurrency()).containsExactly(
                new HoldingSummary("KRW", "1000000", "1100000", "100000", "10.00", "10000", "0.92", 1),
                new HoldingSummary("USD", "1000.00", "1200.00", "200.00", "20.00", "20.00", "1.69", 1));
        }

        @Test
        @DisplayName("상류가 비면 종목 · 요약 모두 빈 목록")
        void emptyHoldings() {
            HoldingsOverview h = sut.getHoldings(USER, "77");

            assertThat(h.items()).isEmpty();
            assertThat(h.byCurrency()).isEmpty();
        }
    }

    @Nested
    @DisplayName("예수금")
    class Cash {

        @Test
        @DisplayName("매수 가능 금액만 준다 — orderable 만 차고 나머지는 null")
        void orderableOnly() {
            given(accountApi.getBuyingPower(USER, 77L, "USD"))
                .willReturn(new TossAccountApiDto.BuyingPowerResponse("USD", "1234.56"));

            CashBalance c = sut.getCash(USER, "77", "usd");

            assertThat(c).isEqualTo(new CashBalance(SecuritiesBroker.TOSS, "77", "USD", null, null, "1234.56", null,
                c.asOf()));
        }

        @Test
        @DisplayName("KRW · USD 밖의 통화는 400 SEC_012 — 상류를 부르지 않는다")
        void rejectsCurrency() {
            assertThatThrownBy(() -> sut.getCash(USER, "77", "JPY"))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_CURRENCY_UNSUPPORTED);
            verifyNoInteractions(accountApi);
        }
    }

    @Nested
    @DisplayName("거래내역")
    class Transactions {

        private TossHistoryApiDto.Transaction tx(String type, Boolean cancellation) {
            return new TossHistoryApiDto.Transaction(type, "KR", "KRW", "005930", "STOCK", "KR1", "1", "70000",
                "70000", "15", "0", "69985", null, "2026-03-27", true, "2026-03-27T18:00:00+09:00", cancellation);
        }

        @Test
        @DisplayName("기간 · 커서 · 크기(상한 100)를 넘기고 nextCursor 를 그대로 통과시킨다")
        void passesQuery() {
            given(historyApi.getTransactions(USER, 77L, null, "2026-03-01", "2026-03-31", "c1", 100)).willReturn(
                new TossHistoryApiDto.PaginatedTransactionResponse(List.of(tx("BUY", false)), "c2", true));

            CursorResponse<SecuritiesTransaction> page = sut.getTransactions(USER,
                new TransactionQuery("77", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31), "c1", 500));

            assertThat(page.getMeta().getNextCursor()).isEqualTo("c2");
            assertThat(page.getMeta().isHasNext()).isTrue();
            SecuritiesTransaction t = page.getContent().get(0);
            assertThat(t.kind()).isEqualTo(SecuritiesTransactionKind.BUY);
            assertThat(t.tradeDate()).isEqualTo("2026-03-27");
            assertThat(t.settlementDate()).isEqualTo("2026-03-27");
            assertThat(t.netAmount()).isEqualTo("69985");
        }

        @Test
        @DisplayName("hasNext 가 false 면 커서가 있어도 끝이다")
        void lastPage() {
            given(historyApi.getTransactions(eq(USER), eq(77L), isNull(), isNull(), isNull(), isNull(), eq(20)))
                .willReturn(new TossHistoryApiDto.PaginatedTransactionResponse(List.of(), "zz", false));

            CursorResponse<SecuritiesTransaction> page = sut.getTransactions(USER,
                new TransactionQuery("77", null, null, null, 20));

            assertThat(page.getMeta().isHasNext()).isFalse();
            assertThat(page.getMeta().getNextCursor()).isNull();
        }

        @Test
        @DisplayName("취소 내역은 OTHER — 원문에 취소 표시를 남긴다(손익을 두 번 세지 않게)")
        void cancellation() {
            given(historyApi.getTransactions(any(), any(), any(), any(), any(), any(), any())).willReturn(
                new TossHistoryApiDto.PaginatedTransactionResponse(List.of(tx("SELL", true)), null, false));

            SecuritiesTransaction t = sut.getTransactions(USER, new TransactionQuery("77", null, null, null, 20))
                .getContent().get(0);

            assertThat(t.kind()).isEqualTo(SecuritiesTransactionKind.OTHER);
            assertThat(t.kindName()).isEqualTo("SELL:CANCELLATION");
        }

        @Test
        @DisplayName("거래유형 매핑표 — 문서 enum 11개 전부와 모르는 값")
        void kindTable() {
            assertThat(TossSecuritiesGateway.transactionKind("BUY")).isEqualTo(SecuritiesTransactionKind.BUY);
            assertThat(TossSecuritiesGateway.transactionKind("SELL")).isEqualTo(SecuritiesTransactionKind.SELL);
            assertThat(TossSecuritiesGateway.transactionKind("SECURITIES_TRANSFER_IN"))
                .isEqualTo(SecuritiesTransactionKind.TRANSFER_IN);
            assertThat(TossSecuritiesGateway.transactionKind("SECURITIES_TRANSFER_OUT"))
                .isEqualTo(SecuritiesTransactionKind.TRANSFER_OUT);
            assertThat(TossSecuritiesGateway.transactionKind("DEPOSIT")).isEqualTo(SecuritiesTransactionKind.DEPOSIT);
            assertThat(TossSecuritiesGateway.transactionKind("WITHDRAWAL"))
                .isEqualTo(SecuritiesTransactionKind.WITHDRAWAL);
            assertThat(TossSecuritiesGateway.transactionKind("EXCHANGE_IN")).isEqualTo(SecuritiesTransactionKind.FX_IN);
            assertThat(TossSecuritiesGateway.transactionKind("EXCHANGE_OUT")).isEqualTo(SecuritiesTransactionKind.FX_OUT);
            assertThat(TossSecuritiesGateway.transactionKind("DIVIDEND")).isEqualTo(SecuritiesTransactionKind.DIVIDEND);
            assertThat(TossSecuritiesGateway.transactionKind("INTEREST")).isEqualTo(SecuritiesTransactionKind.INTEREST);
            assertThat(TossSecuritiesGateway.transactionKind("FEE")).isEqualTo(SecuritiesTransactionKind.FEE);
            assertThat(TossSecuritiesGateway.transactionKind("NEW_THING")).isEqualTo(SecuritiesTransactionKind.OTHER);
            assertThat(TossSecuritiesGateway.transactionKind(null)).isEqualTo(SecuritiesTransactionKind.OTHER);
        }
    }

    @Nested
    @DisplayName("주문 조회")
    class Orders {

        private TossHistoryApiDto.Order order(String id, String status) {
            return new TossHistoryApiDto.Order(id, "005930", "BUY", "LIMIT", "DAY", status, "70000", "10", null,
                "KRW", "2026-03-25T09:01:00+09:00", null,
                new TossHistoryApiDto.OrderExecution("4", "69900", "279600", "40", "0", "2026-03-25T09:02:00+09:00",
                    null));
        }

        private TossHistoryApiDto.PaginatedOrderResponse page(String next, TossHistoryApiDto.Order... orders) {
            return new TossHistoryApiDto.PaginatedOrderResponse(List.of(orders), next, next != null);
        }

        @Test
        @DisplayName("묶음을 안 주면 첫 페이지에 OPEN 전부 + CLOSED 첫 페이지, 커서는 CLOSED 의 것")
        void bothGroupsFirstPage() {
            given(historyApi.getOrders(USER, 77L, "OPEN", null, "2026-03-01", null, null, null))
                .willReturn(page("ignored", order("o1", "PARTIAL_FILLED")));
            given(historyApi.getOrders(USER, 77L, "CLOSED", null, "2026-03-01", null, null, 20))
                .willReturn(page("n1", order("c1", "FILLED")));

            CursorResponse<SecuritiesOrder> p = sut.getOrders(USER, "77",
                new OrderQuery(null, LocalDate.of(2026, 3, 1), null, null, 20));

            assertThat(p.getContent()).extracting(SecuritiesOrder::orderId).containsExactly("o1", "c1");
            assertThat(p.getMeta().getNextCursor()).isEqualTo("n1");
            SecuritiesOrder o = p.getContent().get(0);
            assertThat(o.status()).isEqualTo(SecuritiesOrderStatus.PARTIAL_FILLED);
            assertThat(o.statusName()).isEqualTo("PARTIAL_FILLED");
            assertThat(o.side()).isEqualTo(SecuritiesOrderSide.BUY);
            assertThat(o.filledQuantity()).isEqualTo("4");
            assertThat(o.averageFilledPrice()).isEqualTo("69900");
        }

        @Test
        @DisplayName("커서가 오면 CLOSED 만 따라간다(OPEN 은 토스가 커서를 무시하고 전부 준다) · OPEN 만 고르면 한 콜")
        void cursorOrOpenOnly() {
            given(historyApi.getOrders(USER, 77L, "CLOSED", null, null, null, "n1", 20)).willReturn(page(null));

            assertThat(sut.getOrders(USER, "77", new OrderQuery(null, null, null, "n1", 20)).getMeta().isHasNext())
                .isFalse();
            verify(historyApi, never()).getOrders(any(), any(), eq("OPEN"), any(), any(), any(), any(), any());

            given(historyApi.getOrders(USER, 77L, "OPEN", null, null, null, null, null))
                .willReturn(page(null, order("o1", "PENDING")));
            assertThat(sut.getOrders(USER, "77", new OrderQuery(SecuritiesOrderGroup.OPEN, null, null, null, 20))
                .getContent()).hasSize(1);
        }

        @Test
        @DisplayName("주문 하나 — 없으면 404 SEC_017")
        void oneOrder() {
            given(historyApi.getOrder(USER, 77L, "o1")).willReturn(order("o1", "CANCELED"));

            assertThat(sut.getOrder(USER, "77", "o1").status()).isEqualTo(SecuritiesOrderStatus.CANCELED);
            assertThatThrownBy(() -> sut.getOrder(USER, "77", "nope")).isInstanceOf(EntityNotFoundException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_ORDER_NOT_FOUND);
            assertThatThrownBy(() -> sut.getOrder(USER, "77", " ")).isInstanceOf(EntityNotFoundException.class);
        }

        @Test
        @DisplayName("상태 표 — 정정 · 취소 대기는 아직 살아 있는 PENDING, 거절된 정정 · 취소는 OTHER")
        void statusTable() {
            assertThat(TossSecuritiesGateway.orderStatus("PENDING_CANCEL")).isEqualTo(SecuritiesOrderStatus.PENDING);
            assertThat(TossSecuritiesGateway.orderStatus("PENDING_REPLACE")).isEqualTo(SecuritiesOrderStatus.PENDING);
            assertThat(TossSecuritiesGateway.orderStatus("REPLACED")).isEqualTo(SecuritiesOrderStatus.REPLACED);
            assertThat(TossSecuritiesGateway.orderStatus("REJECTED")).isEqualTo(SecuritiesOrderStatus.REJECTED);
            assertThat(TossSecuritiesGateway.orderStatus("CANCEL_REJECTED")).isEqualTo(SecuritiesOrderStatus.OTHER);
            assertThat(TossSecuritiesGateway.orderStatus(null)).isEqualTo(SecuritiesOrderStatus.OTHER);
        }
    }

    @Test
    @DisplayName("기간 실현손익은 토스 API 에 없다 — 409 SEC_013")
    void realizedPnlUnsupported() {
        assertThatThrownBy(() -> sut.getRealizedPnl(USER, "77", LocalDate.now(CLOCK), LocalDate.now(CLOCK)))
            .isInstanceOf(InvalidValueException.class)
            .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
    }
}
