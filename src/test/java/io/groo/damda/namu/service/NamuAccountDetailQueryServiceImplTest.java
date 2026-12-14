package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.namu.dto.NamuAccountDetailDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static io.groo.damda.namu.service.NamuUpstreamFixture.respond;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 13b-0 — 나무 "계좌 자세히"(계좌 자산 · 실현손익 · 권리). 가짜 상류로 문서의 응답 모양을 태운다.
 * 시계는 2026-10-23 로 고정한다(지난 권리의 "올해 1월 1일" 이 실행일에 흔들리지 않게).
 */
class NamuAccountDetailQueryServiceImplTest {

    private static final long USER = 7L;
    private static final String ACCT = "33333333301";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-23T05:00:00Z"), ZoneOffset.UTC);

    private NamuUpstreamFixture up;
    private NamuQueryService namuQueryService;
    private NamuAccountDetailQueryServiceImpl sut;

    @BeforeEach
    void setUp() {
        up = new NamuUpstreamFixture(USER);
        namuQueryService = org.mockito.Mockito.mock(NamuQueryService.class);
        given(namuQueryService.resolveAccountNo(USER, null)).willReturn(ACCT);
        sut = up.accountDetailService(namuQueryService, CLOCK);
    }

    @Test
    @DisplayName("계좌 자산 — assetStatus 요청(시가평가 · 총자산 · UNT · 정규장)과 칸 옮기기")
    void assets() {
        respond(up.expect("/krstock/inquiry/v1/assetStatus")
            .andExpect(jsonPath("$.Input_0.act_no").value(ACCT))
            .andExpect(jsonPath("$.Input_0.eal_aly_cd").value("2"))
            .andExpect(jsonPath("$.Input_0.aet_bse").value("2"))
            .andExpect(jsonPath("$.Input_0.qut_dit_cd").value("UNT"))
            .andExpect(jsonPath("$.Input_0.aly_qut_cd").value("1")), """
            {"rsp_cd":"00166","rsp_msg":"정상적으로 조회되었습니다.",
             "Output_0":{"tot_aet_amt":"2034567890","nas_amt":"2000000000","dca":"1500000",
                         "nxt2_dd_dca":"1400000","drn_pbl_amt":"1300000","stk_orr_pbl_amt":"9"}}
            """);

        assertThat(sut.getAssetStatus(USER)).isEqualTo(new NamuAccountDetailDto.AssetStatus(
            "2034567890", "2000000000", "1500000", "1400000", "1300000"));
    }

    @Test
    @DisplayName("계좌 자산 — 계좌가 없거나 칸이 비면 null 칸")
    void assetsEmpty() {
        given(namuQueryService.resolveAccountNo(8L, null)).willReturn(null);
        assertThat(sut.getAssetStatus(8L)).isEqualTo(new NamuAccountDetailDto.AssetStatus(null, null, null, null, null));

        respond(up.expect("/krstock/inquiry/v1/assetStatus"), "{\"Output_0\":{\"dca\":\"1\",\"tot_aet_amt\":\"\"}}");
        NamuAccountDetailDto.AssetStatus a = sut.getAssetStatus(USER);
        assertThat(a.deposit()).isEqualTo("1");
        assertThat(a.totalAssets()).isNull();
    }

    @Test
    @DisplayName("실현손익 — 국내 종목별 + 미국 날짜별, 판 것만, 두 조회를 이 차례로 직렬")
    void realizedPnl() {
        respond(up.expect("/krstock/inquiry/v1/tradingPnl")
            .andExpect(jsonPath("$.Input_0.iqr_sta_dt").value("20260801"))
            .andExpect(jsonPath("$.Input_0.iqr_end_dt").value("20261023")), """
            {"rsp_cd":"00166","rsp_msg":"ok",
             "Output_0":{"pls_amt":"125000"},
             "Output_1":[{"iem_cd":"005930","iem_nm":"가람전자 아주 긴 종목 이름 우선주 테스트","sll_qty":"10","pls_amt":"150000","pft_rt":"12.5"},
                         {"iem_cd":"000660","iem_nm":"별빛반도체","sll_qty":"0","pls_amt":"0","pft_rt":"0"},
                         {"iem_cd":"035420","iem_nm":"숲길소재","sll_qty":"5","pls_amt":"-25000","pft_rt":"-3.1"}]}
            """);
        respond(up.expect("/gbstock/inquiry/v1/periodPnl")
            .andExpect(jsonPath("$.Input_0.iqr_dit").value("2"))
            .andExpect(jsonPath("$.Input_0.sta_orr_dt").value("20260801"))
            .andExpect(jsonPath("$.Input_0.end_orr_dt").value("20261023"))
            .andExpect(jsonPath("$.Input_0.iem_cd").value(""))
            .andExpect(jsonPath("$.Input_0.trd_cur_cd").value("USD"))
            .andExpect(jsonPath("$.Input_0.fc_sec_trd_nat_cd").value("200")), """
            {"rsp_cd":"00000","rsp_msg":"ok",
             "Output_0":{"fc_rzt_pls_sum":"1412370"},
             "Output_1":[{"orr_dt":"20261002","sll_qty":"15","fc_rzt_pls":"1412370","fc_rzt_pft_rt":"8.2"},
                         {"orr_dt":"20261001","sll_qty":"0","fc_rzt_pls":"0"}]}
            """);

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 10, 23));

        assertThat(r.krTotal()).isEqualTo("125000");
        assertThat(r.krItems()).extracting(NamuAccountDetailDto.KrPnlItem::symbol).containsExactly("005930", "035420");
        assertThat(r.krItems().get(1)).isEqualTo(
            new NamuAccountDetailDto.KrPnlItem("035420", "숲길소재", "5", "-25000", "-3.1"));
        assertThat(r.usTotal()).isEqualTo("1412370");
        assertThat(r.usRows()).containsExactly(new NamuAccountDetailDto.UsPnlRow("2026-10-02", "15", "1412370", "8.2"));
        up.server.verify();
    }

    /**
     * #468 회귀 — 실현손익을 통합 API({@code /common/inquiry/v1/tradingPnl} · {@code periodPnl})로 옮기자 dev 실계좌에서
     * 미국 합계가 2,074,821 → 565,636 으로 바뀌고, 미국 줄이 내림차순이 되고, 숫자에 소수 자리가 붙었다(143080 → 143080.000).
     * 예전 API 로 되돌린 뒤 응답이 <b>#468 전과 값 · 형식 · 순서까지</b> 같은지를 실계좌 모양의 고정 응답으로 본다.
     *
     * <ul>
     *   <li>합계는 머리({@code Output_0})에서 온다 — 줄을 다시 더하지 않는다(미국 줄 합 2,499,188 ≠ 합계 2,074,821).</li>
     *   <li>줄 순서는 상류 그대로다(미국은 주문일 오름차순으로 온다).</li>
     *   <li>숫자는 상류 문자열 그대로다 — 소수 자리를 붙이거나 떼지 않는다.</li>
     *   <li>통합 API 는 부르지 않는다 — 가짜 상류가 기대하지 않은 경로를 받으면 시험이 깨진다.</li>
     * </ul>
     */
    @Test
    @DisplayName("#468 회귀 — 실계좌 모양: 합계는 Output_0 · 줄 순서는 상류 그대로 · 숫자는 상류 문자열 그대로 · 예전 API 만 부른다")
    void realizedPnlSameAsBefore468() {
        respond(up.expect("/krstock/inquiry/v1/tradingPnl")
            .andExpect(jsonPath("$.Input_0.act_no").value(ACCT))
            .andExpect(jsonPath("$.Input_0.iqr_sta_dt").value("20260101"))
            .andExpect(jsonPath("$.Input_0.iqr_end_dt").value("20261214")), """
            {"rsp_cd":"00000","rsp_msg":"정상적으로 조회가 완료되었습니다.",
             "Output_0":{"byn_qty":"60","byn_fee":"312","byn_cnt":"4","byn_amt":"4182000","sll_qty":"35",
                         "sll_tax_sum":"9840","sll_cnt":"3","sll_amt":"4920000","sll_abk_amt":"4766920",
                         "pls_amt":"143080","pft_rt":"3.0015"},
             "Output_1":[
               {"iem_cd":"005930","iem_nm":"삼성전자","byn_qty":"20","byn_uit_pr":"80100","byn_fee":"240","byn_cnt":"2",
                "byn_amt":"1602000","sll_qty":"10","sll_uit_pr":"68500","sll_tax_sum":"1370","sll_cnt":"1",
                "sll_amt":"685000","sll_abk_amt":"801020","pls_amt":"-116020","pft_rt":"-14.4839"},
               {"iem_cd":"000660","iem_nm":"SK하이닉스","byn_qty":"0","byn_uit_pr":"0","byn_fee":"0","byn_cnt":"0",
                "byn_amt":"0","sll_qty":"25","sll_uit_pr":"169400","sll_tax_sum":"8470","sll_cnt":"2",
                "sll_amt":"4235000","sll_abk_amt":"3975900","pls_amt":"259100","pft_rt":"6.5168"},
               {"iem_cd":"035420","iem_nm":"NAVER","byn_qty":"40","byn_uit_pr":"64500","byn_fee":"72","byn_cnt":"1",
                "byn_amt":"2580000","sll_qty":"0","sll_uit_pr":"0","sll_tax_sum":"0","sll_cnt":"0",
                "sll_amt":"0","sll_abk_amt":"0","pls_amt":"0","pft_rt":"0"}]}
            """);
        respond(up.expect("/gbstock/inquiry/v1/periodPnl")
            .andExpect(jsonPath("$.Input_0.iqr_dit").value("2"))
            .andExpect(jsonPath("$.Input_0.sta_orr_dt").value("20260101"))
            .andExpect(jsonPath("$.Input_0.end_orr_dt").value("20261214"))
            .andExpect(jsonPath("$.Input_0.trd_cur_cd").value("USD"))
            .andExpect(jsonPath("$.Input_0.fc_sec_trd_nat_cd").value("200")), """
            {"rsp_cd":"00000","rsp_msg":"정상적으로 조회가 완료되었습니다.",
             "Output_0":{"byn_qty_sum":"120","fc_byn_amt_sum":"21350400.000","sll_qty_sum":"84",
                         "fc_sll_amt_sum":"17890221.000","fc_sby_pls_sum":"2101633.000","fc_sby_pft_rt":"13.3125",
                         "fc_sdr_xps_sum":"26812.000","fc_rzt_pls_sum":"2074821.000","fc_rzt_pft_rt":"13.1426"},
             "Output_1":[
               {"orr_dt":"20260512","fc_sec_trd_nat_cd":"200","fc_sec_trd_nat_nm":"미국","trd_cur_cd":"USD",
                "byn_qty":"0","sll_qty":"19","fc_rzt_pls":"412300.000","fc_rzt_pft_rt":"11.2041"},
               {"orr_dt":"20260611","fc_sec_trd_nat_cd":"200","fc_sec_trd_nat_nm":"미국","trd_cur_cd":"USD",
                "byn_qty":"0","sll_qty":"20","fc_rzt_pls":"655120.000","fc_rzt_pft_rt":"16.0337"},
               {"orr_dt":"20260618","fc_sec_trd_nat_cd":"200","fc_sec_trd_nat_nm":"미국","trd_cur_cd":"USD",
                "byn_qty":"0","sll_qty":"10","fc_rzt_pls":"-88431.000","fc_rzt_pft_rt":"-4.0192"},
               {"orr_dt":"20260626","fc_sec_trd_nat_cd":"200","fc_sec_trd_nat_nm":"미국","trd_cur_cd":"USD",
                "byn_qty":"0","sll_qty":"25","fc_rzt_pls":"1120005.000","fc_rzt_pft_rt":"21.7710"},
               {"orr_dt":"20260710","fc_sec_trd_nat_cd":"200","fc_sec_trd_nat_nm":"미국","trd_cur_cd":"USD",
                "byn_qty":"0","sll_qty":"10","fc_rzt_pls":"400194.000","fc_rzt_pft_rt":"9.8813"}]}
            """);

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 14));

        // 국내 — 합계는 Output_0.pls_amt, 판 것만, 숫자는 상류 문자열("143080" 이지 "143080.000" 이 아니다).
        assertThat(r.krTotal()).isEqualTo("143080");
        assertThat(r.krItems()).containsExactly(
            new NamuAccountDetailDto.KrPnlItem("005930", "삼성전자", "10", "-116020", "-14.4839"),
            new NamuAccountDetailDto.KrPnlItem("000660", "SK하이닉스", "25", "259100", "6.5168"));
        // 미국 — 합계는 Output_0.fc_rzt_pls_sum(줄 합 2,499,188 이 아니다), 줄은 주문일 오름차순 그대로.
        assertThat(r.usTotal()).isEqualTo("2074821.000");
        assertThat(r.usRows()).extracting(NamuAccountDetailDto.UsPnlRow::date)
            .containsExactly("2026-05-12", "2026-06-11", "2026-06-18", "2026-06-26", "2026-07-10");
        assertThat(r.usRows().get(0)).isEqualTo(
            new NamuAccountDetailDto.UsPnlRow("2026-05-12", "19", "412300.000", "11.2041"));
        assertThat(r.usRows().get(2).profit()).isEqualTo("-88431.000");
        assertThat(r.truncated()).isFalse();
        up.server.verify();
    }

    @Test
    @DisplayName("#468 회귀 — 숫자를 BigDecimal 로 다시 쓰지 않는다: 부호 · 앞자리 0 · 숫자 토큰도 상류 글자 그대로(앞뒤 공백만 걷는다)")
    void realizedPnlKeepsUpstreamText() {
        respond(up.expect("/krstock/inquiry/v1/tradingPnl"), """
            {"rsp_cd":"00000","rsp_msg":"ok",
             "Output_0":{"pls_amt":" +000143080 "},
             "Output_1":[{"iem_cd":"005930","iem_nm":"삼성전자","sll_qty":"010","pls_amt":"+1.50","pft_rt":1.0E+1}]}
            """);
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), """
            {"rsp_cd":"00000","rsp_msg":"ok",
             "Output_0":{"fc_rzt_pls_sum":2074821.000},
             "Output_1":[{"orr_dt":"20260512","sll_qty":19,"fc_rzt_pls":"412300.000","fc_rzt_pft_rt":"11.20"}]}
            """);

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 14));

        assertThat(r.krTotal()).isEqualTo("+000143080");
        assertThat(r.krItems()).containsExactly(
            new NamuAccountDetailDto.KrPnlItem("005930", "삼성전자", "010", "+1.50", "1.0E+1"));
        assertThat(r.usTotal()).isEqualTo("2074821.000");
        assertThat(r.usRows()).containsExactly(new NamuAccountDetailDto.UsPnlRow("2026-05-12", "19", "412300.000", "11.20"));
        up.server.verify();
    }

    @Test
    @DisplayName("한쪽 조회가 실패하면 그쪽만 null — 다른 쪽은 남는다 (미국 실패)")
    void oneSideFails() {
        respond(up.expect("/krstock/inquiry/v1/tradingPnl"),
            "{\"Output_0\":{\"pls_amt\":\"1\"},\"Output_1\":[{\"iem_cd\":\"005930\",\"sll_qty\":\"1\",\"pls_amt\":\"1\"}]}");
        up.expect("/gbstock/inquiry/v1/periodPnl").andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 23));

        assertThat(r.krTotal()).isEqualTo("1");
        assertThat(r.krItems()).hasSize(1);
        assertThat(r.usTotal()).isNull();
        assertThat(r.usRows()).isNull();
    }

    @Test
    @DisplayName("한쪽 조회가 실패하면 그쪽만 null (국내 429 · 미국은 0건)")
    void krRateLimited() {
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"),
            "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"조회할 내역이 없습니다.\"}");

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 23));

        assertThat(r.krTotal()).isNull();
        assertThat(r.krItems()).isNull();
        assertThat(r.usTotal()).isNull();
        assertThat(r.usRows()).as("0건은 실패가 아니라 빈 목록").isEmpty();
    }

    @Test
    @DisplayName("기간이 거꾸로면 400 · 계좌가 없으면 빈 손익")
    void rangeAndNoAccount() {
        assertThatThrownBy(() -> sut.getRealizedPnl(USER, LocalDate.of(2026, 10, 23), LocalDate.of(2026, 10, 1)))
            .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> sut.getRealizedPnl(USER, null, LocalDate.of(2026, 10, 1)))
            .isInstanceOf(InvalidValueException.class);

        given(namuQueryService.resolveAccountNo(8L, null)).willReturn(null);
        assertThat(sut.getRealizedPnl(8L, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 23)))
            .isEqualTo(new NamuAccountDetailDto.RealizedPnl(null, null, null, null, false));
    }

    @Test
    @DisplayName("권리 예정 — rightsScheduled(Output_0 배열) · 유형 이름 · 배정수량")
    void rightsScheduled() {
        respond(up.expect("/krstock/inquiry/v1/rightsScheduled")
            .andExpect(jsonPath("$.Input_0.act_no").value(ACCT)), """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":[
              {"iem_cd":"005930","iem_nm":"가람전자","rit_tp_cd":"01","rit_tp_nm":"배당","aloc_qty":"100","bse_dt":"20261230"},
              {"iem_cd":"000660","iem_nm":"별빛반도체","rit_tp_cd":"05","rit_tp_nm":"신주인수권증서","aloc_qty":"1000"}]}
            """);

        List<NamuAccountDetailDto.Right> rights = sut.getRights(USER, "scheduled", null).items();

        assertThat(rights).containsExactly(
            new NamuAccountDetailDto.Right("005930", "가람전자", "01", "배당", "2026-12-30", "100", null, null),
            new NamuAccountDetailDto.Right("000660", "별빛반도체", "05", "신주인수권증서", null, "1000", null, null));
    }

    @Test
    @DisplayName("권리 지난 것 — rightsHeld · 시작일은 올해 1월 1일(고정 시계) · 유형 이름 없음 · 전체 유형")
    void rightsHeld() {
        respond(up.expect("/krstock/inquiry/v1/rightsHeld")
            .andExpect(jsonPath("$.Input_0.sta_dt").value("20260101"))
            .andExpect(jsonPath("$.Input_0.act_no").value(ACCT))
            .andExpect(jsonPath("$.Input_0.rit_tp_cd").value("")), """
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":{"sta_dt":"20260101"},
             "Output_1":[{"iem_cd":"005930","iem_nm":"가람전자","rit_tp_cd":"01","bse_dt":"20260630",
                          "hld_qty":"100","rit_aloc_amt":"36100","aloc_amt_pym_dt":"20260820"}]}
            """);

        assertThat(sut.getRights(USER, "held", null).items()).containsExactly(
            new NamuAccountDetailDto.Right("005930", "가람전자", "01", null, "2026-06-30", "100", "36100", "2026-08-20"));
    }

    @Test
    @DisplayName("권리 지난 것 — from 을 주면 그 날부터 · 모르는 kind 는 400 · 계좌가 없으면 빈 목록")
    void rightsHeldFromAndInvalidKind() {
        respond(up.expect("/krstock/inquiry/v1/rightsHeld")
            .andExpect(jsonPath("$.Input_0.sta_dt").value("20260401")),
            "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"조회할 내역이 없습니다.\"}");
        assertThat(sut.getRights(USER, "held", LocalDate.of(2026, 4, 1)).items()).isEmpty();

        assertThatThrownBy(() -> sut.getRights(USER, "all", null)).isInstanceOf(InvalidValueException.class);

        given(namuQueryService.resolveAccountNo(8L, null)).willReturn(null);
        assertThat(sut.getRights(8L, "scheduled", null).items()).isEmpty();
        up.server.verify();
    }

    // === 연속조회 (cts · cts_flag 는 응답 헤더) ===

    private static org.springframework.test.web.client.ResponseCreator page(String json, String cts, String flag) {
        org.springframework.test.web.client.response.DefaultResponseCreator c =
            withSuccess(json, org.springframework.http.MediaType.APPLICATION_JSON);
        if (cts != null) {
            c.header("cts", cts);
        }
        if (flag != null) {
            c.header("cts_flag", flag);
        }
        return c;
    }

    private static String krPnl(String symbol, String profit) {
        return "{\"rsp_cd\":\"00166\",\"rsp_msg\":\"ok\",\"Output_0\":{\"pls_amt\":\"999\"},"
            + "\"Output_1\":[{\"iem_cd\":\"" + symbol + "\",\"iem_nm\":\"" + symbol
            + "\",\"sll_qty\":\"1\",\"pls_amt\":\"" + profit + "\",\"pft_rt\":\"1\"}]}";
    }

    @Test
    @DisplayName("연속조회 — cts_flag Y 면 직전 cts · cts_flag 를 요청 헤더에 실어 다음 쪽을 모은다")
    void followsContinuation() {
        up.expect("/krstock/inquiry/v1/tradingPnl")
            .andExpect(request -> assertThat(request.getHeaders().containsHeader("cts")).isFalse()) // 첫 쪽엔 cts 없음
            .andRespond(page(krPnl("A", "10"), "KEY-1", "Y"));
        up.expect("/krstock/inquiry/v1/tradingPnl")
            .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("cts", "KEY-1"))
            .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("cts_flag", "Y"))
            .andRespond(page(krPnl("B", "20"), "KEY-1-END", "N"));
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"조회할 내역이 없습니다.\"}");

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 10, 23));

        assertThat(r.krItems()).extracting(NamuAccountDetailDto.KrPnlItem::symbol).containsExactly("A", "B");
        assertThat(r.krTotal()).as("요약은 처음 온 것").isEqualTo("999");
        assertThat(r.truncated()).isFalse();
        up.server.verify();
    }

    @Test
    @DisplayName("연속조회 — 최대 쪽 수에서 멈추고 truncated 로 알린다 (조용히 덜 세지 않는다)")
    void stopsAtMaxPages() {
        up.properties.setMaxContinuationPages(2);
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(page(krPnl("A", "10"), "K1", "Y"));
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(page(krPnl("B", "20"), "K2", "Y"));
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"x\"}");

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 10, 23));

        assertThat(r.krItems()).hasSize(2);
        assertThat(r.truncated()).isTrue();
        up.server.verify();
    }

    @Test
    @DisplayName("연속조회 — cts 가 직전과 같으면 중단한다 (무한 루프 방지)")
    void stopsWhenCtsRepeats() {
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(page(krPnl("A", "10"), "SAME", "Y"));
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(page(krPnl("B", "20"), "SAME", "Y"));
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"x\"}");

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 10, 23));

        assertThat(r.krItems()).hasSize(2);
        assertThat(r.truncated()).isFalse();
        up.server.verify();
    }

    @Test
    @DisplayName("권리 지난 것 · 예정도 연속조회를 따른다")
    void rightsFollowContinuation() {
        up.expect("/krstock/inquiry/v1/rightsScheduled").andRespond(page(
            "{\"Output_0\":[{\"iem_cd\":\"A\",\"rit_tp_cd\":\"01\"}]}", "R1", "Y"));
        up.expect("/krstock/inquiry/v1/rightsScheduled")
            .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("cts", "R1"))
            .andRespond(page("{\"Output_0\":[{\"iem_cd\":\"B\",\"rit_tp_cd\":\"01\"}]}", "R2", "N"));

        assertThat(sut.getRights(USER, "scheduled", null).items()).extracting(NamuAccountDetailDto.Right::symbol)
            .containsExactly("A", "B");
        up.server.verify();
    }

    @Test
    @DisplayName("0건 — 성공 코드에 블록이 없으면 빈 값 (권리 예정 없음 · 매매 없는 기간 · 자산 응답 비어 있음)")
    void emptyIsNotError() {
        String none = "{\"rsp_cd\":\"00000\",\"rsp_msg\":\"\"}";
        respond(up.expect("/krstock/inquiry/v1/rightsScheduled"), none);
        respond(up.expect("/krstock/inquiry/v1/tradingPnl"), none);
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), none);
        respond(up.expect("/krstock/inquiry/v1/assetStatus"), none);

        assertThat(sut.getRights(USER, "scheduled", null).items()).isEmpty();
        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 23));
        assertThat(r.krItems()).isEmpty();
        assertThat(r.usRows()).isEmpty();
        assertThat(r.krTotal()).isNull();
        assertThat(sut.getAssetStatus(USER).totalAssets()).isNull();
        up.server.verify();
    }

    @Test
    @DisplayName("연속조회 쪽 간격은 유량 조절기가 둔다 — 고정 200ms 잠 대신 초당 한도로 (문서: 초당 5회 · 0.2초 이상)")
    void pacesPagesThroughRateLimiter() {
        // 초당 1건짜리 조절기 + 손으로 미는 시계 — 3쪽이면 둘째 · 셋째 쪽 앞에서 창 하나(1초)씩 기다려야 한다.
        ManualClock clock = new ManualClock(0);
        up = new NamuUpstreamFixture(new SlidingWindowRateLimiter(1, Duration.ofSeconds(1), clock, clock), USER);
        up.properties.setRateLimitMaxWaitMs(1_000);
        sut = up.accountDetailService(namuQueryService, CLOCK);
        up.expect("/krstock/inquiry/v1/rightsScheduled").andRespond(page(
            "{\"Output_0\":[{\"iem_cd\":\"A\"}]}", "R1", "Y"));
        up.expect("/krstock/inquiry/v1/rightsScheduled").andRespond(page(
            "{\"Output_0\":[{\"iem_cd\":\"B\"}]}", "R2", "Y"));
        up.expect("/krstock/inquiry/v1/rightsScheduled").andRespond(page(
            "{\"Output_0\":[{\"iem_cd\":\"C\"}]}", null, "N"));

        assertThat(sut.getRights(USER, "scheduled", null).items()).hasSize(3);

        // 잠은 조절기에서만 잔다 — 쪽 사이 둘, 각각 창 하나. 서비스가 따로 자면 여기 더 붙는다.
        assertThat(clock.slept()).as("3쪽이면 쪽 사이 대기 둘").containsExactly(1_000L, 1_000L);
        up.server.verify();
    }

    @Test
    @DisplayName("재검수 — 2쪽째가 429 면 모은 데까지 내고 truncated (1쪽째 429 는 그쪽 null)")
    void rateLimitOnLaterPageTruncates() {
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(page(krPnl("A", "10"), "K1", "Y"));
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"x\"}");

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 10, 23));

        assertThat(r.krItems()).extracting(NamuAccountDetailDto.KrPnlItem::symbol).containsExactly("A");
        assertThat(r.truncated()).isTrue();
        up.server.verify();
    }

    @Test
    @DisplayName("재검수 — 코드(00165 · 00218 · XA109)로만 알리는 연속조회는 잘렸다고 표시한다")
    void codeOnlyContinuationIsTruncated() {
        respond(up.expect("/krstock/inquiry/v1/tradingPnl"),
            krPnl("A", "10").replace("\"00166\"", "\"00165\""));
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"x\"}");
        respond(up.expect("/krstock/inquiry/v1/rightsScheduled"),
            "{\"rsp_cd\":\"00218\",\"rsp_msg\":\"계속 조회\",\"Output_0\":[{\"iem_cd\":\"A\"}]}");

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 10, 23));
        assertThat(r.krItems()).hasSize(1);
        assertThat(r.truncated()).isTrue();

        NamuAccountDetailDto.Rights rights = sut.getRights(USER, "scheduled", null);
        assertThat(rights.items()).hasSize(1);
        assertThat(rights.truncated()).isTrue();
    }

    @Test
    @DisplayName("재검수 — 중간 쪽이 실패하면 앞 쪽을 붙여 성공으로 내지 않는다 (실현손익 그쪽 null · 권리 502)")
    void middlePageFailure() {
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(page(krPnl("A", "10"), "K1", "Y"));
        up.expect("/krstock/inquiry/v1/tradingPnl").andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        respond(up.expect("/gbstock/inquiry/v1/periodPnl"), "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"x\"}");
        up.expect("/krstock/inquiry/v1/rightsScheduled").andRespond(page("{\"Output_0\":[{\"iem_cd\":\"A\"}]}", "R1", "Y"));
        up.expect("/krstock/inquiry/v1/rightsScheduled").andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        NamuAccountDetailDto.RealizedPnl r = sut.getRealizedPnl(USER, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 10, 23));
        assertThat(r.krTotal()).isNull();
        assertThat(r.krItems()).isNull();

        assertThatThrownBy(() -> sut.getRights(USER, "scheduled", null))
            .isInstanceOf(io.groo.core.exception.ExternalServiceException.class);
    }
}
