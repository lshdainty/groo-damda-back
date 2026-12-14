package io.groo.damda.namu.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.groo.damda.namu.client.dto.NamuMessage;
import io.groo.damda.namu.client.dto.NamuResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * 나무증권(NH PLUG) 원본 요청 · 응답 — 해외주식 조회 — 가능금액 · 주문체결 · 잔고 · 예약주문 · 일별거래 · 기간손익 · 증거금.
 *
 * <p><b>문서({@code llms-full.txt} 2026-12-03 · API명세서 261015)를 이름 · 블록 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다.
 * <ul>
 *   <li>필드 이름은 문서의 영문 코드 그대로다(snake_case). 자바 관례보다 문서와 1:1 이 먼저다 — 이름을 바꾸면 문서와 대조할 수 없다.</li>
 *   <li>블록({@code Output_0} · {@code Output_1} …)도 문서의 순서 · 객체/배열 구분 그대로다. 블록은 데이터가 있을 때만 온다(없으면 null).</li>
 *   <li>문서가 숫자로 적은 칸((정수) · (실수))은 {@link BigDecimal}, 표기 없는 칸은 문자열이다. 정수도 BigDecimal 인 이유 —
 *       금액 · 수량이 대부분이고, 길이 18 자리 정수는 long 을 넘볼 수 있으며, 나무가 숫자를 문자열로 보내도 그대로 읽힌다.
 *       <b>예외</b>: {@code periodPnl} 응답 두 블록은 숫자 칸도 문자열이다 — 실현손익 화면이 상류 문자열을 그대로 내보낸다(그 레코드 주석).</li>
 *   <li>요청 레코드의 각 칸에 필수 · 선택을 적었다. null 칸은 보내지 않는다.</li>
 * </ul>
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class NamuGbStockInquiryApiDto {

    private NamuGbStockInquiryApiDto() {
    }

    /**
     * {@code /gbstock/inquiry/v1/buyableAmount} 요청 {@code Input_0} — 해외주식 매수가능금액·수량 / 매도가능수량 조회.
     *
     * <p>필수: {@code act_no} · {@code pcs_dit} · {@code fc_sec_trd_nat_cd} · {@code iem_cd} · {@code wtm_cur_knd_cd} · {@code oss_orr_knd_cd} · {@code ahi_nmn_pr_tp_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BuyableAmountRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 처리구분 / 길이 1 / 1.매수가능금액조회 2.매수가능수량조회 3.매도가능수량조회 4.예약매수금액/수량 5.예약매도수량 */
            String pcs_dit,
            /** 필수 — 외화증권거래국가코드 / 길이 3 / 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 필수 — 종목코드 / 길이 12 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd,
            /** 선택 — 외화주문단가 / 길이 15.6 */
            BigDecimal fc_orr_uit_pr,
            /** 필수 — 증거금통화종류코드 / 길이 1 / 1.거래국가통화 2.원화 3.기타통화 4.거래국가통화(통합금거금가능금미포함) */
            String wtm_cur_knd_cd,
            /** 필수 — 해외증권주문종류코드 / 길이 1 / 1.GTS(미국시장주문) 2.기타자동 3.기타수동 */
            String oss_orr_knd_cd,
            /** 필수 — 현물호가유형코드 / 길이 2 / 00.지정가 03.시장가 61.프리마켓(지정가) 62.애프터마켓(지정가) 63.주간거래(지정가) 11.LOO(장개시 지정가) 12.LOC(장마감 지정가) 13.MOO(장개시 시장가) 14.MOC(장마감 시장가) 15.STOP(시장가) 16.STOP LIMIT(지정가) TW.TWAP(시장가) VW.VWAP(시장가) TL.TWAP(지정가) VL.VWAP(지정가) */
            String ahi_nmn_pr_tp_cd,
            /** 선택 — 신용대출코드 / 길이 2 / 00.현금 19.해외주식담보대출 */
            String cfd_lon_cd,
            /** 선택 — 대출일자 / 길이 8 / YYYYMMDD */
            String lon_dt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/buyableAmount} 응답 봉투 — 해외주식 매수가능금액·수량 / 매도가능수량 조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record BuyableAmountResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") BuyableAmountOutput0 output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null;
        }
    }

    /** {@code /gbstock/inquiry/v1/buyableAmount} 응답 {@code Output_0} (객체). */
    public record BuyableAmountOutput0(
            /** 외화예수금 / 길이 15.3 */
            BigDecimal fc_dca,
            /** 담보외화금액 / 길이 15.3 */
            BigDecimal mgg_fc_amt,
            /** 현금증거금 / 길이 15.3 */
            BigDecimal csh_wtm,
            /** 재사용대상금액 / 길이 15.3 */
            BigDecimal re_use_obj_amt,
            /** 재사용환원사용금액 / 길이 15.3 */
            BigDecimal re_use_rtr_use_amt,
            /** 기타사용금액 / 길이 15.3 */
            BigDecimal ect_use_amt,
            /** 주문가능금액 / 길이 15.3 */
            BigDecimal orr_pbl_amt,
            /** 증거금통화코드 / 길이 3 */
            String wtm_cur_cd,
            /** 보유수량 / 길이 18 */
            BigDecimal hld_qty,
            /** 주문가능수량 / 길이 10 */
            BigDecimal orr_pbl_qty,
            /** 매도가능수량 / 길이 18 */
            BigDecimal sll_pbl_qty,
            /** 매도가능수량1 / 길이 18 */
            BigDecimal sll_pbl_qty1,
            /** 매수체결수량 / 길이 18 */
            BigDecimal byn_cns_qty,
            /** 매도체결수량 / 길이 18 */
            BigDecimal sll_cns_qty,
            /** 매도주문수량 / 길이 18 */
            BigDecimal sll_orr_qty,
            /** 처분제한수량 / 길이 18 */
            BigDecimal dps_rsc_qty,
            /** 매수가능수량 / 길이 18 */
            BigDecimal byn_pbl_qty,
            /** 최대가능금액 / 길이 15.3 */
            BigDecimal max_pbl_amt,
            /** 최대가능수량 / 길이 18 */
            BigDecimal max_pbl_qty,
            /** 현금증거금율 / 길이 8.5 */
            BigDecimal csh_wtm_rt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/unexecuted} 요청 {@code Input_0} — 해외주식 주문체결내역.
     *
     * <p>필수: {@code orr_dt} · {@code act_no} · {@code oss_sby_dit_cd} · {@code sot_dit} · {@code ost_cns_dit}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UnexecutedRequest(
            /** 필수 — 주문일자 / 길이 8 */
            String orr_dt,
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 종목코드 / 길이 12 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd,
            /** 필수 — 해외증권매매구분코드 / 길이 1 / 0.전체 1.매도 2.매수 */
            String oss_sby_dit_cd,
            /** 필수 — 정렬구분 / 길이 1 / 0.주문번호순 1.주문번호역순 */
            String sot_dit,
            /** 선택 — 주문번호 / 길이 10 */
            BigDecimal orr_no,
            /** 필수 — 체결구분 / 길이 1 / 0.전체 1.체결 2.미체결 */
            String ost_cns_dit,
            /** 선택 — 해외주식수량구분코드 / 길이 1 */
            String ove_qty_dit_cd
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/unexecuted} 응답 봉투 — 해외주식 주문체결내역. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record UnexecutedResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<UnexecutedOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /gbstock/inquiry/v1/unexecuted} 응답 {@code Output_0} (배열 한 줄). */
    public record UnexecutedOutput0(
            /** 주문번호 / 길이 10 */
            BigDecimal orr_no,
            /** 원주문번호 / 길이 10 */
            BigDecimal org_orr_no,
            /** 해외증권매매구분코드 / 길이 1 */
            String oss_sby_dit_cd,
            /** 매매구분명 / 길이 4 */
            String sby_dit_nm,
            /** 외화증권거래국가코드 / 길이 3 */
            String fc_sec_trd_nat_cd,
            /** 시장구분코드명 / 길이 50 */
            String mkt_dit_cd_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 주문수량 / 길이 18 */
            BigDecimal orr_qty,
            /** 외화주문단가 / 길이 15.6 */
            BigDecimal fc_orr_uit_pr,
            /** 체결수량 / 길이 18 */
            BigDecimal cns_qty,
            /** 체결가격 / 길이 15.6 */
            BigDecimal cns_pr,
            /** 미체결주문수량 / 길이 18 */
            BigDecimal ny_cns_orr_qty,
            /** 정정취소구분코드 / 길이 1 */
            String cor_can_dit_cd,
            /** 정정취소구분명 / 길이 4 */
            String cor_can_dit_nm,
            /** 정정수량 / 길이 18 */
            BigDecimal cor_qty,
            /** 취소수량 / 길이 18 */
            BigDecimal can_qty,
            /** 해외증권자동주문상태코드 / 길이 1 / 0.전송 1.접수 2.거부 3.확인 */
            String oss_ato_orr_sts_cd,
            /** 주문상태명 / 길이 6 */
            String orr_sts_nm,
            /** OMS고객주문번호 / 길이 40 */
            String oms_cus_orr_no,
            /** 거부사유내용 / 길이 500 */
            String rjt_rsn_cts,
            /** 투자국가거래소구분코드 / 길이 4 */
            String ivs_nat_krx_dit_cd,
            /** 주문처리방법코드명 / 길이 40 */
            String orr_pcs_mtd_cd_nm,
            /** 현물호가유형코드 / 길이 2 */
            String ahi_nmn_pr_tp_cd,
            /** 현물호가유형코드명 / 길이 20 */
            String ahi_nmn_pr_tp_cd_nm,
            /** 외화STOP주문기준가격 / 길이 15.6 */
            BigDecimal fc_stop_orr_bse_pr,
            /** 주문상품구분코드 / 길이 2 */
            String orr_pdt_dit_cd,
            /** 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 현금증거금율 / 길이 8.5 */
            BigDecimal csh_wtm_rt,
            /** 신용대출코드 / 길이 2 */
            String cfd_lon_cd,
            /** 신용대출코드명 / 길이 40 */
            String cfd_lon_cd_nm,
            /** 대출일자 / 길이 8 / YYYYMMDD */
            String lon_dt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/balance} 요청 {@code Input_0} — 해외주식 잔고.
     *
     * <p>필수: {@code act_no} · {@code qut_iqr_dit_cd} · {@code fc_sec_trd_nat_cd} · {@code cur_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BalanceRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 시세조회구분코드 / 길이 1 / 1.정규장 9.전체 */
            String qut_iqr_dit_cd,
            /** 필수 — 외화증권거래국가코드 / 길이 3 / 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 필수 — 통화코드 / 길이 3 / KRW.전체 USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String cur_cd,
            /** 선택 — 비용구분코드 / 길이 1 / 0.미포함 1.포함 */
            String xns_dit_cd
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/balance} 응답 봉투 — 해외주식 잔고. 블록은 데이터가 있을 때만 온다(없으면 null).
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

    /** {@code /gbstock/inquiry/v1/balance} 응답 {@code Output_0} (객체). */
    public record BalanceOutput0(
            /** 장부금액 / 길이 18 */
            BigDecimal abk_amt,
            /** 평가금액합계 / 길이 18 */
            BigDecimal eal_amt_sum,
            /** 평가손익합계금액 / 길이 18 */
            BigDecimal eal_pls_sum_amt,
            /** 원화수익율 / 길이 15.9 */
            BigDecimal krw_pft_rt,
            /** 원화예수금 / 길이 18 */
            BigDecimal krw_dca,
            /** 원화미결제정산금액 / 길이 18 */
            BigDecimal krw_ny_stl_xcl_amt,
            /** 총자산금액 / 길이 18 */
            BigDecimal tot_aet_amt,
            /** 외화장부금액 / 길이 15.3 */
            BigDecimal fc_abk_amt,
            /** 외화평가금액 / 길이 15.3 */
            BigDecimal fc_eal_amt,
            /** 외화평가손익금액 / 길이 15.3 */
            BigDecimal fc_eal_pls_amt,
            /** 수익율 / 길이 15.9 */
            BigDecimal pft_rt,
            /** 외화예수금 / 길이 15.3 */
            BigDecimal fc_dca,
            /** 외화미결제정산금액 / 길이 15.3 */
            BigDecimal fc_ny_stl_xcl_amt,
            /** 외화자산금액 / 길이 15.3 */
            BigDecimal fc_aet_amt,
            /** PTP과세금액 / 길이 15.3 */
            BigDecimal ptps_ttn_amt,
            /** PTP과세금액1 / 길이 15.3 */
            BigDecimal ptps_ttn_amt1
    ) {
    }

    /** {@code /gbstock/inquiry/v1/balance} 응답 {@code Output_1} (배열 한 줄). */
    public record BalanceOutput1(
            /** 외화증권거래국가코드 / 길이 3 */
            String fc_sec_trd_nat_cd,
            /** 외화증권거래국가명 / 길이 50 */
            String fc_sec_trd_nat_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 외화증권한글명 / 길이 60 */
            String iem_nm,
            /** 체결기준잔고수량 / 길이 18 */
            BigDecimal cns_bse_bnc_qty,
            /** 매도체결수량 / 길이 18 */
            BigDecimal sll_cns_qty,
            /** 매수체결수량 / 길이 18 */
            BigDecimal byn_cns_qty,
            /** 매도가능수량1 / 길이 18 */
            BigDecimal sll_pbl_qty1,
            /** 외화장부금액 / 길이 15.3 */
            BigDecimal fc_abk_amt,
            /** 원화장부금액1 / 길이 18 */
            BigDecimal krw_abk_amt1,
            /** 외화매입단가 / 길이 15.6 */
            BigDecimal fc_phs_uit_pr,
            /** 매입단가 / 길이 15 */
            BigDecimal phs_uit_pr,
            /** 외화증권종가 / 길이 15.6 */
            BigDecimal fc_sec_end_pr,
            /** 종가 / 길이 15 */
            BigDecimal end_pr,
            /** 외화평가금액 / 길이 15.3 */
            BigDecimal fc_eal_amt,
            /** 원화평가금액 / 길이 18 */
            BigDecimal krw_eal_amt,
            /** 외화평가손익금액 / 길이 15.3 */
            BigDecimal fc_eal_pls_amt,
            /** 원화평가손익금액 / 길이 18 */
            BigDecimal krw_eal_pls_amt,
            /** 평가수익율 / 길이 15.9 */
            BigDecimal eal_pft_rt,
            /** 평가수익율1 / 길이 15.9 */
            BigDecimal eal_pft_rt1,
            /** 통화코드 / 길이 3 */
            String cur_cd,
            /** 매입환율 / 길이 13.6 */
            BigDecimal phs_xcg_rt,
            /** 당일매매기준환율 / 길이 12.6 */
            BigDecimal tdt_sby_bse_xcg_rt,
            /** 외화시장구분코드 / 길이 3 / 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_mkt_dit_cd,
            /** 외화매도손익금액 / 길이 15.3 */
            BigDecimal fc_sll_pls_amt,
            /** 원화매도손익금액 / 길이 18 */
            BigDecimal krw_sll_pls_amt,
            /** 외화매도수익율 / 길이 15.9 */
            BigDecimal fc_sll_pft_rt,
            /** 원화매도수익율 / 길이 15.9 */
            BigDecimal krw_sll_pft_rt,
            /** 외화체결기준매입비 / 길이 15.3 */
            BigDecimal fc_cns_bse_phs_xps,
            /** 원화체결기준매입비 / 길이 18 */
            BigDecimal krw_cns_bse_phs_xps,
            /** 외화평균매입가격 / 길이 15.6 */
            BigDecimal fc_avg_phs_pr,
            /** 원화평균매입가격 / 길이 18 */
            BigDecimal krw_avg_phs_pr,
            /** 외화수수료 / 길이 15.3 */
            BigDecimal fc_fee,
            /** 원화수수료 / 길이 18 */
            BigDecimal krw_fee,
            /** 외화세금금액 / 길이 15.3 */
            BigDecimal fc_tax_amt,
            /** 원화세금금액 / 길이 18 */
            BigDecimal krw_tax_amt,
            /** 외화손익분기매입가격 / 길이 15.6 */
            BigDecimal fc_pls_qtr_phs_pr,
            /** 원화손익분기매입가격 / 길이 18 */
            BigDecimal krw_pls_qtr_phs_pr,
            /** 매매수수료율 / 길이 15.9 */
            BigDecimal sby_fee_rt,
            /** 외화주식최저매매수수료 / 길이 15.3 */
            BigDecimal fc_stk_lws_sby_fee,
            /** 신용대출코드명 / 길이 8 */
            String cfd_lon_cd_nm,
            /** 대출일자 / 길이 8 */
            String lon_dt,
            /** 만기일자 / 길이 8 */
            String xrn_dt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/reservedInquiry} 요청 {@code Input_0} — 해외주식 예약주문조회.
     *
     * <p>필수: {@code fc_mkt_dit_cd} · {@code bkg_orr_dt} · {@code act_no} · {@code sby_dit_cd} · {@code bkg_orr_can_yn} · {@code oss_orr_knd_cd} · {@code bkg_orr_tp_cd} · {@code wtm_cur_knd_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReservedInquiryRequest(
            /** 필수 — 외화시장구분코드 / 길이 3 / 000.전체 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_mkt_dit_cd,
            /** 필수 — 예약주문일자 / 길이 8 / YYYYMMDD */
            String bkg_orr_dt,
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 티커종목코드 / 길이 12 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd,
            /** 필수 — 매매구분코드 / 길이 1 / 0.전체 1.매도 2.매수 */
            String sby_dit_cd,
            /** 필수 — 예약주문취소여부 / 길이 1 / 0.전체 1.접수 2.취소 3.주문전송 4.주문확인 5.실행거부 6.실행거부(현지) 7.완료 */
            String bkg_orr_can_yn,
            /** 필수 — 해외증권주문종류코드 / 길이 1 / 0.전체 1.GTS(미국시장주문) 2.기타자동 3.기타수동 */
            String oss_orr_knd_cd,
            /** 필수 — 예약주문유형코드 / 길이 1 / 0.전체 1.일반예약 2.기간잔량 3.기간지정 4.증거금징수 */
            String bkg_orr_tp_cd,
            /** 필수 — 증거금통화종류코드 / 길이 1 / 0.전체 1.거래국가통화 2.원화 */
            String wtm_cur_knd_cd
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/reservedInquiry} 응답 봉투 — 해외주식 예약주문조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record ReservedInquiryResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<ReservedInquiryOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /gbstock/inquiry/v1/reservedInquiry} 응답 {@code Output_0} (배열 한 줄). */
    public record ReservedInquiryOutput0(
            /** 외화시장구분코드 / 길이 3 / 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_mkt_dit_cd,
            /** 예약주문일자 / 길이 8 / YYYYMMDD */
            String bkg_orr_dt,
            /** 티커종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 통화코드 / 길이 3 / KRW.KRW USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String cur_cd,
            /** 매매구분코드 / 길이 1 / 1.매도 2.매수 */
            String sby_dit_cd,
            /** 매매구분명 / 길이 4 */
            String sby_dit_nm,
            /** 주문수량 / 길이 18 */
            BigDecimal orr_qty,
            /** 주문가격 / 길이 15.6 */
            BigDecimal orr_pr,
            /** 체결수량 / 길이 18 */
            BigDecimal cns_qty,
            /** 체결가격 / 길이 15.6 */
            BigDecimal cns_pr,
            /** 예약주문취소여부 / 길이 1 */
            String bkg_orr_can_yn,
            /** 주문취소구분명 / 길이 50 */
            String orr_can_dit_nm,
            /** 예약주문접수일자 / 길이 8 / YYYYMMDD */
            String bkg_orr_rtn_dt,
            /** 예약주문접수시각 / 길이 8 */
            String bkg_orr_rtn_tm,
            /** 해지일자 / 길이 8 / YYYYMMDD */
            String cct_dt,
            /** 해지시각 / 길이 8 */
            String cct_tm,
            /** 예약접수주문번호 / 길이 10 */
            BigDecimal bkg_rtn_orr_no,
            /** 주문일련번호 / 길이 10 */
            BigDecimal orr_sno,
            /** 주문완료여부 / 길이 1 */
            String orr_cpl_yn,
            /** 처리코드 / 길이 5 */
            String ost_pcs_cd,
            /** 처리메시지내용 / 길이 300 */
            String pcs_msg_cts,
            /** 현물호가유형코드 / 길이 2 / 00. 지정가 03. 시장가 05. 조건부지정가 09. 자사주 11. LOO(장개시 지정가) 12. LOC(장마감 지정가) 13. MOO(장개시 시장가) 14. MOC(장마감 시장가) 15. STOP(시장가) 16. STOP LIMIT(지정가) 41. 부분충족(K-OTC) 42. 전량충족(K-OTC) 61. 프리마켓(지정가) 62. 애프터마켓(지정가) 63. 주간거래(지정가) 71. 신고대량전장시가 73. 신고대량종가 81. 시간외종가 87. 시간외대량 88. 바스켓주문 89. 시간외자사주 90. 최유리지정가 91. 최우선지정가 A0. 현재가 B1. 매수우선1호가 B2. 매수우선2호가 S1. 매도우선1호가 S2. 매도우선2호가 TL. TWAP(지정가) TW. TWAP(시장가) VL. VWAP(지정가) VW. VWAP(시장가) */
            String ahi_nmn_pr_tp_cd,
            /** 현물호가유형코드명 / 길이 20 */
            String ahi_nmn_pr_tp_cd_nm,
            /** 해외증권주문종류코드명 / 길이 20 */
            String oss_orr_knd_cd_nm,
            /** 투자전략코드명 / 길이 10 */
            String ivs_sgy_cd_nm,
            /** 외화현금증거금 / 길이 15.3 */
            BigDecimal fc_csh_wtm,
            /** 외화현금증거금수수료 / 길이 15.3 */
            BigDecimal fc_csh_wtm_fee,
            /** 외화현금증거금세금금액 / 길이 15.3 */
            BigDecimal fc_csh_wtm_tax_amt,
            /** 외화현금증거금거래세 / 길이 15.3 */
            BigDecimal fc_csh_wtm_trd_tax,
            /** 외화시장구분코드명 / 길이 50 */
            String fc_mkt_dit_cd_nm,
            /** 예약주문유형코드 / 길이 1 / 1. 일반예약주문 2. 잔량기준기간예약주문 3. 수량기준기간예약주문 4. 증거금징수 예약 */
            String bkg_orr_tp_cd,
            /** 예약주문유형코드명 / 길이 50 */
            String bkg_orr_tp_cd_nm,
            /** 주문집행시작일자 / 길이 8 / YYYYMMDD */
            String orr_enf_sta_dt,
            /** 주문집행종료일자 / 길이 8 / YYYYMMDD */
            String orr_enf_end_dt,
            /** 누적체결수량 / 길이 18 */
            BigDecimal acl_cns_qty,
            /** 최종주문집행일자 / 길이 8 / YYYYMMDD */
            String lst_orr_enf_dt,
            /** 잔여수량 / 길이 18 */
            BigDecimal rmn_qty,
            /** 증거금통화종류코드 / 길이 1 / 1.거래국가통화 2.원화 3.기타통화 */
            String wtm_cur_knd_cd,
            /** 코드명 / 길이 50 */
            String cd_nm,
            /** 외화STOP주문기준가격 / 길이 15.6 */
            BigDecimal fc_stop_orr_bse_pr,
            /** 주문상품구분코드 / 길이 2 / 00. 해당없음 01. 월배당서비스 02. 교체예약주문 03. 미국Stop예약주문 _ .해당없음 */
            String orr_pdt_dit_cd,
            /** 신용대출코드 / 길이 2 / 00. 일반거래 01. 유통융자 02. 자기융자 03. 유통대주 04. 자기대주 20. 해외주식매도담보대출 19. 해외주식담보대출 99. 종합담보대출 _ .해당사항없음 */
            String cfd_lon_cd,
            /** 신용대출코드명 / 길이 40 */
            String cfd_lon_cd_nm,
            /** 대출일자 / 길이 8 / YYYYMMDD */
            String lon_dt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/stopReservedInquiry} 요청 {@code Input_0} — 해외주식 STOP예약주문조회.
     *
     * <p>필수: {@code bkg_orr_dt} · {@code act_no} · {@code cns_dit_cd} · {@code bkg_orr_can_yn} · {@code nmn_pr_tp_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StopReservedInquiryRequest(
            /** 필수 — 예약주문일자 / 길이 8 / YYYYMMDD */
            String bkg_orr_dt,
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 체결구분코드_IO / 길이 1 / 0.전체 1.체결 2.미체결 */
            String cns_dit_cd,
            /** 필수 — 예약주문취소여부 / 길이 1 / 0.전체 1.접수 2.취소 3.주문전송 4.주문확인 5.실행거부 6.실행거부(현지) 7.완료 */
            String bkg_orr_can_yn,
            /** 필수 — 호가유형코드 / 길이 1 / 0.전체 1.STOP 2.STOP LIMIT 3.지정가 */
            String nmn_pr_tp_cd
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/stopReservedInquiry} 응답 봉투 — 해외주식 STOP예약주문조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record StopReservedInquiryResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<StopReservedInquiryOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /gbstock/inquiry/v1/stopReservedInquiry} 응답 {@code Output_0} (배열 한 줄). */
    public record StopReservedInquiryOutput0(
            /** 예약주문일자 / 길이 8 / YYYYMMDD */
            String bkg_orr_dt,
            /** 예약접수주문번호 / 길이 10 */
            BigDecimal bkg_rtn_orr_no,
            /** 주문집행시작일자 / 길이 8 / YYYYMMDD */
            String orr_enf_sta_dt,
            /** 주문집행종료일자 / 길이 8 / YYYYMMDD */
            String orr_enf_end_dt,
            /** 매매구분코드 / 길이 1 */
            String sby_dit_cd,
            /** 매매구분명_IO / 길이 4 */
            String sby_dit_nm,
            /** 티커종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 현물호가유형코드 / 길이 2 */
            String ahi_nmn_pr_tp_cd,
            /** 현물호가유형코드명_IO / 길이 20 */
            String ahi_nmn_pr_tp_cd_nm,
            /** 예약주문취소여부 / 길이 1 */
            String bkg_orr_can_yn,
            /** 주문취소구분명_IO / 길이 50 */
            String orr_can_dit_nm,
            /** 외화STOP주문기준가격 / 길이 15.6 */
            BigDecimal fc_stop_orr_bse_pr,
            /** 주문가격 / 길이 15.6 */
            BigDecimal orr_pr,
            /** 주문수량 / 길이 18 */
            BigDecimal orr_qty,
            /** 체결구분코드_IO / 길이 1 */
            String cns_dit_cd,
            /** 체결구분코드명_IO / 길이 20 */
            String cns_dit_cd_nm,
            /** 체결가격 / 길이 15.3 */
            BigDecimal cns_pr,
            /** 체결수량 / 길이 18 */
            BigDecimal cns_qty,
            /** 주문완료여부 / 길이 1 */
            String orr_cpl_yn,
            /** 처리코드 / 길이 1 */
            String ost_pcs_cd,
            /** 처리메시지내용 / 길이 300 */
            String pcs_msg_cts,
            /** 누적체결수량 / 길이 18 */
            BigDecimal acl_cns_qty,
            /** 잔여수량_IO / 길이 18 */
            BigDecimal rmn_qty
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/dailyTransaction} 요청 {@code Input_0} — 해외주식 일별거래내역.
     *
     * <p>필수: {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt} · {@code act_trd_cfc_cd} · {@code iem_mlf_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DailyTransactionRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt,
            /** 필수 — 계좌거래분류코드 / 길이 2 / 00.전체 01.입금 02.출금 03.입고 04.출고 05.매수 06.매도 */
            String act_trd_cfc_cd,
            /** 필수 — 종목중분류코드 / 길이 5 / 00001.외화주식 00002.외화채권 00003.외화Warrant 00004.외화수익증권 00005.해외수익증권 */
            String iem_mlf_cd,
            /** 선택 — 종목코드 / 길이 12 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/dailyTransaction} 응답 봉투 — 해외주식 일별거래내역. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record DailyTransactionResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<DailyTransactionOutput0> output0,
            /** {@code Output_1} (객체) */
            @JsonProperty("Output_1") DailyTransactionOutput1 output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null && !output0.isEmpty()) || (output1 != null);
        }
    }

    /** {@code /gbstock/inquiry/v1/dailyTransaction} 응답 {@code Output_0} (배열 한 줄). */
    public record DailyTransactionOutput0(
            /** 거래일자 / 길이 8 */
            String trd_dt,
            /** 거래일련번호 / 길이 5 */
            BigDecimal trd_sno,
            /** 계좌거래유형명 / 길이 50 */
            String act_trd_tp_nm,
            /** 적요코드명 / 길이 50 */
            String sps_cd_nm,
            /** 종목한글명 / 길이 60 */
            String iem_krl_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 거래수량 / 길이 21.6 */
            BigDecimal trd_qty,
            /** 거래단가 / 길이 18.6 */
            BigDecimal trd_uit_pr,
            /** 통화코드명 / 길이 50 */
            String cur_cd_nm,
            /** 적용환율 / 길이 12.6 */
            BigDecimal aly_xcg_rt,
            /** 거래전잔고수량 / 길이 21.6 */
            BigDecimal trd_bf_bnc_qty,
            /** 거래후잔고수량 / 길이 21.6 */
            BigDecimal trd_af_bnc_qty,
            /** 외화거래금액 / 길이 18.2 */
            BigDecimal fc_trd_amt,
            /** 원화거래금액 / 길이 18 */
            BigDecimal krw_trd_amt,
            /** 거래후외화예수금 / 길이 18.2 */
            BigDecimal trd_af_fc_dca,
            /** 거래후예수금 / 길이 18 */
            BigDecimal trd_af_dca,
            /** 거래후외화담보금액 / 길이 18.2 */
            BigDecimal trd_af_fc_mgg_amt,
            /** 거래후원화담보금액 / 길이 18 */
            BigDecimal trd_af_krw_mgg_amt,
            /** 국외제비용외화금액 / 길이 18.2 */
            BigDecimal abd_sdr_xps_fc_amt,
            /** 환산담보금액 / 길이 18.2 */
            BigDecimal tsl_mgg_amt,
            /** 해외수수료 / 길이 18.2 */
            BigDecimal ose_fee,
            /** 국내수수료 / 길이 18 */
            BigDecimal dmt_fee,
            /** 소득세 / 길이 18.2 */
            BigDecimal icm_tax,
            /** 주민세 / 길이 18.2 */
            BigDecimal rsd_tax,
            /** 해외증권종목코드 / 길이 12 */
            String oss_iem_cd,
            /** 해외증권종목명 / 길이 60 */
            String oss_iem_nm,
            /** 거래전외화예수금 / 길이 15.3 */
            BigDecimal trd_bf_fc_dca,
            /** 거래전예수금 / 길이 18 */
            BigDecimal trd_bf_dca,
            /** 해외증권인지세 / 길이 15.3 */
            BigDecimal oss_stm_tax,
            /** 외화환산세액 / 길이 15.3 */
            BigDecimal fc_tsl_txa,
            /** 외화금액 / 길이 15.3 */
            BigDecimal fc_amt,
            /** 원화금액 / 길이 15.3 */
            BigDecimal krw_amt,
            /** 외화세금합계 / 길이 15.3 */
            BigDecimal fc_tax_sum,
            /** 세금합계 / 길이 18 */
            BigDecimal tax_sum,
            /** 외화소득세 / 길이 15.3 */
            BigDecimal fc_icm_tax,
            /** 외화주민세 / 길이 15.3 */
            BigDecimal fc_rsd_tax,
            /** 외화과세표준금액 / 길이 15.3 */
            BigDecimal fc_sas_amt,
            /** 원화과세표준금액 / 길이 18 */
            BigDecimal krw_sas_amt,
            /** 환산산출세액 / 길이 18 */
            BigDecimal tsl_cmu_txa,
            /** 외화거래구분코드 / 길이 2 */
            String fc_trd_dit_cd,
            /** 실거래일자 / 길이 8 */
            String ral_trd_dt
    ) {
    }

    /** {@code /gbstock/inquiry/v1/dailyTransaction} 응답 {@code Output_1} (객체). */
    public record DailyTransactionOutput1(
            /** 입금총액 / 길이 18 */
            BigDecimal rpm_tal,
            /** 출금총액 / 길이 18 */
            BigDecimal drn_tal,
            /** 금액합계 / 길이 18 */
            BigDecimal amt_sum,
            /** 세금합계금액 / 길이 18 */
            BigDecimal tax_sum_amt,
            /** 수수료합계금액 / 길이 18 */
            BigDecimal fee_sum_amt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/periodPnl} 요청 {@code Input_0} — 해외주식 기간손익.
     *
     * <p>필수: {@code act_no} · {@code iqr_dit} · {@code sta_orr_dt} · {@code end_orr_dt}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PeriodPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 조회구분 / 길이 1 / 1.거래통화기준 2.원화기준 */
            String iqr_dit,
            /** 필수 — 시작주문일자 / 길이 8 / YYYYMMDD */
            String sta_orr_dt,
            /** 필수 — 종료주문일자 / 길이 8 / YYYYMMDD */
            String end_orr_dt,
            /** 선택 — 티커종목코드 / 길이 12 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd,
            /** 선택 — 거래통화코드 / 길이 3 / KRW.KRW USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String trd_cur_cd,
            /** 선택 — 외화증권거래국가코드 / 길이 3 / 000.전체 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/periodPnl} 응답 봉투 — 해외주식 기간손익. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record PeriodPnlResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") PeriodPnlOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<PeriodPnlOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /**
     * {@code /gbstock/inquiry/v1/periodPnl} 응답 {@code Output_0} (객체).
     *
     * <p><b>숫자 칸도 문자열이다(예외)</b> — 실현손익({@code /api/v1/namu/account/realized-pnl})이 이 값을 <b>상류 문자열 그대로</b>
     * 내보내기 때문이다(#468 이전 동작). {@link BigDecimal} 로 읽어 다시 글로 쓰면 앞자리 0 · 부호 · 지수 표기가 바뀔 수 있다.
     * 문서를 다시 옮길 때 이 두 블록은 BigDecimal 로 돌리지 않는다.
     */
    public record PeriodPnlOutput0(
            /** 매수수량합계 / 길이 15 */
            String byn_qty_sum,
            /** 외화매수금액합계 / 길이 18.3 */
            String fc_byn_amt_sum,
            /** 매도수량합계 / 길이 15 */
            String sll_qty_sum,
            /** 외화매도금액합계 / 길이 18.3 */
            String fc_sll_amt_sum,
            /** 외화매매손익합계 / 길이 15.3 */
            String fc_sby_pls_sum,
            /** 외화매매수익율 / 길이 15.9 */
            String fc_sby_pft_rt,
            /** 외화제비용합계 / 길이 15.3 */
            String fc_sdr_xps_sum,
            /** 외화실현손익합계 / 길이 15.3 */
            String fc_rzt_pls_sum,
            /** 외화실현수익율 / 길이 15.9 */
            String fc_rzt_pft_rt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/periodPnl} 응답 {@code Output_1} (배열 한 줄).
     *
     * <p><b>숫자 칸도 문자열이다(예외)</b> — 실현손익({@code /api/v1/namu/account/realized-pnl})이 이 값을 <b>상류 문자열 그대로</b>
     * 내보내기 때문이다(#468 이전 동작). {@link BigDecimal} 로 읽어 다시 글로 쓰면 앞자리 0 · 부호 · 지수 표기가 바뀔 수 있다.
     * 문서를 다시 옮길 때 이 두 블록은 BigDecimal 로 돌리지 않는다.
     */
    public record PeriodPnlOutput1(
            /** 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 외화증권거래국가코드 / 길이 3 / 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 외화증권거래국가명 / 길이 50 */
            String fc_sec_trd_nat_nm,
            /** 거래통화코드 / 길이 3 / KRW.KRW USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String trd_cur_cd,
            /** 매수수량 / 길이 18 */
            String byn_qty,
            /** 매수단가 / 길이 15.3 */
            String byn_uit_pr,
            /** 외화매수금액1 / 길이 15.3 */
            String fc_byn_amt1,
            /** 매도수량 / 길이 18 */
            String sll_qty,
            /** 매도단가 / 길이 15.3 */
            String sll_uit_pr,
            /** 외화매도금액 / 길이 15.3 */
            String fc_sll_amt,
            /** 외화매매손익 / 길이 15.3 */
            String fc_sby_pls,
            /** 외화매매수익율 / 길이 15.9 */
            String fc_sby_pft_rt,
            /** 외화제비용 / 길이 15.3 */
            String fc_sdr_xps,
            /** 외화실현손익 / 길이 15.3 */
            String fc_rzt_pls,
            /** 외화실현수익율 / 길이 15.9 */
            String fc_rzt_pft_rt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/periodPnlDetail} 요청 {@code Input_0} — 해외주식 기간손익 상세.
     *
     * <p>필수: {@code act_no} · {@code iqr_dit} · {@code orr_dt} · {@code fc_sec_trd_nat_cd} · {@code trd_cur_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PeriodPnlDetailRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 조회구분 / 길이 1 / 1.거래통화기준 2.원화기준 */
            String iqr_dit,
            /** 선택 — 티커종목코드 / 길이 12 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd,
            /** 필수 — 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 필수 — 외화증권거래국가코드 / 길이 3 / 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 필수 — 거래통화코드 / 길이 3 / KRW.KRW USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String trd_cur_cd
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/periodPnlDetail} 응답 봉투 — 해외주식 기간손익 상세. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record PeriodPnlDetailResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<PeriodPnlDetailOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /gbstock/inquiry/v1/periodPnlDetail} 응답 {@code Output_0} (배열 한 줄). */
    public record PeriodPnlDetailOutput0(
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 매수수량 / 길이 18 */
            BigDecimal byn_qty,
            /** 매수단가 / 길이 15.3 */
            BigDecimal byn_uit_pr,
            /** 외화매수금액1 / 길이 15.3 */
            BigDecimal fc_byn_amt1,
            /** 매도수량 / 길이 18 */
            BigDecimal sll_qty,
            /** 매도단가 / 길이 15.3 */
            BigDecimal sll_uit_pr,
            /** 외화매도금액 / 길이 15.3 */
            BigDecimal fc_sll_amt,
            /** 외화매매손익 / 길이 15.3 */
            BigDecimal fc_sby_pls,
            /** 외화매매수익율 / 길이 15.9 */
            BigDecimal fc_sby_pft_rt,
            /** 외화제비용 / 길이 15.3 */
            BigDecimal fc_sdr_xps,
            /** 외화실현손익 / 길이 15.3 */
            BigDecimal fc_rzt_pls,
            /** 외화실현수익율 / 길이 15.9 */
            BigDecimal fc_rzt_pft_rt
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/margin} 요청 {@code Input_0} — 해외증거금 통화별조회.
     *
     * <p>필수: {@code act_no}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MarginRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no
    ) {
    }

    /**
     * {@code /gbstock/inquiry/v1/margin} 응답 봉투 — 해외증거금 통화별조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record MarginResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<MarginOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /gbstock/inquiry/v1/margin} 응답 {@code Output_0} (배열 한 줄). */
    public record MarginOutput0(
            /** 통화코드 / 길이 14 / KRW.KRW USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String cur_cd,
            /** 예수금 / 길이 18 */
            BigDecimal dca,
            /** 주문증거금 / 길이 18 */
            BigDecimal orr_wtm,
            /** 기타담보금액 / 길이 18 */
            BigDecimal ect_mgg_amt,
            /** 출금가능금액 / 길이 18 */
            BigDecimal drn_pbl_amt,
            /** 외화예수금 / 길이 15.3 */
            BigDecimal fc_dca,
            /** 외화담보금액 / 길이 15.3 */
            BigDecimal fc_mgg_amt,
            /** 기타담보외화금액 / 길이 15.3 */
            BigDecimal ect_mgg_fc_amt,
            /** 외화출금가능금액 / 길이 15.3 */
            BigDecimal fc_drn_pbl_amt,
            /** 매매기준환율 / 길이 12.6 */
            BigDecimal sby_bse_xcg_rt,
            /** 외화미수금 / 길이 18.3 */
            BigDecimal fc_rba,
            /** 미수금 / 길이 18 */
            BigDecimal rba,
            /** 외화미수연체료 / 길이 18.3 */
            BigDecimal fc_rvb_odu_fee,
            /** 미수연체료 / 길이 18 */
            BigDecimal rvb_odu_fee,
            /** 결제후예수금 / 길이 18 */
            BigDecimal stl_af_dca,
            /** 결제후출금가능금액 / 길이 18 */
            BigDecimal stl_af_drn_pbl_amt,
            /** 결제후외화예수금 / 길이 15.3 */
            BigDecimal stl_af_fc_dca,
            /** 결제후외화출금가능금액 / 길이 15.3 */
            BigDecimal stl_af_fc_drn_pbl_amt
    ) {
    }
}
