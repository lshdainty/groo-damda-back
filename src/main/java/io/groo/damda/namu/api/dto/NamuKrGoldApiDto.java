package io.groo.damda.namu.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.groo.damda.namu.client.dto.NamuMessage;
import io.groo.damda.namu.client.dto.NamuResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * 나무증권(NH PLUG) 원본 요청 · 응답 — 국내금현물 조회 · 시세 — 주문가능수량 · 주문체결 · 잔고 · 현재가 · 일별 투자자 · 일별추이 · 변동거래.
 *
 * <p><b>문서({@code llms-full.txt} 2026-12-03 · API명세서 261015)를 이름 · 블록 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다.
 * <ul>
 *   <li>필드 이름은 문서의 영문 코드 그대로다(snake_case). 자바 관례보다 문서와 1:1 이 먼저다 — 이름을 바꾸면 문서와 대조할 수 없다.</li>
 *   <li>블록({@code Output_0} · {@code Output_1} …)도 문서의 순서 · 객체/배열 구분 그대로다. 블록은 데이터가 있을 때만 온다(없으면 null).</li>
 *   <li>문서가 숫자로 적은 칸((정수) · (실수))은 {@link BigDecimal}, 표기 없는 칸은 문자열이다. 정수도 BigDecimal 인 이유 —
 *       금액 · 수량이 대부분이고, 길이 18 자리 정수는 long 을 넘볼 수 있으며, 나무가 숫자를 문자열로 보내도 그대로 읽힌다.</li>
 *   <li>요청 레코드의 각 칸에 필수 · 선택을 적었다. null 칸은 보내지 않는다.</li>
 * </ul>
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class NamuKrGoldApiDto {

    private NamuKrGoldApiDto() {
    }

    /**
     * {@code /krgold/inquiry/v1/goldOrderableQuantity} 요청 {@code Input_0} — 금현물 주문가능수량조회.
     *
     * <p>필수: {@code act_no} · {@code sby_dit_cd} · {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoldOrderableQuantityRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 매매구분코드 / 길이 1 / 1.매도 2.매수 */
            String sby_dit_cd,
            /** 선택 — 주문가격 / 길이 15.3 */
            BigDecimal orr_pr,
            /** 필수 — 종목코드 / 길이 12 / 예시&gt; 금 1kg인 경우, M04020000 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krgold/inquiry/v1/goldOrderableQuantity} 응답 봉투 — 금현물 주문가능수량조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record GoldOrderableQuantityResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") GoldOrderableQuantityOutput0 output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null;
        }
    }

    /** {@code /krgold/inquiry/v1/goldOrderableQuantity} 응답 {@code Output_0} (객체). */
    public record GoldOrderableQuantityOutput0(
            /** 주문가능수량 / 길이 10 */
            BigDecimal orr_pbl_qty,
            /** 주문가능금액9 / 길이 18 */
            BigDecimal orr_pbl_amt
    ) {
    }

    /**
     * {@code /krgold/inquiry/v1/goldExecution} 요청 {@code Input_0} — 금현물 주문체결조회.
     *
     * <p>필수: {@code orr_dt} · {@code act_no} · {@code ost_cns_dit}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoldExecutionRequest(
            /** 필수 — 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 통합주문번호 / 길이 10 */
            BigDecimal itg_orr_no,
            /** 선택 — 주문시장코드 / 길이 2 / 08.금현물 */
            String orr_mkt_cd,
            /** 필수 — 체결구분 / 길이 1 / 0.전체 1.미체결 2.체결 */
            String ost_cns_dit
    ) {
    }

    /**
     * {@code /krgold/inquiry/v1/goldExecution} 응답 봉투 — 금현물 주문체결조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record GoldExecutionResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<GoldExecutionOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krgold/inquiry/v1/goldExecution} 응답 {@code Output_0} (배열 한 줄). */
    public record GoldExecutionOutput0(
            /** 통합주문번호 / 길이 11 */
            BigDecimal itg_orr_no,
            /** 주문시장코드명 / 길이 50 */
            String orr_mkt_cd_nm,
            /** 원통합주문번호 / 길이 11 */
            BigDecimal org_itg_orr_no,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 50 */
            String iem_nm,
            /** 매매구분코드명 / 길이 50 */
            String sby_dit_cd_nm,
            /** 대출일자 / 길이 8 */
            String lon_dt,
            /** 신용대출코드 / 길이 20 / 00.일반거래 01.유통융자 02.자기융자 03.유통대주 04.자기대주 10.매입자금대출 */
            String cfd_lon_cd,
            /** 호가유형코드명 / 길이 30 */
            String nmn_pr_tp_cd_nm,
            /** 주문조건구분코드명 / 길이 60 */
            String orr_cnd_dit_cd_nm,
            /** 주문수량 / 길이 19 */
            BigDecimal orr_qty,
            /** 주문가격 / 길이 15.3 */
            BigDecimal orr_pr,
            /** 총체결수량 / 길이 23 */
            BigDecimal tot_cns_qty,
            /** 체결평균단가 / 길이 15.3 */
            BigDecimal cns_avg_uit_pr,
            /** 체결금액 / 길이 16 */
            BigDecimal cns_amt,
            /** 체결건수 / 길이 19 */
            BigDecimal cns_cnt,
            /** 미체결수량 / 길이 23 */
            BigDecimal ny_cns_qty,
            /** 취소수량 / 길이 19 */
            BigDecimal can_qty,
            /** 주문매체 / 길이 20 */
            String orr_mdi,
            /** 주문거부사유코드명 / 길이 4 */
            String orr_rjt_rsn_cd_nm,
            /** 요청시장코드 / 길이 3 / SOR/KRX/NXT */
            String rmt_mkt_cd,
            /** SOR시장분할여부 / 길이 1 / Y.분할 N.미분할 */
            String sor_mkt_sli_yn
    ) {
    }

    /**
     * {@code /krgold/inquiry/v1/goldDepositAndBalance} 요청 {@code Input_0} — 금현물 잔고조회.
     *
     * <p>필수: {@code act_no}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoldDepositAndBalanceRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no
    ) {
    }

    /**
     * {@code /krgold/inquiry/v1/goldDepositAndBalance} 응답 봉투 — 금현물 잔고조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record GoldDepositAndBalanceResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") GoldDepositAndBalanceOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<GoldDepositAndBalanceOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krgold/inquiry/v1/goldDepositAndBalance} 응답 {@code Output_0} (객체). */
    public record GoldDepositAndBalanceOutput0(
            /** 예수금 / 길이 18 */
            BigDecimal dca,
            /** 익일예수금 / 길이 15 / D+1 예수금 */
            BigDecimal nxt_dd_dca,
            /** 익익일예수금 / 길이 18 / D+2 예수금 */
            BigDecimal nxt2_dd_dca,
            /** 순자산금액 / 길이 18 */
            BigDecimal nas_amt,
            /** 총자산금액 / 길이 18 */
            BigDecimal tot_aet_amt,
            /** 총매수금액 / 길이 18 */
            BigDecimal tot_byn_amt,
            /** 총평가금액 / 길이 18 */
            BigDecimal tot_eal_amt,
            /** 주문가능금액4 / 길이 18 / 100%주문가능금액 */
            BigDecimal orr_pbl_amt4
    ) {
    }

    /** {@code /krgold/inquiry/v1/goldDepositAndBalance} 응답 {@code Output_1} (배열 한 줄). */
    public record GoldDepositAndBalanceOutput1(
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 유형코드명 / 길이 30 */
            String tp_cd_nm,
            /** 통합잔고수량 / 길이 21.6 */
            BigDecimal itg_bnc_qty,
            /** 미결제수량 / 길이 21.6 */
            BigDecimal ny_stl_qty,
            /** 잔량수량 / 길이 21.6 */
            BigDecimal rsdl_qty,
            /** 매입가격 / 길이 18 */
            BigDecimal phs_pr,
            /** 현재가격 / 길이 18 */
            BigDecimal now_pr,
            /** 평가금액 / 길이 18 */
            BigDecimal eal_amt,
            /** 평가손익금액 / 길이 18 */
            BigDecimal eal_pls_amt,
            /** 매도금액 / 길이 18 */
            BigDecimal sll_amt,
            /** 매도손익금액 / 길이 18 */
            BigDecimal sll_pls_amt,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldCurrent} 요청 {@code Input_0} — 금현물 현재가.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoldCurrentRequest(
            /** 필수 — 종목코드 / 길이 9 / 예시&gt; 금 1kg인 경우, M04020000 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldCurrent} 응답 봉투 — 금현물 현재가. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record GoldCurrentResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") GoldCurrentOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<GoldCurrentOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krgold/quote/v1/goldCurrent} 응답 {@code Output_0} (객체). */
    public record GoldCurrentOutput0(
            /** 종목코드 / 길이 9 */
            String iem_cd,
            /** 종목명 / 길이 40 */
            String iem_nm,
            /** 거래구분 / 길이 1 / 0.정상 이외 정지 */
            String stop,
            /** 기준가 / 길이 9 */
            BigDecimal stck_sdpr,
            /** 대용가 / 길이 9 */
            BigDecimal stck_sspr,
            /** 전일종가 / 길이 9 */
            BigDecimal stck_prdy_clpr,
            /** 상한가 / 길이 9 */
            BigDecimal stck_mxpr,
            /** 하한가 / 길이 9 */
            BigDecimal stck_llam,
            /** 5일고가 / 길이 9 */
            BigDecimal d5_hgpr,
            /** 5일고가일 / 길이 8 */
            String d5_hgpr_date,
            /** 5일저가 / 길이 9 */
            BigDecimal d5_lwpr,
            /** 5일저가일 / 길이 8 */
            String d5_lwpr_date,
            /** 20일고가 / 길이 9 */
            BigDecimal d20_hgpr,
            /** 20일고가일 / 길이 8 */
            String d20_hgpr_date,
            /** 20일저가 / 길이 9 */
            BigDecimal d20_lwpr,
            /** 20일저가일 / 길이 8 */
            String d20_lwpr_date,
            /** 52주최고가 / 길이 9 */
            BigDecimal w52_hgpr,
            /** 52주최고가일 / 길이 8 */
            String w52_hgpr_date,
            /** 52주최저가 / 길이 9 */
            BigDecimal w52_lwpr,
            /** 52주최저가일 / 길이 8 */
            String w52_lwpr_date,
            /** 체결시간 / 길이 8 */
            String bsop_hour,
            /** 현재가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 시가 / 길이 9 */
            BigDecimal stck_oprc,
            /** 고가 / 길이 9 */
            BigDecimal stck_hgpr,
            /** 저가 / 길이 9 */
            BigDecimal stck_lwpr,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 거래대금 / 길이 10 */
            BigDecimal acml_tr_pbmn,
            /** 매도호가 / 길이 9 */
            BigDecimal min_askp1,
            /** 매수호가 / 길이 9 */
            BigDecimal min_bidp1,
            /** 호가시간 / 길이 8 */
            String h_bsop_hour,
            /** 매도1차선호가 / 길이 9 */
            BigDecimal askp1,
            /** 매도2차선호가 / 길이 9 */
            BigDecimal askp2,
            /** 매도3차선호가 / 길이 9 */
            BigDecimal askp3,
            /** 매도4차선호가 / 길이 9 */
            BigDecimal askp4,
            /** 매도5차선호가 / 길이 9 */
            BigDecimal askp5,
            /** 매도6차선호가 / 길이 9 */
            BigDecimal askp6,
            /** 매도7차선호가 / 길이 9 */
            BigDecimal askp7,
            /** 매도8차선호가 / 길이 9 */
            BigDecimal askp8,
            /** 매도9차선호가 / 길이 9 */
            BigDecimal askp9,
            /** 매도10차선호가 / 길이 9 */
            BigDecimal askp10,
            /** 매수1차선호가 / 길이 9 */
            BigDecimal bidp1,
            /** 매수2차선호가 / 길이 9 */
            BigDecimal bidp2,
            /** 매수3차선호가 / 길이 9 */
            BigDecimal bidp3,
            /** 매수4차선호가 / 길이 9 */
            BigDecimal bidp4,
            /** 매수5차선호가 / 길이 9 */
            BigDecimal bidp5,
            /** 매수6차선호가 / 길이 9 */
            BigDecimal bidp6,
            /** 매수7차선호가 / 길이 9 */
            BigDecimal bidp7,
            /** 매수8차선호가 / 길이 9 */
            BigDecimal bidp8,
            /** 매수9차선호가 / 길이 9 */
            BigDecimal bidp9,
            /** 매수10차선호가 / 길이 9 */
            BigDecimal bidp10,
            /** 매도1차선잔량 / 길이 12 */
            BigDecimal askp_rsqn1,
            /** 매도2차선잔량 / 길이 12 */
            BigDecimal askp_rsqn2,
            /** 매도3차선잔량 / 길이 12 */
            BigDecimal askp_rsqn3,
            /** 매도4차선잔량 / 길이 12 */
            BigDecimal askp_rsqn4,
            /** 매도5차선잔량 / 길이 12 */
            BigDecimal askp_rsqn5,
            /** 매도6차선잔량 / 길이 12 */
            BigDecimal askp_rsqn6,
            /** 매도7차선잔량 / 길이 12 */
            BigDecimal askp_rsqn7,
            /** 매도8차선잔량 / 길이 12 */
            BigDecimal askp_rsqn8,
            /** 매도9차선잔량 / 길이 12 */
            BigDecimal askp_rsqn9,
            /** 매도10차선잔량 / 길이 12 */
            BigDecimal askp_rsqn10,
            /** 매수1차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn1,
            /** 매수2차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn2,
            /** 매수3차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn3,
            /** 매수4차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn4,
            /** 매수5차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn5,
            /** 매수6차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn6,
            /** 매수7차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn7,
            /** 매수8차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn8,
            /** 매수9차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn9,
            /** 매수10차선잔량 / 길이 12 */
            BigDecimal bidp_rsqn10,
            /** 매도잔량합 / 길이 12 */
            BigDecimal total_askp_rsqn,
            /** 매수잔량합 / 길이 12 */
            BigDecimal total_bidp_rsqn,
            /** 시장조치1 / 길이 16 */
            String marcket1z16,
            /** 시장조치2 / 길이 16 */
            String marcket2z16,
            /** 시장조치3 / 길이 16 */
            String marcket3z16,
            /** 동시구분 / 길이 1 / 1.동시호가 이외 정규시장 */
            String aspr_cls_code,
            /** 예상체결가 / 길이 9 */
            BigDecimal antc_cnpr,
            /** 예상체결부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String antc_vrss_sign,
            /** 예상체결등락폭 / 길이 9 */
            BigDecimal antc_cntg_vrss,
            /** 예상체결등락률 / 길이 5.2 */
            BigDecimal antc_prdy_ctrt,
            /** 예상체결수량 / 길이 12 */
            BigDecimal antc_vol,
            /** LBMA가격 / 길이 9.3 */
            BigDecimal lbmaprice,
            /** 전일거래량 / 길이 12 */
            BigDecimal prdy_vol,
            /** TENFORE가격 / 길이 9.3 */
            BigDecimal tenforeprice,
            /** 협의거래량 / 길이 12 */
            BigDecimal dscs_bltr_vol,
            /** 협의거래대금 / 길이 10 */
            BigDecimal massvalue,
            /** LP매도1차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn1,
            /** LP매도2차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn2,
            /** LP매도3차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn3,
            /** LP매도4차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn4,
            /** LP매도5차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn5,
            /** LP매도6차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn6,
            /** LP매도7차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn7,
            /** LP매도8차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn8,
            /** LP매도9차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn9,
            /** LP매도10차선잔량 / 길이 12 */
            BigDecimal lp_askp_rsqn10,
            /** LP매수1차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn1,
            /** LP매수2차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn2,
            /** LP매수3차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn3,
            /** LP매수4차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn4,
            /** LP매수5차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn5,
            /** LP매수6차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn6,
            /** LP매수7차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn7,
            /** LP매수8차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn8,
            /** LP매수9차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn9,
            /** LP매수10차선잔량 / 길이 12 */
            BigDecimal lp_bidp_rsqn10
    ) {
    }

    /** {@code /krgold/quote/v1/goldCurrent} 응답 {@code Output_1} (배열 한 줄). */
    public record GoldCurrentOutput1(
            /** 체결시간 / 길이 8 */
            String bsop_hour,
            /** 현재가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 매도1차선호가 / 길이 9 */
            BigDecimal askp1,
            /** 매수1차선호가 / 길이 9 */
            BigDecimal bidp1,
            /** 변동거래량 / 길이 10 */
            BigDecimal cntg_vol,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldDailyInvestorTrade} 요청 {@code Input_0} — 금현물 일별투자매매현황.
     *
     * <p>필수: {@code iem_cd} · {@code cnt}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoldDailyInvestorTradeRequest(
            /** 필수 — 종목코드 / 길이 9 / 예시&gt; 금 1kg인 경우, M04020000 */
            String iem_cd,
            /** 필수 — 읽을갯수 / 길이 3 / 030 */
            String cnt
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldDailyInvestorTrade} 응답 봉투 — 금현물 일별투자매매현황. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record GoldDailyInvestorTradeResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<GoldDailyInvestorTradeOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krgold/quote/v1/goldDailyInvestorTrade} 응답 {@code Output_0} (배열 한 줄). */
    public record GoldDailyInvestorTradeOutput0(
            /** 일자 / 길이 8 */
            String bsop_date,
            /** 종가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 금융투자 / 길이 9 */
            BigDecimal t0001z9,
            /** 보험 / 길이 9 */
            BigDecimal t0002z9,
            /** 투신 / 길이 9 */
            BigDecimal t0003z9,
            /** 은행 / 길이 9 */
            BigDecimal t0004z9,
            /** 기타금융 / 길이 9 */
            BigDecimal t0005z9,
            /** 연기금 / 길이 9 */
            BigDecimal t0006z9,
            /** 국가지자체 / 길이 9 */
            BigDecimal t0007z9,
            /** 개인 / 길이 9 */
            BigDecimal t0008z9,
            /** 외국인 / 길이 9 */
            BigDecimal t0009z9,
            /** 기타법인2 / 길이 9 */
            BigDecimal t0015z9,
            /** 기관계 / 길이 9 */
            BigDecimal t0010z9,
            /** 합계 / 길이 9 */
            BigDecimal t0011z9,
            /** 사모 / 길이 9 */
            BigDecimal t0013z9
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldDailyTrend} 요청 {@code Input_0} — 금현물 일별추이.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoldDailyTrendRequest(
            /** 필수 — 종목코드 / 길이 9 / 예시&gt; 금 1kg인 경우, M04020000 */
            String iem_cd,
            /** 선택 — 시작일자 / 길이 8 / YYYYMMDD */
            String sdate,
            /** 선택 — 종료일자 / 길이 8 / YYYYMMDD */
            String edate,
            /** 선택 — 금액구분 / 길이 1 / 0.백만원 1.원 */
            String gubun
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldDailyTrend} 응답 봉투 — 금현물 일별추이. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record GoldDailyTrendResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<GoldDailyTrendOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krgold/quote/v1/goldDailyTrend} 응답 {@code Output_0} (배열 한 줄). */
    public record GoldDailyTrendOutput0(
            /** 일자 / 길이 8 */
            String bsop_date,
            /** 시가 / 길이 9 */
            BigDecimal stck_oprc,
            /** 고가 / 길이 9 */
            BigDecimal stck_hgpr,
            /** 저가 / 길이 9 */
            BigDecimal stck_lwpr,
            /** 종가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 거래대금 / 길이 18 */
            BigDecimal acml_tr_pbmn
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldVolatilityTrade} 요청 {@code Input_0} — 금현물 변동거래.
     *
     * <p>필수: {@code iem_cd} · {@code array_cnt}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoldVolatilityTradeRequest(
            /** 필수 — 종목코드 / 길이 9 */
            String iem_cd,
            /** 필수 — 조회개수 / 길이 3 */
            String array_cnt
    ) {
    }

    /**
     * {@code /krgold/quote/v1/goldVolatilityTrade} 응답 봉투 — 금현물 변동거래. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record GoldVolatilityTradeResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<GoldVolatilityTradeOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krgold/quote/v1/goldVolatilityTrade} 응답 {@code Output_0} (배열 한 줄). */
    public record GoldVolatilityTradeOutput0(
            /** 시간 / 길이 6 */
            String bsop_hour,
            /** 현재가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 매도호가 / 길이 9 */
            BigDecimal askp1,
            /** 매수호가 / 길이 9 */
            BigDecimal bidp1,
            /** 변동거래량 / 길이 10 */
            BigDecimal cntg_vol,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol
    ) {
    }
}
