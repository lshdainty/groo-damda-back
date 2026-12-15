package io.groo.damda.namu.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.EntityNotFoundException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.api.NamuL1Apis;
import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.namu.dto.NamuAccountDetailDto;
import io.groo.damda.namu.dto.NamuAccountDto;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.HoldingSummary;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.RealizedPnl;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.SecuritiesTransaction;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesOrderGroup;
import io.groo.damda.securities.type.SecuritiesOrderSide;
import io.groo.damda.securities.type.SecuritiesOrderStatus;
import io.groo.damda.securities.type.SecuritiesTransactionKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static io.groo.damda.namu.service.NamuUpstreamFixture.respond;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 나무 게이트웨이 4b — 계좌 계열(보유 합치기 · 예수금 · 거래내역 · 주문 · 실현손익)과 종목 정보 · 호가. 가짜 상류에 나무 문서
 * 칸 이름 그대로의 JSON 을 태운다(실제 키 아님 — dev 나무 API 는 부르지 않는다). 계좌 고르기 · 실현손익 원본은 이미 시험된
 * 서비스라 목으로 둔다.
 */
class NamuSecuritiesGateway4bTest {

    private static final long USER = 7L;
    private static final String ACCOUNT = "33333333301";
    /** 2026-10-23 금 14:00 KST. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-23T05:00:00Z"), ZoneOffset.UTC);

    private NamuUpstreamFixture up;
    private NamuQueryService queryService;
    private NamuAccountDetailQueryService detailService;
    private NamuSecuritiesGateway sut;

    @BeforeEach
    void setUp() {
        up = new NamuUpstreamFixture(USER);
        queryService = mock(NamuQueryService.class);
        detailService = mock(NamuAccountDetailQueryService.class);
        given(queryService.resolveAccountNo(USER, null)).willReturn(ACCOUNT);
        given(queryService.resolveAccountNo(USER, ACCOUNT)).willReturn(ACCOUNT);
        NamuL1Apis a = up.apis();
        sut = new NamuSecuritiesGateway(a.krQuote(), a.gbQuote(), a.gbInquiry(), a.krInquiry(), a.common(), a.gold(),
            queryService, detailService, up.properties, CLOCK);
    }

    private static final String KR_BALANCE = """
        {"rsp_cd":"00000","rsp_msg":"ok",
         "Output_0":{"dca":"500000","nxt2_dd_dca":"480000","drn_pbl_amt":"470000","orr_pbl_amt4":"490000",
           "tot_eal_amt":"1100000","tot_eal_pls":"100000","pft_rt":"10.000000000"},
         "Output_1":[{"iem_cd":"005930","iem_nm":"가람전자","itg_bnc_qty":"10","phs_pr":"100000","now_pr":"110000",
           "eal_amt":"1100000","eal_pls_amt":"100000","pft_rt":"10.000000000"}]}
        """;

    private static final String GB_BALANCE = """
        {"rsp_cd":"00000","rsp_msg":"ok",
         "Output_0":{"fc_eal_amt":"1200.000","fc_eal_pls_amt":"200.000","pft_rt":"20.000000000"},
         "Output_1":[{"iem_cd":"MOA","iem_nm":"모아","cur_cd":"USD","cns_bse_bnc_qty":"5","sll_pbl_qty1":"5",
           "fc_avg_phs_pr":"200.000000","fc_sec_end_pr":"240.000000","fc_eal_amt":"1200.000",
           "fc_eal_pls_amt":"200.000","eal_pft_rt":"20.000000000","fc_fee":"1.500","fc_tax_amt":"0.000"}]}
        """;

    @Nested
    @DisplayName("계좌 · 보유 · 예수금")
    class AccountSide {

        @Test
        @DisplayName("계좌 목록 — accountId 는 계좌번호 · usable 은 그대로")
        void accounts() {
            given(queryService.getAccounts(USER)).willReturn(List.of(
                new NamuAccountDto.Account(ACCOUNT, "01", true), new NamuAccountDto.Account("9", "03", false)));

            assertThat(sut.getAccounts(USER)).containsExactly(
                new SecuritiesAccount(SecuritiesBroker.NAMU, ACCOUNT, ACCOUNT, "01", true),
                new SecuritiesAccount(SecuritiesBroker.NAMU, "9", "9", "03", false));
        }

        @Test
        @DisplayName("보유 — 국내 잔고 + 해외(미국) 잔고 두 콜을 서버가 합친다 · 매입은 평가 − 손익 · 수익률은 나무 % 그대로")
        void mergesDomesticAndOverseas() {
            respond(up.expect("/krstock/inquiry/v1/balance")
                .andExpect(jsonPath("$.Input_0.act_no").value(ACCOUNT))
                .andExpect(jsonPath("$.Input_0.qut_dit_cd").value("UNT")), KR_BALANCE);
            respond(up.expect("/gbstock/inquiry/v1/balance")
                .andExpect(jsonPath("$.Input_0.fc_sec_trd_nat_cd").value("200"))
                .andExpect(jsonPath("$.Input_0.cur_cd").value("USD")), GB_BALANCE);

            HoldingsOverview h = sut.getHoldings(USER, null);

            assertThat(h.accountId()).isEqualTo(ACCOUNT);
            assertThat(h.items()).extracting("symbol").containsExactly("005930", "MOA");
            assertThat(h.items().get(0).purchaseAmount()).isEqualTo("1000000");
            assertThat(h.items().get(0).currency()).isEqualTo("KRW");
            assertThat(h.items().get(1).purchaseAmount()).isEqualTo("1000.000");
            assertThat(h.items().get(1).sellableQuantity()).isEqualTo("5");
            assertThat(h.items().get(1).profitRate()).isEqualTo("20.000000000");
            assertThat(h.items().get(1).commission()).isEqualTo("1.500");
            assertThat(h.byCurrency()).containsExactly(
                new HoldingSummary("KRW", "1000000", "1100000", "100000", "10.000000000", null, null, 1),
                new HoldingSummary("USD", "1000.000", "1200.000", "200.000", "20.000000000", null, null, 1));
            assertThat(h.totalKrw()).isNull();
            up.server.verify();
        }

        @Test
        @DisplayName("보유 — 한쪽이 0건이면 그 통화 요약은 없다 · 계좌가 없으면 상류를 안 부르고 빈 보유")
        void oneSideEmptyAndNoAccount() {
            respond(up.expect("/krstock/inquiry/v1/balance"), KR_BALANCE);
            respond(up.expect("/gbstock/inquiry/v1/balance"), "{\"rsp_cd\":\"00000\",\"rsp_msg\":\"\"}");

            assertThat(sut.getHoldings(USER, null).byCurrency()).extracting(HoldingSummary::currency)
                .containsExactly("KRW");

            given(queryService.resolveAccountNo(8L, null)).willReturn(null);
            assertThat(sut.getHoldings(8L, null).items()).isEmpty();
            up.server.verify();
        }

        @Test
        @DisplayName("예수금 원화 — 국내 잔고 요약 한 콜로 예수금 · D+2 · 주문 가능(100%) · 출금 가능")
        void cashKrw() {
            respond(up.expect("/krstock/inquiry/v1/balance"), KR_BALANCE);

            CashBalance c = sut.getCash(USER, ACCOUNT, "KRW");

            assertThat(c).isEqualTo(new CashBalance(SecuritiesBroker.NAMU, ACCOUNT, "KRW", "500000", "480000", "490000",
                "470000", c.asOf()));
            up.server.verify();
        }

        @Test
        @DisplayName("예수금 달러 — 해외 증거금 USD 행 · 주문 가능 칸이 없어 null · 다른 통화는 400")
        void cashUsd() {
            respond(up.expect("/gbstock/inquiry/v1/margin"), """
                {"rsp_cd":"00000","rsp_msg":"ok","Output_0":[
                  {"cur_cd":"KRW","dca":"1"},
                  {"cur_cd":"USD","fc_dca":"1234.50","fc_drn_pbl_amt":"1200.00"}]}
                """);

            CashBalance c = sut.getCash(USER, null, "USD");

            assertThat(c.deposit()).isEqualTo("1234.50");
            assertThat(c.withdrawable()).isEqualTo("1200.00");
            assertThat(c.orderable()).isNull();
            assertThatThrownBy(() -> sut.getCash(USER, null, "JPY"))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_CURRENCY_UNSUPPORTED);
        }
    }

    @Nested
    @DisplayName("거래내역 — 연속조회 표를 불투명 커서로")
    class Transactions {

        @Test
        @DisplayName("역순 · 전체 조건으로 부르고 적요명으로 종류를 가른다 · 다음 쪽 표를 커서로 싸서 낸다")
        void firstPage() {
            HttpHeaders next = new HttpHeaders();
            next.set("cts", "NEXT-KEY");
            next.set("cts_flag", "Y");
            up.expect("/common/inquiry/v1/totalTransaction")
                .andExpect(jsonPath("$.Input_0.iqr_tp_cd").value("2"))
                .andExpect(jsonPath("$.Input_0.iqr_sta_dt").value("20261001"))
                .andExpect(jsonPath("$.Input_0.iqr_end_dt").value("20261023"))
                .andExpect(jsonPath("$.Input_0.act_trd_dtl_cd").value("00"))
                .andRespond(withSuccess("""
                    {"rsp_cd":"00000","rsp_msg":"ok","Output_0":[
                      {"cur_cd":"KRW","trd_dt":"20261022","iem_cd":"005930","iem_nm":"가람전자","trd_qty":"10",
                       "trd_uit_pr":"70000","trd_amt":"700000","trd_orn_fee":"105","tax_sum":"0",
                       "sps_cd_krl_anm":"주식매수"},
                      {"cur_cd":"KRW","trd_dt":"20261021","trd_amt":"1000","sps_cd_krl_anm":"알수없는적요"}]}
                    """, MediaType.APPLICATION_JSON).headers(next));

            CursorResponse<SecuritiesTransaction> page = sut.getTransactions(USER,
                new TransactionQuery(null, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 23), null, 20));

            assertThat(page.getContent()).extracting(SecuritiesTransaction::kind)
                .containsExactly(SecuritiesTransactionKind.BUY, SecuritiesTransactionKind.OTHER);
            assertThat(page.getContent().get(0).tradeDate()).isEqualTo("2026-10-22");
            assertThat(page.getContent().get(0).commission()).isEqualTo("105");
            assertThat(page.getContent().get(1).kindName()).isEqualTo("알수없는적요");
            assertThat(page.getMeta().isHasNext()).isTrue();
            assertThat(NamuCursors.decodeContinuation(page.getMeta().getNextCursor()))
                .isEqualTo(new NamuHttpClient.Continuation("NEXT-KEY", "Y"));
        }

        @Test
        @DisplayName("받은 커서로 다음 쪽 · 마지막 쪽이면 커서가 없다 · 계좌가 없으면 빈 페이지")
        void nextPage() {
            respond(up.expect("/common/inquiry/v1/totalTransaction"), "{\"rsp_cd\":\"00000\",\"Output_0\":[]}");
            String cursor = NamuCursors.encodeContinuation(new NamuHttpClient.Continuation("K", "Y"));

            CursorResponse<SecuritiesTransaction> page = sut.getTransactions(USER,
                new TransactionQuery(null, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 23), cursor, 20));

            assertThat(page.getMeta().isHasNext()).isFalse();
            given(queryService.resolveAccountNo(8L, null)).willReturn(null);
            assertThat(sut.getTransactions(8L, new TransactionQuery(null, LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 23), null, 20)).getContent()).isEmpty();
        }
    }

    @Nested
    @DisplayName("주문 조회 — 한 페이지 = 주문일 하루")
    class Orders {

        private static final String KR_ORDERS = """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":[
              {"itg_orr_no":"1001","iem_cd":"005930","iem_nm":"가람전자","sby_dit_cd_nm":"현금매수",
               "nmn_pr_tp_cd_nm":"지정가","orr_qty":"10","orr_pr":"70000","tot_cns_qty":"4","cns_avg_uit_pr":"69900",
               "cns_amt":"279600","ny_cns_qty":"6","can_qty":"0"},
              {"itg_orr_no":"1002","iem_cd":"005930","sby_dit_cd_nm":"현금매도","orr_qty":"3","tot_cns_qty":"3",
               "ny_cns_qty":"0","can_qty":"0"}]}
            """;

        private static final String US_ORDERS = """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":[
              {"orr_no":"55","oss_sby_dit_cd":"2","iem_cd":"MOA","iem_nm":"모아","orr_qty":"5","fc_orr_uit_pr":"230",
               "cns_qty":"0","ny_cns_orr_qty":"0","can_qty":"5","oss_ato_orr_sts_cd":"3","orr_sts_nm":"확인"}]}
            """;

        @Test
        @DisplayName("to 부터 하루씩 — 국내 · 해외 두 콜, 다음 커서는 전날 · 상태는 수량으로 가른다")
        void dayPage() {
            respond(up.expect("/krstock/inquiry/v1/dailyOrderExecution")
                .andExpect(jsonPath("$.Input_0.orr_dt").value("20261022"))
                .andExpect(jsonPath("$.Input_0.ost_cns_dit").value("0")), KR_ORDERS);
            respond(up.expect("/gbstock/inquiry/v1/unexecuted")
                .andExpect(jsonPath("$.Input_0.orr_dt").value("20261022")), US_ORDERS);

            CursorResponse<SecuritiesOrder> page = sut.getOrders(USER, null,
                new OrderQuery(null, LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 22), null, 20));

            assertThat(page.getContent()).extracting(SecuritiesOrder::orderId)
                .containsExactly("KR-20261022-1001", "KR-20261022-1002", "US-20261022-55");
            assertThat(page.getContent()).extracting(SecuritiesOrder::status).containsExactly(
                SecuritiesOrderStatus.PARTIAL_FILLED, SecuritiesOrderStatus.FILLED, SecuritiesOrderStatus.CANCELED);
            assertThat(page.getContent()).extracting(SecuritiesOrder::side).containsExactly(
                SecuritiesOrderSide.BUY, SecuritiesOrderSide.SELL, SecuritiesOrderSide.BUY);
            assertThat(page.getContent().get(2).statusName()).isEqualTo("확인");
            assertThat(page.getContent().get(0).orderedAt()).isEqualTo("2026-10-22");
            assertThat(NamuCursors.decodeDay(page.getMeta().getNextCursor())).isEqualTo(LocalDate.of(2026, 10, 21));
            up.server.verify();
        }

        @Test
        @DisplayName("OPEN 만 고르면 체결 대기만 · from 이 없으면 그 하루로 끝 · to 가 없으면 오늘")
        void openOnlyToday() {
            respond(up.expect("/krstock/inquiry/v1/dailyOrderExecution")
                .andExpect(jsonPath("$.Input_0.orr_dt").value("20261023")), KR_ORDERS);
            respond(up.expect("/gbstock/inquiry/v1/unexecuted"), US_ORDERS);

            CursorResponse<SecuritiesOrder> page = sut.getOrders(USER, null,
                new OrderQuery(SecuritiesOrderGroup.OPEN, null, null, null, 20));

            assertThat(page.getContent()).extracting(SecuritiesOrder::orderId).containsExactly("KR-20261023-1001");
            assertThat(page.getMeta().isHasNext()).isFalse();
        }

        @Test
        @DisplayName("주문 하나 — 서버가 만든 ID 의 날짜 · 갈래로 그날 그 주문만 묻는다 · 알아볼 수 없는 ID 는 404")
        void oneOrder() {
            respond(up.expect("/gbstock/inquiry/v1/unexecuted")
                .andExpect(jsonPath("$.Input_0.orr_dt").value("20261022"))
                .andExpect(jsonPath("$.Input_0.orr_no").value(55)), US_ORDERS);

            assertThat(sut.getOrder(USER, null, "US-20261022-55").status()).isEqualTo(SecuritiesOrderStatus.CANCELED);
            assertThatThrownBy(() -> sut.getOrder(USER, null, "garbage")).isInstanceOf(EntityNotFoundException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_ORDER_NOT_FOUND);
            up.server.verify();
        }

        @Test
        @DisplayName("주문 하나 — 그날 목록에 없으면 404")
        void orderNotInDay() {
            respond(up.expect("/krstock/inquiry/v1/dailyOrderExecution"), "{\"rsp_cd\":\"00000\"}");

            assertThatThrownBy(() -> sut.getOrder(USER, null, "KR-20261022-9"))
                .isInstanceOf(EntityNotFoundException.class);
        }
    }

    @Test
    @DisplayName("실현손익 — 옛 API(국내 tradingPnl · 미국 periodPnl)를 지나 통화별 합계와 줄로 옮긴다")
    void realizedPnl() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        LocalDate to = LocalDate.of(2026, 11, 30);
        given(detailService.getRealizedPnl(USER, ACCOUNT, from, to)).willReturn(new NamuAccountDetailDto.RealizedPnl(
            "143080", List.of(new NamuAccountDetailDto.KrPnlItem("005930", "가람전자", "10", "143080", "5.12")),
            "565.30", List.of(new NamuAccountDetailDto.UsPnlRow("2026-11-03", "2", "565.30", "3.10")), true));

        RealizedPnl r = sut.getRealizedPnl(USER, ACCOUNT, from, to);

        assertThat(r.totals()).containsExactly(new RealizedPnl.Total("KRW", "143080", null),
            new RealizedPnl.Total("USD", "565.30", null));
        assertThat(r.items()).containsExactly(
            new RealizedPnl.Item(null, "005930", "가람전자", "KRW", "10", "143080", "5.12"),
            new RealizedPnl.Item("2026-11-03", null, null, "USD", "2", "565.30", "3.10"));
        assertThat(r.truncated()).isTrue();
        assertThat(r.from()).isEqualTo("2026-11-01");

        given(detailService.getRealizedPnl(USER, null, from, to))
            .willReturn(new NamuAccountDetailDto.RealizedPnl(null, null, null, null, false));
        assertThat(sut.getRealizedPnl(USER, null, from, to).totals()).as("양쪽 다 실패면 빈 합계").isEmpty();
    }

    @Test
    @DisplayName("종목 정보 · 호가 — 상세 한 번(같은 응답) · 마스터에 없는 종목은 건너뛴다")
    void instrumentInfoAndOrderbook() {
        ResolvedInstrument samsung = new ResolvedInstrument("KOSPI", "005930", "KR", "KRW", InstrumentKind.STOCK,
            "STOCK", null);
        String quote = """
            {"rsp_cd":"00000","Output_0":{"iem_cd":"005930","iem_nm":"가람전자","stck_prpr":"70000",
              "hoga_bsop_hour":"093015","askp1":"70100","askp_rsqn1":"5","bstp_kor_isnm":"전기전자",
              "stck_lstn_date":"19750611","lstn_stcn_unit0":"100","sltr_yn":"Y"}}
            """;
        respond(up.expect("/krstock/quote/v1/currentPrice"), quote);
        respond(up.expect("/krstock/quote/v1/currentPrice"), quote);

        List<InstrumentInfo> infos = sut.getInstrumentInfo(USER, List.of(samsung, ResolvedInstrument.unresolved("X")));

        assertThat(infos).singleElement().satisfies(i -> {
            assertThat(i.sector()).isEqualTo("전기전자");
            assertThat(i.securityType()).isEqualTo("STOCK");
            assertThat(i.warnings()).extracting("warningType").containsExactly("LIQUIDATION_TRADING");
        });
        assertThat(sut.getOrderbook(USER, samsung).asks()).extracting("price").containsExactly("70100");
        assertThatThrownBy(() -> sut.getTrades(USER, ResolvedInstrument.unresolved("X"), 5))
            .isInstanceOf(InvalidValueException.class);
        up.server.verify();
    }
}
