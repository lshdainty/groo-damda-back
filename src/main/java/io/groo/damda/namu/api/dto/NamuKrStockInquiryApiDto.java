package io.groo.damda.namu.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.groo.damda.namu.client.dto.NamuMessage;
import io.groo.damda.namu.client.dto.NamuResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * 나무증권(NH PLUG) 원본 요청 · 응답 — 국내주식 조회 — 주문체결 · 잔고 · 가능수량 · 예약주문 · 손익 · 자산 · 증거금 · 권리.
 *
 * <p><b>문서({@code llms-full.txt} 2026-12-03 · API명세서 261015)를 이름 · 블록 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다.
 * <ul>
 *   <li>필드 이름은 문서의 영문 코드 그대로다(snake_case). 자바 관례보다 문서와 1:1 이 먼저다 — 이름을 바꾸면 문서와 대조할 수 없다.</li>
 *   <li>블록({@code Output_0} · {@code Output_1} …)도 문서의 순서 · 객체/배열 구분 그대로다. 블록은 데이터가 있을 때만 온다(없으면 null).</li>
 *   <li>문서가 숫자로 적은 칸((정수) · (실수))은 {@link BigDecimal}, 표기 없는 칸은 문자열이다. 정수도 BigDecimal 인 이유 —
 *       금액 · 수량이 대부분이고, 길이 18 자리 정수는 long 을 넘볼 수 있으며, 나무가 숫자를 문자열로 보내도 그대로 읽힌다.
 *       <b>예외</b>: {@code tradingPnl} 응답 두 블록은 숫자 칸도 문자열이다 — 실현손익 화면이 상류 문자열을 그대로 내보낸다(그 레코드 주석).</li>
 *   <li>요청 레코드의 각 칸에 필수 · 선택을 적었다. null 칸은 보내지 않는다.</li>
 * </ul>
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class NamuKrStockInquiryApiDto {

    private NamuKrStockInquiryApiDto() {
    }

    /**
     * {@code /krstock/inquiry/v1/dailyOrderExecution} 요청 {@code Input_0} — 주식일별주문체결조회.
     *
     * <p>필수: {@code orr_dt} · {@code act_no} · {@code orr_mkt_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DailyOrderExecutionRequest(
            /** 필수 — 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 통합주문번호 / 길이 10 */
            BigDecimal itg_orr_no,
            /** 필수 — 주문시장코드 / 길이 2 / 00.전체 01.거래소주식 02.코스닥 03.K-OTC 06.코넥스 */
            String orr_mkt_cd,
            /** 선택 — 체결구분 / 길이 1 / 0.전체 1.체결 2.미체결 * 미 입력 시 전체조회 */
            String ost_cns_dit
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/dailyOrderExecution} 응답 봉투 — 주식일별주문체결조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record DailyOrderExecutionResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<DailyOrderExecutionOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/inquiry/v1/dailyOrderExecution} 응답 {@code Output_0} (배열 한 줄). */
    public record DailyOrderExecutionOutput0(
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
            /** 대출일자 / 길이 8 / YYYYMMDD */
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
     * {@code /krstock/inquiry/v1/balance} 요청 {@code Input_0} — 주식잔고조회.
     *
     * <p>필수: {@code act_no} · {@code bnc_bse_cd} · {@code ltg_aot_dit_cd} · {@code aet_bse} · {@code qut_dit_cd} · {@code aly_qut_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BalanceRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 잔고기준코드 / 길이 1 / 1.주식관련 총 평가(체결기준) 5.주식잔고평가(현재가기준) */
            String bnc_bse_cd,
            /** 필수 — 상장폐지구분코드 / 길이 1 / 1.상장종목 9.전체 */
            String ltg_aot_dit_cd,
            /** 필수 — 자산기준 / 길이 1 / 1.순자산 2.총자산 */
            String aet_bse,
            /** 필수 — 시세구분코드 / 길이 3 / UNT/KRX/NXT 중 하나를 반드시 입력 (UNT=통합시세, KRX=KRX시세, NXT=NXT시세) */
            String qut_dit_cd,
            /** 필수 — 적용시세코드 / 길이 1 / 1.정규장 2.전체장(정규장,정규장외) */
            String aly_qut_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/balance} 응답 봉투 — 주식잔고조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record BalanceResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") BalanceOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<BalanceOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/inquiry/v1/balance} 응답 {@code Output_0} (객체). */
    public record BalanceOutput0(
            /** 예수금 / 길이 18 */
            BigDecimal dca,
            /** 익일예수금 / 길이 15 / D+1 예수금 */
            BigDecimal nxt_dd_dca,
            /** 익익일예수금 / 길이 18 / D+2 예수금 */
            BigDecimal nxt2_dd_dca,
            /** 출금가능금액 / 길이 18 */
            BigDecimal drn_pbl_amt,
            /** 담보비율 / 길이 11.8 */
            BigDecimal mgg_rt,
            /** 순자산금액 / 길이 18 */
            BigDecimal nas_amt,
            /** 총자산금액 / 길이 18 */
            BigDecimal tot_aet_amt,
            /** 총매수금액 / 길이 18 */
            BigDecimal tot_byn_amt,
            /** 총평가금액 / 길이 18 */
            BigDecimal tot_eal_amt,
            /** 총평가손익 / 길이 18 */
            BigDecimal tot_eal_pls,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt,
            /** 미수금 / 길이 18 */
            BigDecimal rba,
            /** 이자미납부금액 / 길이 18 */
            BigDecimal int_ny_pmt_amt,
            /** 미상환금액 / 길이 18 */
            BigDecimal ny_rdp_amt,
            /** 기타대여금 / 길이 18 */
            BigDecimal ect_lga,
            /** 대출금액 / 길이 18 */
            BigDecimal lon_amt,
            /** 대용금액 / 길이 18 */
            BigDecimal sba_amt,
            /** 주문가능금액2 / 길이 18 / 30%주문가능금액 */
            BigDecimal orr_pbl_amt2,
            /** 주문가능금액3 / 길이 18 / 40%주문가능금액 */
            BigDecimal orr_pbl_amt3,
            /** 주문가능금액4 / 길이 18 / 100%주문가능금액 */
            BigDecimal orr_pbl_amt4,
            /** 대주담보금액 / 길이 18 */
            BigDecimal slo_mgg_amt,
            /** 현금증거금 / 길이 18 */
            BigDecimal csh_wtm,
            /** 대용증거금 / 길이 18 */
            BigDecimal sba_wtm,
            /** 매도증거금액 / 길이 18 */
            BigDecimal sll_edn_amt,
            /** 신용상품유형명 / 길이 20 */
            String cfd_pdt_tp_nm,
            /** 계좌활동유형세부코드 / 길이 3 / 101: 활동 102: 휴면 401: 고객요청폐쇄 */
            String act_atv_tp_dtl_cd
    ) {
    }

    /** {@code /krstock/inquiry/v1/balance} 응답 {@code Output_1} (배열 한 줄). */
    public record BalanceOutput1(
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
            BigDecimal pft_rt,
            /** 대출매수일자 / 길이 8 */
            String lon_byn_dt,
            /** 만기일자 / 길이 8 */
            String xrn_dt,
            /** 증거금율 / 길이 10 */
            String wtm_rt,
            /** 대출잔고금액 / 길이 18 */
            BigDecimal lon_bnc_amt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/buyableQuantity} 요청 {@code Input_0} — 매수가능수량조회.
     *
     * <p>필수: {@code ost_dit_cd} · {@code act_no} · {@code iem_cd} · {@code nmn_pr_tp_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BuyableQuantityRequest(
            /** 필수 — 구분코드 / 길이 1 / 1.현금 2.신용(융자대주) 3.매입자금대출 */
            String ost_dit_cd,
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd,
            /** 필수 — 호가유형코드 / 길이 2 / 01.보통가 05.시장가 06.조건부지정가 09.자기주식 10.S-OPTION자기주식 11.금전신탁자기주식 12.최유리지정가 13.최우선지정가 16.스톱지정가 17.중간가 61.장전시간외 71.장후시간외 81.시간외단일가 91.장전시간외경쟁대량 92.장중경쟁대량 */
            String nmn_pr_tp_cd,
            /** 선택 — 주문가격 / 길이 18 / 예시&gt; 12,345원인 경우, 12345 */
            BigDecimal orr_pr,
            /** 선택 — 신용대출코드 / 길이 2 / 구분코드가 "2"인 경우 01.유통융자 02.자기융자 03.유통대주 04.자기대주 */
            String cfd_lon_cd,
            /** 선택 — 대출일자 / 길이 8 / 구분코드가 "2", "3"인 경우 */
            String lon_dt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/buyableQuantity} 응답 봉투 — 매수가능수량조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record BuyableQuantityResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") BuyableQuantityOutput0 output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null;
        }
    }

    /** {@code /krstock/inquiry/v1/buyableQuantity} 응답 {@code Output_0} (객체). */
    public record BuyableQuantityOutput0(
            /** 예수금 / 길이 18 / 당일 예수금 */
            BigDecimal dca,
            /** 익일예수금 / 길이 18 / D+1 예수금 */
            BigDecimal nxt_dd_dca,
            /** 익익일예수금 / 길이 18 / D+2 예수금 */
            BigDecimal nxt2_dd_dca,
            /** 수수료 / 길이 18 / D+2 수수료 */
            BigDecimal ost_fee,
            /** 최대가능금액 / 길이 18 / 조회구분 1. 현금 선택시 출력 최대(미수) 가능금액 */
            BigDecimal max_pbl_amt,
            /** 최대가능수량 / 길이 18 / 최대(미수) 가능수량 */
            BigDecimal max_pbl_qty,
            /** 미수발생최대가능수수료 / 길이 18 / 최대(미수) 수수료 */
            BigDecimal rvb_orn_max_pbl_fee,
            /** 현금주문가능금액 / 길이 18 / 미수 미발생 현금 가능금액 */
            BigDecimal csh_orr_pbl_amt,
            /** 현금주문가능수량 / 길이 18 / 미수 미발생 현금 가능수량 */
            BigDecimal csh_orr_pbl_qty,
            /** 수수료1 / 길이 18 / 미수 미발생 현금 수수료 */
            BigDecimal ost_fee1,
            /** 신용미수주문가능금액 / 길이 18 / 조회구분 2. 신용(융자대주) 선택시 출력 최대주문가능 매수주문 주문가능금액 */
            BigDecimal cfd_rvb_orr_pbl_amt,
            /** 신용미수주문가능수량 / 길이 18 / 최대주문가능 매수주문 주문가능수량 */
            BigDecimal cfd_rvb_orr_pbl_qty,
            /** 신용최대가능수수료 / 길이 18 / 최대주문가능 매수주문 수수료 */
            BigDecimal cfd_max_pbl_fee,
            /** 신용주문가능금액 / 길이 18 / 미수미발생 매수주문 주문가능금액 */
            BigDecimal cfd_orr_pbl_amt,
            /** 신용주문가능수량 / 길이 18 / 미수미발생 매수주문 주문가능수량 */
            BigDecimal cfd_orr_pbl_qty,
            /** 수수료2 / 길이 18 / 미수미발생 매수주문 수수료 */
            BigDecimal ost_fee2,
            /** 한도금액 / 길이 18 / 미수 미발생 현금 개인한도금액 */
            BigDecimal lmt_amt,
            /** 사용한도금액 / 길이 18 / 미수 미발생 현금 시용한도 */
            BigDecimal use_lmt_amt,
            /** 잔여한도 / 길이 18 / 미수 미발생 현금 잔여한도 */
            BigDecimal rmn_lmt,
            /** 사용가능대용금액 / 길이 18 / 미수 미발생 현금 사용가능대용(종가) */
            BigDecimal use_pbl_sba_amt,
            /** 사용가능현금 / 길이 18 / 미수 미발생 현금 사용가능현금 */
            BigDecimal use_pbl_csh,
            /** 주문가능금액1 / 길이 18 / 미수 미발생 현금 주문가능(한도적용전) */
            BigDecimal orr_pbl_amt1,
            /** 대출한도금액 / 길이 18 / 조회구분 3.매입자금대출 선택시 출력 대출한도 */
            BigDecimal lon_lmt_amt,
            /** 한도사용금액 / 길이 18 / 한도사용금액 */
            BigDecimal lmt_use_amt,
            /** 잔여한도1 / 길이 18 / 잔여한도 */
            BigDecimal rmn_lmt1,
            /** 주문가능대용금액 / 길이 18 / 주문가능대용 */
            BigDecimal orr_pbl_sba_amt,
            /** 주문가능금액2 / 길이 18 / 주문가능금액(한도적용전) */
            BigDecimal orr_pbl_amt2,
            /** 주문가능금액3 / 길이 18 / 주문가능금액(한도적용) */
            BigDecimal orr_pbl_amt3,
            /** 주문가능수량 / 길이 18 / 주문가능수량 */
            BigDecimal orr_pbl_qty,
            /** 수수료3 / 길이 18 / 수수료 */
            BigDecimal ost_fee3,
            /** 이자율 / 길이 11.8 / 이자율 */
            BigDecimal int_rt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/sellableQuantity} 요청 {@code Input_0} — 매도가능수량조회.
     *
     * <p>필수: {@code act_no} · {@code iem_cd} · {@code cfd_lon_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SellableQuantityRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd,
            /** 선택 — 대출일자 / 길이 8 / 신용대출코드가 '01.유통융자'일때 YYYYMMDD */
            String lon_dt,
            /** 필수 — 신용대출코드 / 길이 2 / 00.일반거래 01.유통융자 02.자기융자 03.유통대주 04.자기대주 */
            String cfd_lon_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/sellableQuantity} 응답 봉투 — 매도가능수량조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record SellableQuantityResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") SellableQuantityOutput0 output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null;
        }
    }

    /** {@code /krstock/inquiry/v1/sellableQuantity} 응답 {@code Output_0} (객체). */
    public record SellableQuantityOutput0(
            /** 구분명 / 길이 20 */
            String dit_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 대출일자 / 길이 8 */
            String lon_dt,
            /** 잔고수량 / 길이 18 */
            BigDecimal bnc_qty,
            /** 당일매도미체결수량 / 길이 18.0 */
            BigDecimal tdt_sll_ny_cns_qty,
            /** 매도가능수량 / 길이 18.0 / 장중(08:00-15:00)까지는 수량단위미만 절사 */
            BigDecimal sll_pbl_qty
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/shortSellableQuantity} 요청 {@code Input_0} — 대주가능종목수량조회.
     *
     * <p>필수: 없음. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShortSellableQuantityRequest(
            /** 선택 — 종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/shortSellableQuantity} 응답 봉투 — 대주가능종목수량조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record ShortSellableQuantityResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<ShortSellableQuantityOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/inquiry/v1/shortSellableQuantity} 응답 {@code Output_0} (배열 한 줄). */
    public record ShortSellableQuantityOutput0(
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 유통대주사용가능수량 / 길이 10 */
            BigDecimal cln_slo_use_pbl_qty
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/reservedInquiry} 요청 {@code Input_0} — 주식예약주문조회.
     *
     * <p>필수: {@code act_no} · {@code sby_dit_cd} · {@code bkg_orr_tp_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReservedInquiryRequest(
            /** 선택 — 예약주문접수일자 / 길이 8 / YYYYMMDD */
            String bkg_orr_rtn_dt,
            /** 필수 — 계좌번호 / 길이 11 / 조회구분 "2"일 때 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd,
            /** 필수 — 매매구분코드 / 길이 1 / 0.전체 1.매도 2.매수 */
            String sby_dit_cd,
            /** 선택 — 신용대출코드 / 길이 2 / 00.일반거래 01.유통융자 02.자기융자 03.유통대주 04.자기대주 10.매입자금대출 11.매도담보대출 12.주식담보대출 */
            String cfd_lon_cd,
            /** 필수 — 예약주문유형코드 / 길이 1 / 0.전체 1.일반예약(현금/대출예약) 2.기간예약(잔량예약) 3.기간예약(수량예약) */
            String bkg_orr_tp_cd,
            /** 선택 — 예약주문취소구분코드 / 길이 1 / .전체 0.잔존주문 1.본인취소 2.직원취소 */
            String bkg_orr_can_dit_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/reservedInquiry} 응답 봉투 — 주식예약주문조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record ReservedInquiryResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") ReservedInquiryOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<ReservedInquiryOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/inquiry/v1/reservedInquiry} 응답 {@code Output_0} (객체). */
    public record ReservedInquiryOutput0(
            /** 예약주문접수일자 / 길이 8 */
            String bkg_orr_rtn_dt
    ) {
    }

    /** {@code /krstock/inquiry/v1/reservedInquiry} 응답 {@code Output_1} (배열 한 줄). */
    public record ReservedInquiryOutput1(
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 매매구분코드명 / 길이 50 */
            String sby_dit_cd_nm,
            /** 호가유형코드명 / 길이 30 */
            String nmn_pr_tp_cd_nm,
            /** 신용대출코드명 / 길이 40 */
            String cfd_lon_cd_nm,
            /** 대출일자 / 길이 8 */
            String lon_dt,
            /** 주문수량 / 길이 18 */
            BigDecimal orr_qty,
            /** 주문가격 / 길이 18 */
            BigDecimal orr_pr,
            /** 누적체결수량 / 길이 18 */
            BigDecimal acl_cns_qty,
            /** 주문집행시작일자 / 길이 8 */
            String orr_enf_sta_dt,
            /** 주문집행종료일자 / 길이 8 */
            String orr_enf_end_dt,
            /** 최종주문집행일자 / 길이 8 */
            String lst_orr_enf_dt,
            /** 예약주문유형코드명 / 길이 50 */
            String bkg_orr_tp_cd_nm,
            /** 예약주문집행유형코드명 / 길이 60 */
            String bkg_orr_enf_tp_cd_nm,
            /** 종가대비등락폭금액 / 길이 18 */
            BigDecimal end_pr_cmp_ftw_amt,
            /** 주문가격범위상한가 / 길이 18 */
            BigDecimal orr_pr_rge_hlm_pr,
            /** 주문가격범위하한가 / 길이 18 */
            BigDecimal orr_pr_rge_llm_pr,
            /** 예약주문취소구분코드명 / 길이 50 */
            String bkg_orr_can_dit_cd_nm,
            /** 등록일자 / 길이 8 */
            String rgs_dt,
            /** 등록시각 / 길이 8 */
            String rgs_tm,
            /** 취소일자 / 길이 8 */
            String can_dt,
            /** 취소시각 / 길이 8 */
            String can_tm,
            /** 예약주문접수일자 / 길이 8 */
            String bkg_orr_rtn_dt,
            /** 예약접수주문번호 / 길이 10 */
            BigDecimal bkg_rtn_orr_no,
            /** 매매구분코드 / 길이 1 / 1.현금매도 2.현금매수 3.대용매도 4.신용매도 5.신용매수 6.대출매도 7.대출매수 */
            String sby_dit_cd,
            /** 주식현재가격 / 길이 18 */
            BigDecimal stk_now_pr,
            /** 기간예약주문중단여부 / 길이 1 */
            String te_bkg_orr_ssp_yn,
            /** 요청시장코드 / 길이 3 */
            String rmt_mkt_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/realizedPnl} 요청 {@code Input_0} — 주식잔고조회_실현손익.
     *
     * <p>필수: {@code act_no} · {@code iqr_dit_cd1} · {@code fee_dit_cd} · {@code qut_dit_cd} · {@code aly_qut_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RealizedPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 조회구분코드1 / 길이 1 / 0.전체 1.잔고종목 2.당일매매 */
            String iqr_dit_cd1,
            /** 필수 — 수수료구분코드 / 길이 1 / 1.온라인 2.영업점 */
            String fee_dit_cd,
            /** 필수 — 시세구분코드 / 길이 3 / UNT/KRX/NXT 중 하나를 반드시 입력 (UNT=통합시세, KRX=KRX시세, NXT=NXT시세) */
            String qut_dit_cd,
            /** 필수 — 적용시세코드 / 길이 1 / 1.정규장 2.전체장(정규장,정규장외) */
            String aly_qut_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/realizedPnl} 응답 봉투 — 주식잔고조회_실현손익. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record RealizedPnlResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") RealizedPnlOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<RealizedPnlOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/inquiry/v1/realizedPnl} 응답 {@code Output_0} (객체). */
    public record RealizedPnlOutput0(
            /** 금일예수금 / 길이 18 / 예수금 */
            BigDecimal tdy_dca,
            /** 익일예수금 / 길이 18 / D+1 예수금 */
            BigDecimal nxt_dd_dca,
            /** 익익일예수금 / 길이 18 / D+2 예수금 */
            BigDecimal nxt2_dd_dca,
            /** 주문가능금액1 / 길이 18 / 100% 주문가능금액 */
            BigDecimal orr_pbl_amt1,
            /** 주문가능금액2 / 길이 18 / 20% 주문가능금액 */
            BigDecimal orr_pbl_amt2,
            /** 주문가능금액3 / 길이 18 / 30% 주문가능금액 */
            BigDecimal orr_pbl_amt3,
            /** 주문가능금액4 / 길이 18 / 40% 주문가능금액 */
            BigDecimal orr_pbl_amt4,
            /** 현금증거금 / 길이 18 */
            BigDecimal csh_wtm,
            /** 대용증거금 / 길이 18 */
            BigDecimal sba_wtm,
            /** 당일매수금액 / 길이 18 */
            BigDecimal tdt_byn_amt,
            /** 당일매도금액 / 길이 18 */
            BigDecimal tdt_sll_amt,
            /** 제비용 / 길이 18 / 당일매매제비용 */
            BigDecimal sdr_xps,
            /** 매매손익금액 / 길이 18 / 당일매매손익 */
            BigDecimal sby_pls_amt,
            /** 평가금액합계 / 길이 18 */
            BigDecimal eal_amt_sum,
            /** 평가손익금액 / 길이 18 */
            BigDecimal eal_pls_amt,
            /** 매도증거금액 / 길이 18 / (-)대용 */
            BigDecimal sll_edn_amt,
            /** 자산금액 / 길이 18 / D+2 자산금액 */
            BigDecimal aet_amt,
            /** 자산감소금액 / 길이 18 / 전체매도후자산 */
            BigDecimal aet_drs_amt,
            /** 수익율1 / 길이 15.9 / 총수익률 */
            BigDecimal pft_rt1,
            /** 수익율2 / 길이 15.9 / 당일실현수익률 */
            BigDecimal pft_rt2,
            /** 전일평가금액2 / 길이 18 / 전일잔고평가금액 */
            BigDecimal bf_dd_eal_amt2,
            /** 평가손익2 / 길이 18 / 전일대비손익 */
            BigDecimal eal_pls2,
            /** 수익율3 / 길이 15.9 / 전일대비수익률 */
            BigDecimal pft_rt3,
            /** 원금합계금액 / 길이 18 / 당일매도매입총원금 */
            BigDecimal pna_sum_amt,
            /** 매입총액 / 길이 18 / 잔고매입총액 */
            BigDecimal phs_tal,
            /** 자산액면총액 / 길이 18 / 실자산금액 */
            BigDecimal aet_par_tal,
            /** 제비용2 / 길이 18 / 매도제비용합 */
            BigDecimal sdr_xps2,
            /** 매매증거금적용코드명 / 길이 50 / 계좌증거금율 */
            String sby_wtm_aly_cd_nm,
            /** 수익율10 / 길이 15.9 / 잔고평가수익률 */
            BigDecimal pft_rt10
    ) {
    }

    /** {@code /krstock/inquiry/v1/realizedPnl} 응답 {@code Output_1} (배열 한 줄). */
    public record RealizedPnlOutput1(
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 통합잔고수량 / 길이 18.3 */
            BigDecimal itg_bnc_qty,
            /** 주문가능수량 / 길이 18 */
            BigDecimal orr_pbl_qty,
            /** 전일매수수량 / 길이 18 */
            BigDecimal bf_dd_byn_qty,
            /** 전일매도수량 / 길이 18 */
            BigDecimal bf_dd_sll_qty,
            /** 당일매수수량 / 길이 18 */
            BigDecimal tdt_byn_qty,
            /** 당일매도수량 / 길이 18 */
            BigDecimal tdt_sll_qty,
            /** 평균매입단가 / 길이 18 */
            BigDecimal avg_phs_uit_pr,
            /** 매도단가 / 길이 18 */
            BigDecimal sll_uit_pr,
            /** 매입금액 / 길이 18 */
            BigDecimal phs_amt,
            /** 실현손익금액 / 길이 18 */
            BigDecimal rzt_pls_amt,
            /** 제비용 / 길이 18 / 당일매매제비용 */
            BigDecimal sdr_xps,
            /** 실현수익매매손익금액 / 길이 18 */
            BigDecimal rzt_pft_sby_pls_amt,
            /** 매입금액원금 / 길이 18 */
            BigDecimal ost_phs_amt_pna,
            /** 평가손익 / 길이 18 */
            BigDecimal eal_pls,
            /** 현재가격 / 길이 15 */
            BigDecimal now_pr,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt,
            /** 제비용1 / 길이 15 / 매도제비용 */
            BigDecimal sdr_xps1,
            /** 수익율7 / 길이 15.9 / 당일실현수익률 */
            BigDecimal pft_rt7,
            /** 수익율6 / 길이 15.9 / 평가수익률 */
            BigDecimal pft_rt6,
            /** 수익율2 / 길이 15.9 / 당일실현수익률 */
            BigDecimal pft_rt2,
            /** 잔고유형구분코드명 / 길이 50 */
            String bnc_tp_dit_cd_nm,
            /** 대출일자 / 길이 8 */
            String lon_dt,
            /** 전일종가 / 길이 18 */
            BigDecimal bf_dd_end_pr,
            /** 전일잔고금액 / 길이 18 */
            BigDecimal bf_dd_bnc_amt,
            /** 전일대비증감금액 / 길이 18 */
            BigDecimal bf_dd_cmp_ind_amt,
            /** 전일대비증감율 / 길이 8.3 */
            BigDecimal bf_dd_cmp_ind_rt,
            /** 결제잔고수량 / 길이 18 */
            BigDecimal stl_bnc_qty,
            /** 평균단가1 / 길이 15 */
            BigDecimal avg_uit_pr1,
            /** 만기일자 / 길이 8 */
            String xrn_dt,
            /** 구분명1 / 길이 10 */
            String dit_nm1,
            /** 전일매도금액 / 길이 18 */
            BigDecimal bf_dd_sll_amt,
            /** 금일매도금액 / 길이 18 */
            BigDecimal tdy_sll_amt,
            /** 전일매수금액 / 길이 18 */
            BigDecimal bf_dd_byn_amt,
            /** 금일매수금액 / 길이 18 */
            BigDecimal tdy_byn_amt,
            /** 매도원금 / 길이 18 */
            BigDecimal sll_pna,
            /** 잔고평가금액 / 길이 18 */
            BigDecimal bnc_eal_amt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/assetStatus} 요청 {@code Input_0} — 투자계좌자산현황조회.
     *
     * <p>필수: {@code act_no} · {@code eal_aly_cd} · {@code aet_bse} · {@code qut_dit_cd} · {@code aly_qut_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AssetStatusRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 평가적용코드 / 길이 1 / 1.장부가평가 2.시가평가 */
            String eal_aly_cd,
            /** 필수 — 자산기준 / 길이 1 / 1.순자산 2.총자산 */
            String aet_bse,
            /** 필수 — 시세구분코드 / 길이 3 / UNT/KRX/NXT 중 하나를 반드시 입력 (UNT=통합시세, KRX=KRX시세, NXT=NXT시세) */
            String qut_dit_cd,
            /** 필수 — 적용시세코드 / 길이 1 / 1.정규장 2.전체장(정규장,정규장외) */
            String aly_qut_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/assetStatus} 응답 봉투 — 투자계좌자산현황조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record AssetStatusResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") AssetStatusOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<AssetStatusOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/inquiry/v1/assetStatus} 응답 {@code Output_0} (객체). */
    public record AssetStatusOutput0(
            /** 예수금 / 길이 18 / 예수금 */
            BigDecimal dca,
            /** 익일예수금 / 길이 15 / D+1 예수금 */
            BigDecimal nxt_dd_dca,
            /** 익익일예수금 / 길이 18 / D+2 예수금 */
            BigDecimal nxt2_dd_dca,
            /** 원화환산외화예수금 / 길이 18 */
            BigDecimal krw_tsl_fc_dca,
            /** 원화환산외화담보금액 / 길이 18 */
            BigDecimal krw_tsl_fc_mgg_amt,
            /** 원화환산외화주문가능금액 / 길이 18 */
            BigDecimal krw_tsl_fc_orr_pbl_amt,
            /** 출금가능금액 / 길이 18 */
            BigDecimal drn_pbl_amt,
            /** 융자금액 / 길이 18 */
            BigDecimal fnn_amt,
            /** 담보비율 / 길이 15.3 */
            BigDecimal mgg_rt,
            /** 주식주문가능금액 / 길이 18 */
            BigDecimal stk_orr_pbl_amt,
            /** 총자산금액 / 길이 18 */
            BigDecimal tot_aet_amt,
            /** 순자산금액 / 길이 18 */
            BigDecimal nas_amt,
            /** 총매수금액 / 길이 18 */
            BigDecimal tot_byn_amt,
            /** 총평가금액 / 길이 18 */
            BigDecimal tot_eal_amt,
            /** 총평가손익금액 / 길이 18 */
            BigDecimal tot_eal_pls_amt,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt,
            /** 미수금 / 길이 18 */
            BigDecimal rba,
            /** 이자미납부금액 / 길이 18 */
            BigDecimal int_ny_pmt_amt,
            /** 기타대여금 / 길이 18 */
            BigDecimal ect_lga,
            /** 대출금액 / 길이 18 */
            BigDecimal lon_amt,
            /** 대용금액 / 길이 18 */
            BigDecimal sba_amt,
            /** 금융상품주문가능금액 / 길이 18 */
            BigDecimal fnc_pdt_orr_pbl_amt,
            /** 미상환금액 / 길이 18 */
            BigDecimal ny_rdp_amt,
            /** 신용상품유형명 / 길이 20 */
            String cfd_pdt_tp_nm,
            /** 계좌활동유형코드명 / 길이 50 */
            String act_atv_tp_cd_nm,
            /** 대주금액 / 길이 18 */
            BigDecimal slo_amt,
            /** 현금증거금 / 길이 18 */
            BigDecimal csh_wtm,
            /** 펀드매도결제예정금액 / 길이 18.3 */
            BigDecimal fnd_sll_stl_xpn_amt,
            /** 청약예수금 / 길이 18 */
            BigDecimal sbi_dca,
            /** IMA증거금 / 길이 18 */
            BigDecimal ima_wtm
    ) {
    }

    /** {@code /krstock/inquiry/v1/assetStatus} 응답 {@code Output_1} (배열 한 줄). */
    public record AssetStatusOutput1(
            /** 종목중분류명 / 길이 50 */
            String iem_mlf_nm,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 잔고유형구분코드명 / 길이 50 */
            String bnc_tp_dit_cd_nm,
            /** 통합잔고수량 / 길이 21.6 */
            BigDecimal itg_bnc_qty,
            /** 매입가격 / 길이 15.2 */
            BigDecimal phs_pr,
            /** 현재가격 / 길이 15.2 */
            BigDecimal now_pr,
            /** 매수금액 / 길이 18 */
            BigDecimal byn_amt,
            /** 평가금액 / 길이 18 */
            BigDecimal eal_amt,
            /** 평가손익금액 / 길이 18 */
            BigDecimal eal_pls_amt,
            /** 매도손익금액 / 길이 15.3 */
            BigDecimal sll_pls_amt,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt,
            /** 이자율 / 길이 11.8 */
            BigDecimal int_rt,
            /** 매수일자 / 길이 8 */
            String byn_dt,
            /** 만기일자 / 길이 8 */
            String xrn_dt,
            /** 대출만기일자 / 길이 8 */
            String lon_xrn_dt,
            /** 매수청구수량 / 길이 18 */
            BigDecimal byn_cim_qty,
            /** 실물수량 / 길이 18 */
            BigDecimal rth_qty,
            /** 약정이자율 / 길이 11.8 */
            BigDecimal ctc_int_rt,
            /** 대출잔고금액 / 길이 18 */
            BigDecimal lon_bnc_amt,
            /** 통화코드 / 길이 3 */
            String cur_cd,
            /** 국가코드명 / 길이 40 */
            String nat_cd_nm,
            /** 티커종목코드 / 길이 12 */
            String tck_iem_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/dailyPnl} 요청 {@code Input_0} — 실현손익일별합산조회.
     *
     * <p>필수: {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DailyPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 종목코드 / 길이 12 */
            String iem_cd,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/dailyPnl} 응답 봉투 — 실현손익일별합산조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record DailyPnlResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") DailyPnlOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<DailyPnlOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/inquiry/v1/dailyPnl} 응답 {@code Output_0} (객체). */
    public record DailyPnlOutput0(
            /** 매수대금합계1 / 길이 18 */
            BigDecimal byn_cst_sum,
            /** 매도대금합계1 / 길이 18 */
            BigDecimal sll_cst_sum,
            /** 손익금액합계 / 길이 15 */
            BigDecimal pls_amt_sum,
            /** 누적제비용 / 길이 18 */
            BigDecimal acl_sdr_xps
    ) {
    }

    /** {@code /krstock/inquiry/v1/dailyPnl} 응답 {@code Output_1} (배열 한 줄). */
    public record DailyPnlOutput1(
            /** 매매일자 / 길이 8 */
            String sby_dt,
            /** 매수수량 / 길이 18.6 */
            BigDecimal byn_qty,
            /** 매수금액 / 길이 18 */
            BigDecimal byn_amt,
            /** 매수수수료 / 길이 18 */
            BigDecimal byn_fee,
            /** 매수금액합계 / 길이 18 */
            BigDecimal byn_amt_sum,
            /** 매도수량 / 길이 18.6 */
            BigDecimal sll_qty,
            /** 매도금액 / 길이 18 */
            BigDecimal sll_amt,
            /** 매도세금합계 / 길이 18 */
            BigDecimal sll_tax_sum,
            /** 매도금액합계 / 길이 18 */
            BigDecimal sll_amt_sum,
            /** 손익금액 / 길이 18 */
            BigDecimal pls_amt,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/tradingPnl} 요청 {@code Input_0} — 종목별실현손익현황조회.
     *
     * <p>필수: {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TradingPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/tradingPnl} 응답 봉투 — 종목별실현손익현황조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record TradingPnlResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") TradingPnlOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<TradingPnlOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /**
     * {@code /krstock/inquiry/v1/tradingPnl} 응답 {@code Output_0} (객체).
     *
     * <p><b>숫자 칸도 문자열이다(예외)</b> — 실현손익({@code /api/v1/namu/account/realized-pnl})이 이 값을 <b>상류 문자열 그대로</b>
     * 내보내기 때문이다(#468 이전 동작). {@link BigDecimal} 로 읽어 다시 글로 쓰면 앞자리 0 · 부호 · 지수 표기가 바뀔 수 있다.
     * 문서를 다시 옮길 때 이 두 블록은 BigDecimal 로 돌리지 않는다.
     */
    public record TradingPnlOutput0(
            /** 매수수량 / 길이 18.6 */
            String byn_qty,
            /** 매수수수료 / 길이 18 */
            String byn_fee,
            /** 매수건수 / 길이 18 */
            String byn_cnt,
            /** 매수금액 / 길이 18 */
            String byn_amt,
            /** 매도수량 / 길이 18.6 */
            String sll_qty,
            /** 매도세금합계 / 길이 18 */
            String sll_tax_sum,
            /** 매도건수 / 길이 18 */
            String sll_cnt,
            /** 매도금액 / 길이 18 */
            String sll_amt,
            /** 매도장부금액 / 길이 18 */
            String sll_abk_amt,
            /** 손익금액 / 길이 18 */
            String pls_amt,
            /** 수익율 / 길이 15.9 */
            String pft_rt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/tradingPnl} 응답 {@code Output_1} (배열 한 줄).
     *
     * <p><b>숫자 칸도 문자열이다(예외)</b> — 실현손익({@code /api/v1/namu/account/realized-pnl})이 이 값을 <b>상류 문자열 그대로</b>
     * 내보내기 때문이다(#468 이전 동작). {@link BigDecimal} 로 읽어 다시 글로 쓰면 앞자리 0 · 부호 · 지수 표기가 바뀔 수 있다.
     * 문서를 다시 옮길 때 이 두 블록은 BigDecimal 로 돌리지 않는다.
     */
    public record TradingPnlOutput1(
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 매수수량 / 길이 18.6 */
            String byn_qty,
            /** 매수단가 / 길이 15.3 */
            String byn_uit_pr,
            /** 매수수수료 / 길이 18 */
            String byn_fee,
            /** 매수건수 / 길이 18 */
            String byn_cnt,
            /** 매수금액 / 길이 18 */
            String byn_amt,
            /** 매도수량 / 길이 18.6 */
            String sll_qty,
            /** 매도단가 / 길이 15.3 */
            String sll_uit_pr,
            /** 매도세금합계 / 길이 18 */
            String sll_tax_sum,
            /** 매도건수 / 길이 18 */
            String sll_cnt,
            /** 매도금액 / 길이 18 */
            String sll_amt,
            /** 매도장부금액 / 길이 18 */
            String sll_abk_amt,
            /** 손익금액 / 길이 18 */
            String pls_amt,
            /** 수익율 / 길이 15.9 */
            String pft_rt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/dailyTradingPnl} 요청 {@code Input_0} — 종목별실현손익일별매매내역조회.
     *
     * <p>필수: {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt} · {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DailyTradingPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 조회시작일자 / 길이 8 */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt,
            /** 필수 — 종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/dailyTradingPnl} 응답 봉투 — 종목별실현손익일별매매내역조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record DailyTradingPnlResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<DailyTradingPnlOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/inquiry/v1/dailyTradingPnl} 응답 {@code Output_0} (배열 한 줄). */
    public record DailyTradingPnlOutput0(
            /** 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 매매구분코드명 / 길이 50 */
            String sby_dit_cd_nm,
            /** 체결수량 / 길이 18.6 */
            BigDecimal cns_qty,
            /** 체결금액 / 길이 18 */
            BigDecimal cns_amt,
            /** 매도수수료 / 길이 18 */
            BigDecimal sll_fee,
            /** 매도세금금액 / 길이 18 */
            BigDecimal sll_tax_amt,
            /** 대출이자금액 / 길이 18 */
            BigDecimal lon_int_amt,
            /** 매입금액 / 길이 18 */
            BigDecimal phs_amt,
            /** 매수수수료 / 길이 18 */
            BigDecimal byn_fee,
            /** 손익금액 / 길이 18 */
            BigDecimal pls_amt,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/integratedMargin} 요청 {@code Input_0} — 주식통합증거금 현황.
     *
     * <p>필수: {@code act_no}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IntegratedMarginRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/integratedMargin} 응답 봉투 — 주식통합증거금 현황. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record IntegratedMarginResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") IntegratedMarginOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<IntegratedMarginOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/inquiry/v1/integratedMargin} 응답 {@code Output_0} (객체). */
    public record IntegratedMarginOutput0(
            /** 외화주문가능금액3 / 길이 15.3 / 주문가능금액 */
            BigDecimal fc_orr_pbl_amt3,
            /** 교차매매결제금액 / 길이 18 / 결제금(원) */
            BigDecimal cro_sby_stl_amt,
            /** 교차매매계좌여부 / 길이 1 / 약정여부 */
            String cro_sby_act_yn,
            /** 한도금액 / 길이 18 / 한도금액(원) */
            BigDecimal lmt_amt,
            /** 한도사용금액 / 길이 18 / 한도사용금액(원) */
            BigDecimal lmt_use_amt,
            /** 잔여한도금액 / 길이 18 / 한도잔여금액(원) */
            BigDecimal rmn_lmt_amt
    ) {
    }

    /** {@code /krstock/inquiry/v1/integratedMargin} 응답 {@code Output_1} (배열 한 줄). */
    public record IntegratedMarginOutput1(
            /** 통화코드 / 길이 3 */
            String cur_cd,
            /** 외화예수금 / 길이 15.3 */
            BigDecimal fc_dca,
            /** 외화담보금액 / 길이 15.3 */
            BigDecimal fc_mgg_amt,
            /** 해외거래세 / 길이 15.3 */
            BigDecimal ose_trd_tax,
            /** 외화자동재매매대상금액 / 길이 15.3 / 매도금액 */
            BigDecimal fc_ato_re_sby_obj_amt,
            /** 외화주문가능금액 / 길이 15.3 / 자국통화 주문가능금액 */
            BigDecimal fc_orr_pbl_amt,
            /** 적용환율 / 길이 12.6 */
            BigDecimal aly_xcg_rt,
            /** 주문가능금액현금 / 길이 18 */
            BigDecimal orr_pbl_amt_csh,
            /** 전환비율 / 길이 11.8 / 통합증거금 통화간 전환비율 */
            BigDecimal cnv_rt,
            /** 원화환산교차가능금액 / 길이 18 / 타국통화 통합증거금 가능금액(원) */
            BigDecimal krw_tsl_cro_pbl_amt,
            /** 거래통화교차가능금액 / 길이 15.3 / 타국통화 주문가능금액 */
            BigDecimal trd_cur_cro_pbl_amt,
            /** 외화주문가능금액1 / 길이 15.3 / 주문가능금액 */
            BigDecimal fc_orr_pbl_amt1,
            /** 외화주문가능금액2 / 길이 15.3 / 가능금액 */
            BigDecimal fc_orr_pbl_amt2,
            /** 거래통화교차사용금액 / 길이 15.3 / 사용금액 */
            BigDecimal trd_cur_cro_use_amt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/rightsHeld} 요청 {@code Input_0} — 기간별계좌권리현황조회보유.
     *
     * <p>필수: {@code act_no}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RightsHeldRequest(
            /** 선택 — 시작일자 / 길이 8 / YYYYMMDD */
            String sta_dt,
            /** 필수 — 권리계좌번호 / 길이 20 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 권리유형코드 / 길이 2 / .전체 01.배당 02.유상 03.무상 04.매수청구 05.신주인수권증서 06.뮤추얼 07.ETF분배금 08.선박펀드 09.투융자펀드 10.해외자원개발펀드 11.Ritz(부동산신탁) 12.ELS상환 13.DLS상환 14.ELW만기결제 15.기타청산 16.전환/상환 17.ETN분배금 21.흡수합병 22.회사분할 A2.회사분할2 A3.회사분할3 A4.회사분할4 A5.회사분할5 23.주식교환 24.자본감소 25.액면분할 27.종목변경 31.후흡수합병 32.후회사분할 33.후주식교환 34.후자본감소 35.후액면분할 36.후액면병합 37.후종목변경 48.수익증권 4B.말소 */
            String rit_tp_cd
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/rightsHeld} 응답 봉투 — 기간별계좌권리현황조회보유. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record RightsHeldResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") RightsHeldOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<RightsHeldOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/inquiry/v1/rightsHeld} 응답 {@code Output_0} (객체). */
    public record RightsHeldOutput0(
            /** 시작일자 / 길이 8 / YYYYMMDD */
            String sta_dt
    ) {
    }

    /** {@code /krstock/inquiry/v1/rightsHeld} 응답 {@code Output_1} (배열 한 줄). */
    public record RightsHeldOutput1(
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 기준일자 / 길이 8 / YYYYMMDD */
            String bse_dt,
            /** 권리유형코드 / 길이 2 / _.해당사항없음 01.배당 02.유상 03.무상 04.매수청구 05.신주인수권증서 06.뮤추얼 07.ETF분배금 08.선박펀드 09.투융자펀드 10.해외자원개발펀드 11.Ritz(부동산신탁) 12.ELS상환 13.DLS상환 14.ELW만기결제 15.기타청산 16.전환/상환 17.ETN분배금 21.흡수합병 22.회사분할 A2.회사분할2 A3.회사분할3 A4.회사분할4 A5.회사분할5 23.주식교환 24.자본감소 25.액면분할 26.액면병합 27.종목변경 31.후흡수합병 32.후회사분할 33.후주식교환 34.후자본감소 35.후액면분할 36.후액면병합 37.후종목변경 41.(기타)소규모합병 42.(기타)상장 43.(기타)주식매수청구 45.(기타)법원결정 46.(기타)공개매수 47.(기타)주주지분목록작성 48.수익증권 49.임시주총 4A.(기타)발행사 정관등 4B.(기타)말소 4C.(기타)정기보고 50.정기주총 51.전환청구 52.교환청구 53.신주인수권부채권권리행사 54.신주인수권증권권리행사 55.DR전환 56.증권소각 57.신주인수권분리 61.채권원리금상환 62.채권풋옵션 70.실권주_청약공매도 80.공모주_청약공매도 81.권리행사 91.배당옵션 92.자본이득 99.기타 E1.ETN중도상환 E2.ETN만기상환 E3.ETN조기상환 SS.주문임의공매도 */
            String rit_tp_cd,
            /** 보유수량 / 길이 18 */
            BigDecimal hld_qty,
            /** 배정기준가격 / 길이 18 */
            BigDecimal aloc_bse_pr,
            /** 신청금액 / 길이 18 */
            BigDecimal req_amt,
            /** 배정금액지급일자 / 길이 8 / YYYYMMDD */
            String aloc_amt_pym_dt,
            /** 상장일자 / 길이 8 / YYYYMMDD */
            String ltg_dt,
            /** 신청여부 / 길이 1 */
            String req_yn,
            /** 종목명 / 길이 50 */
            String iem_nm,
            /** 대여차입구분코드 / 길이 2 / 01.차입 02.대여(주식) 03.대여풀 04.대여(채권) 05.대여(해외주식) 06.대여(해외채권) */
            String ldg_brw_dit_cd,
            /** 유통구분코드 / 길이 2 / 01.일반 02.유통금융 03.유통대주 */
            String cln_dit_cd,
            /** 배정수량 / 길이 18 */
            BigDecimal aloc_qty,
            /** 신청종료일자 / 길이 8 / YYYYMMDD */
            String req_end_dt,
            /** 신청수량 / 길이 18 */
            BigDecimal req_qty,
            /** 권리배정금액 / 길이 18 */
            BigDecimal rit_aloc_amt,
            /** 상장종목코드 / 길이 12 */
            String ltg_iem_cd,
            /** 처리여부 / 길이 1 */
            String pcs_yn,
            /** 고배당여부 / 길이 1 */
            String hdd_yn,
            /** 예약시작일자 / 길이 8 / YYYYMMDD */
            String bkg_sta_dt,
            /** 예약종료일자 / 길이 8 / YYYYMMDD */
            String bkg_end_dt,
            /** 반대의사접수종료일자 / 길이 8 / YYYYMMDD */
            String rrs_itn_rtn_end_dt,
            /** 매수청구접수종료일자 / 길이 8 / YYYYMMDD */
            String byn_cim_rtn_end_dt
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/rightsScheduled} 요청 {@code Input_0} — 기간별계좌권리현황조회예정.
     *
     * <p>필수: {@code act_no}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RightsScheduledRequest(
            /** 필수 — 권리계좌번호 / 길이 20 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no
    ) {
    }

    /**
     * {@code /krstock/inquiry/v1/rightsScheduled} 응답 봉투 — 기간별계좌권리현황조회예정. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record RightsScheduledResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<RightsScheduledOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/inquiry/v1/rightsScheduled} 응답 {@code Output_0} (배열 한 줄). */
    public record RightsScheduledOutput0(
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 50 */
            String iem_nm,
            /** 권리유형코드 / 길이 2 / .전체 01.배당 02.유상 03.무상 04.매수청구 05.신주인수권증서 06.뮤추얼 07.ETF분배금 08.선박펀드 09.투융자펀드 10.해외자원개발펀드 11.Ritz(부동산신탁) 12.ELS상환 13.DLS상환 14.ELW만기결제 15.기타청산 16.전환/상환 17.ETN분배금 21.흡수합병 22.회사분할 A2.회사분할2 A3.회사분할3 A4.회사분할4 A5.회사분할5 23.주식교환 24.자본감소 25.액면분할 27.종목변경 31.후흡수합병 32.후회사분할 33.후주식교환 34.후자본감소 35.후액면분할 36.후액면병합 37.후종목변경 48.수익증권 4B.말소 */
            String rit_tp_cd,
            /** 권리유형명 / 길이 50 */
            String rit_tp_nm,
            /** 배정수량 / 길이 18 */
            BigDecimal aloc_qty,
            /** 배정비율 / 길이 15.12 */
            BigDecimal aloc_rt,
            /** 권리락일자 / 길이 8 */
            String xgt_dt,
            /** 기준일자 / 길이 8 */
            String bse_dt,
            /** 권리행사종료일자 / 길이 8 */
            String rit_erc_end_dt,
            /** 상장일자 / 길이 8 */
            String ltg_dt,
            /** 권리행사가격 / 길이 18 */
            BigDecimal rit_erc_pr
    ) {
    }
}
