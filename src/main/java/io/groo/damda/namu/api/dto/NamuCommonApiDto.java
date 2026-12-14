package io.groo.damda.namu.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.groo.damda.namu.client.dto.NamuMessage;
import io.groo.damda.namu.client.dto.NamuResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * 나무증권(NH PLUG) 원본 요청 · 응답 — 공통 — 계좌 목록 · 계좌 거래내역(종합 · 입출금) · 국내/해외주식 통합 손익.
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
public final class NamuCommonApiDto {

    private NamuCommonApiDto() {
    }

    /**
     * {@code /n2/acctinfo} 응답 봉투 — 계좌 목록 조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record AcctInfoResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** 고객번호 */
            @JsonProperty("cust_no") String cust_no,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<AcctInfoOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /n2/acctinfo} 응답 {@code Output_0} (배열 한 줄). */
    public record AcctInfoOutput0(
            /** 계좌번호 (잔고·주문 API 의 act_no 로 사용). 이 계좌를 쓸 수 있는 도메인은 같은 항목의 acct_type 을 확인하세요(01·02=운영, 03=모의투자). */
            String acct_no,
            /** 계좌구분코드 — 이 계좌를 사용할 수 있는 도메인이 결정됩니다. 01 = 운영(Live) 일반 계좌 → https://api.nhplug.com:8443. 02 = 운영(Live) 주문대리인 계좌 → https://api.nhplug.com:8443. 03 = 모의투자(Mock) 전용 계좌 → https://moapi.nhplug.com:8443. 계좌구분과 다른 도메인으로 호출하지 마세요. */
            String acct_type
    ) {
    }

    /**
     * {@code /common/inquiry/v1/totalTransaction} 요청 {@code Input_0} — 종합거래내역.
     *
     * <p>필수: {@code iqr_tp_cd} · {@code iqr_rge_cd} · {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt} · {@code iem_llf_cd} · {@code act_trd_dtl_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TotalTransactionRequest(
            /** 필수 — 조회유형코드 / 길이 1 / 1.거래일자순 2.거래일자역순 */
            String iqr_tp_cd,
            /** 필수 — 조회범위코드 / 길이 1 / 1.AMB/CMA발행어음/MMW미포함 2.AMB/CMA발행어음/MMW포함 */
            String iqr_rge_cd,
            /** 필수 — 계좌번호 / 길이 11 */
            String act_no,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt,
            /** 필수 — 종목대분류코드 / 길이 2 / 00.전체 01.주식/ELW 05.채권/ELS 06.CD 07.CP 08.RP 09.수익증권 10.해외수익증권 15.해외주식 16.해외채권 28.발행어음 35.IMA */
            String iem_llf_cd,
            /** 필수 — 계좌거래세부코드 / 길이 2 / 00.전체 01.입출금 02.입출고 03.매매 */
            String act_trd_dtl_cd
    ) {
    }

    /**
     * {@code /common/inquiry/v1/totalTransaction} 응답 봉투 — 종합거래내역. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record TotalTransactionResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<TotalTransactionOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /common/inquiry/v1/totalTransaction} 응답 {@code Output_0} (배열 한 줄). */
    public record TotalTransactionOutput0(
            /** 통화코드 / 길이 3 */
            String cur_cd,
            /** 거래일자 / 길이 8 / YYYYMMDD */
            String trd_dt,
            /** 종목한글명 / 길이 50 */
            String iem_nm,
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 거래수량 / 길이 21.6 */
            BigDecimal trd_qty,
            /** 거래단가 / 길이 18.2 / 단위:주 *국내주식소수점:좌(수익증권) */
            BigDecimal trd_uit_pr,
            /** 거래금액 / 길이 18.2 */
            BigDecimal trd_amt,
            /** 거래후예수금 / 길이 18.2 */
            BigDecimal trd_af_dca,
            /** 거래후잔고수량 / 길이 21.6 */
            BigDecimal trd_af_bnc_qty,
            /** 이자금액 / 길이 18 */
            BigDecimal int_amt,
            /** 거래발생수수료 / 길이 18.2 */
            BigDecimal trd_orn_fee,
            /** 세금합계 / 길이 18.2 */
            BigDecimal tax_sum,
            /** 미수연체료 / 길이 18.2 */
            BigDecimal rvb_odu_fee,
            /** 상대고객성명 / 길이 40 */
            String opi_cus_fnm,
            /** 등록일자 / 길이 8 / YYYYMMDD */
            String rgs_dt,
            /** 적요코드한글약명 / 길이 50 */
            String sps_cd_krl_anm,
            /** 의뢰인성명 / 길이 40 */
            String cli_pe_fnm,
            /** 비고3 / 길이 20 */
            String rks3,
            /** 비고4 / 길이 50 */
            String rks4,
            /** 실거래일자 / 길이 8 / YYYYMMDD */
            String ral_trd_dt
    ) {
    }

    /**
     * {@code /common/inquiry/v1/depositWithdrawal} 요청 {@code Input_0} — 입출금내역.
     *
     * <p>필수: {@code iqr_tp_cd} · {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt} · {@code act_trd_dtl_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DepositWithdrawalRequest(
            /** 필수 — 조회유형코드 / 길이 1 / 1.거래일자순 2.거래일자역순 */
            String iqr_tp_cd,
            /** 필수 — 계좌번호 / 길이 11 */
            String act_no,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt,
            /** 필수 — 계좌거래세부코드 / 길이 2 / 01.전체 AA.입금 BB.출금 */
            String act_trd_dtl_cd
    ) {
    }

    /**
     * {@code /common/inquiry/v1/depositWithdrawal} 응답 봉투 — 입출금내역. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record DepositWithdrawalResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<DepositWithdrawalOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /common/inquiry/v1/depositWithdrawal} 응답 {@code Output_0} (배열 한 줄). */
    public record DepositWithdrawalOutput0(
            /** 거래일자 / 길이 8 / YYYYMMDD */
            String trd_dt,
            /** 거래금액 / 길이 18.2 */
            BigDecimal trd_amt,
            /** 거래후예수금 / 길이 18.2 */
            BigDecimal trd_af_dca,
            /** 상대고객성명 / 길이 40 */
            String opi_cus_fnm,
            /** 적요코드한글약명 / 길이 50 */
            String sps_cd_krl_anm,
            /** 계좌거래유형명 / 길이 50 */
            String act_trd_tp_nm,
            /** 의뢰인성명 / 길이 40 */
            String cli_pe_fnm,
            /** 실거래일자 / 길이 8 / YYYYMMDD */
            String ral_trd_dt
    ) {
    }

    /**
     * {@code /common/inquiry/v1/tradingPnl} 요청 {@code Input_0} — 종목별실현손익현황조회.
     *
     * <p>필수: {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt} · {@code bnc_tp_cd} · {@code dmt_ose_dit_cd} · {@code iqr_dit} · {@code fc_sec_trd_nat_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TradingPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 티커종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 * 국내주식 조회 시 '국내해외구분코드' 1 필수 지정 해외주식 조회 시 '국내해외구분코드' 2 필수 지정 */
            String iem_cd,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt,
            /** 필수 — 잔고유형코드 / 길이 1 / 0.전체 1.온주 2.소수점 */
            String bnc_tp_cd,
            /** 필수 — 국내해외구분코드 / 길이 1 / 0.전체 1.국내 2.해외 */
            String dmt_ose_dit_cd,
            /** 필수 — 조회구분 / 길이 1 / 1.거래통화기준 2.원화기준 */
            String iqr_dit,
            /** 필수 — 외화증권거래국가코드 / 길이 3 / 000.전체(종목조회 시 국내) 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 선택 — 통화코드 / 길이 3 / 000.전체 USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String cur_cd
    ) {
    }

    /**
     * {@code /common/inquiry/v1/tradingPnl} 응답 봉투 — 종목별실현손익현황조회. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record TradingPnlResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<TradingPnlOutput0> output0,
            /** {@code Output_1} (객체) */
            @JsonProperty("Output_1") TradingPnlOutput1 output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null && !output0.isEmpty()) || (output1 != null);
        }
    }

    /** {@code /common/inquiry/v1/tradingPnl} 응답 {@code Output_0} (배열 한 줄). */
    public record TradingPnlOutput0(
            /** 외화증권거래국가코드명 / 길이 50 */
            String fc_sec_trd_nat_cd_nm,
            /** 통화코드 / 길이 3 */
            String cur_cd,
            /** 티커종목코드 / 길이 12 / 해외 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 매수소수점체결수량 / 길이 21.6 */
            BigDecimal byn_dcp_cns_qty,
            /** 매수단가 / 길이 15.3 */
            BigDecimal byn_uit_pr,
            /** 매수소수점체결금액 / 길이 15.3 */
            BigDecimal byn_dcp_cns_amt,
            /** 매수비용금액 / 길이 15.3 */
            BigDecimal byn_xns_amt,
            /** 매수정산금액 / 길이 15.3 */
            BigDecimal byn_xcl_amt,
            /** 매도소수점체결수량 / 길이 21.6 */
            BigDecimal sll_dcp_cns_qty,
            /** 매도단가 / 길이 15.3 */
            BigDecimal sll_uit_pr,
            /** 매도소수점체결금액 / 길이 15.3 */
            BigDecimal sll_dcp_cns_amt,
            /** 매도비용금액 / 길이 15.3 */
            BigDecimal sll_xns_amt,
            /** 매도정산금액 / 길이 15.3 */
            BigDecimal sll_xcl_amt,
            /** 매매손익금액 / 길이 15.3 */
            BigDecimal sby_pls_amt,
            /** 매매손익율 / 길이 10.3 */
            BigDecimal sby_pls_rt,
            /** 제비용 / 길이 15.3 */
            BigDecimal sdr_xps,
            /** 실현손익금액 / 길이 15.3 */
            BigDecimal rzt_pls_amt,
            /** 실현손익수익율 / 길이 15.9 */
            BigDecimal rzt_pls_pft_rt
    ) {
    }

    /** {@code /common/inquiry/v1/tradingPnl} 응답 {@code Output_1} (객체). */
    public record TradingPnlOutput1(
            /** 소수점매수수량 / 길이 21.6 */
            BigDecimal dcp_byn_qty,
            /** 외화매수금액합계 / 길이 18.3 */
            BigDecimal fc_byn_amt_sum,
            /** 소수점매도수량 / 길이 21.6 */
            BigDecimal dcp_sll_qty,
            /** 외화매도금액합계 / 길이 18.3 */
            BigDecimal fc_sll_amt_sum,
            /** 외화매매손익합계 / 길이 15.3 */
            BigDecimal fc_sby_pls_sum,
            /** 외화매매수익율 / 길이 15.9 */
            BigDecimal fc_sby_pft_rt,
            /** 외화제비용합계 / 길이 15.3 */
            BigDecimal fc_sdr_xps_sum,
            /** 외화실현손익합계 / 길이 15.3 */
            BigDecimal fc_rzt_pls_sum,
            /** 외화실현수익율 / 길이 15.9 */
            BigDecimal fc_rzt_pft_rt
    ) {
    }

    /**
     * {@code /common/inquiry/v1/dailyTradingPnl} 요청 {@code Input_0} — 종목별실현손익일별매매내역조회.
     *
     * <p>필수: {@code act_no} · {@code bnc_tp_cd} · {@code iqr_dit} · {@code fc_sec_trd_nat_cd} · {@code iem_cd} · {@code iqr_sta_dt} · {@code iqr_end_dt}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DailyTradingPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 잔고유형코드 / 길이 1 / 0.전체 1.온주 2.소수점 */
            String bnc_tp_cd,
            /** 필수 — 조회구분 / 길이 1 / 1.거래통화기준 2.원화기준 */
            String iqr_dit,
            /** 필수 — 외화증권거래국가코드 / 길이 3 / 000.국내 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 필수 — 종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt
    ) {
    }

    /**
     * {@code /common/inquiry/v1/dailyTradingPnl} 응답 봉투 — 종목별실현손익일별매매내역조회. 블록은 데이터가 있을 때만 온다(없으면 null).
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

    /** {@code /common/inquiry/v1/dailyTradingPnl} 응답 {@code Output_0} (배열 한 줄). */
    public record DailyTradingPnlOutput0(
            /** 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 매매구분코드 / 길이 1 / 1.매도 2.매수 */
            String sby_dit_cd,
            /** 매매구분코드명 / 길이 50 */
            String sby_dit_cd_nm,
            /** 소수점체결수량 / 길이 21.6 */
            BigDecimal dcp_cns_qty,
            /** 매매단가 / 길이 18.3 */
            BigDecimal sby_uit_pr,
            /** 외화매매체결금액 / 길이 18.3 */
            BigDecimal fc_sby_cns_amt,
            /** 외화매매수수료 / 길이 18.3 */
            BigDecimal fc_sby_fee,
            /** 외화매매거래세 / 길이 18.3 */
            BigDecimal fc_sby_trd_tax,
            /** 대출이자외화환산금액 / 길이 18.3 */
            BigDecimal lon_int_fc_tsl_amt,
            /** 제비용1 / 길이 15.3 */
            BigDecimal sdr_xps,
            /** 매매손익금액 / 길이 15.3 */
            BigDecimal sby_pls_amt,
            /** 매매손익율 / 길이 10.3 */
            BigDecimal sby_pls_rt,
            /** 실현손익금액 / 길이 15.3 */
            BigDecimal rzt_pls_amt,
            /** 실현손익수익율 / 길이 15.9 */
            BigDecimal rzt_pls_pft_rt,
            /** 외화매입금액 / 길이 18.3 */
            BigDecimal fc_phs_amt,
            /** 외화매입수수료 / 길이 18.3 */
            BigDecimal fc_phs_fee
    ) {
    }

    /**
     * {@code /common/inquiry/v1/periodPnl} 요청 {@code Input_0} — 기간손익.
     *
     * <p>필수: {@code act_no} · {@code iqr_sta_dt} · {@code iqr_end_dt} · {@code bnc_tp_cd} · {@code dmt_ose_dit_cd} · {@code iqr_dit} · {@code fc_sec_trd_nat_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PeriodPnlRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 선택 — 티커종목코드 / 길이 12 / 예시&gt; NH투자증권인 경우, 005940 * 국내주식 조회 시 '국내해외구분코드' 1 필수 지정 해외주식 조회 시 '국내해외구분코드' 2 필수 지정 */
            String iem_cd,
            /** 필수 — 조회시작일자 / 길이 8 / YYYYMMDD */
            String iqr_sta_dt,
            /** 필수 — 조회종료일자 / 길이 8 / YYYYMMDD */
            String iqr_end_dt,
            /** 필수 — 잔고유형코드 / 길이 1 / 0.전체 1.온주 2.소수점 */
            String bnc_tp_cd,
            /** 필수 — 국내해외구분코드 / 길이 1 / 0.전체 1.국내 2.해외 */
            String dmt_ose_dit_cd,
            /** 필수 — 조회구분 / 길이 1 / 1.거래통화기준 2.원화기준 */
            String iqr_dit,
            /** 필수 — 외화증권거래국가코드 / 길이 3 / 000.전체(종목조회 시 국내) 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 선택 — 통화코드 / 길이 3 / 000.전체 USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String cur_cd
    ) {
    }

    /**
     * {@code /common/inquiry/v1/periodPnl} 응답 봉투 — 기간손익. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record PeriodPnlResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<PeriodPnlOutput0> output0,
            /** {@code Output_1} (객체) */
            @JsonProperty("Output_1") PeriodPnlOutput1 output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null && !output0.isEmpty()) || (output1 != null);
        }
    }

    /** {@code /common/inquiry/v1/periodPnl} 응답 {@code Output_0} (배열 한 줄). */
    public record PeriodPnlOutput0(
            /** 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 외화증권거래국가코드명 / 길이 50 */
            String fc_sec_trd_nat_cd_nm,
            /** 통화코드 / 길이 3 */
            String cur_cd,
            /** 매수소수점체결수량 / 길이 21.6 */
            BigDecimal byn_dcp_cns_qty,
            /** 매수단가 / 길이 15.3 */
            BigDecimal byn_uit_pr,
            /** 매수소수점체결금액 / 길이 15.3 */
            BigDecimal byn_dcp_cns_amt,
            /** 매수비용금액 / 길이 15.3 */
            BigDecimal byn_xns_amt,
            /** 매수정산금액 / 길이 15.3 */
            BigDecimal byn_xcl_amt,
            /** 매도소수점체결수량 / 길이 21.6 */
            BigDecimal sll_dcp_cns_qty,
            /** 매도단가 / 길이 15.3 */
            BigDecimal sll_uit_pr,
            /** 매도소수점체결금액 / 길이 15.3 */
            BigDecimal sll_dcp_cns_amt,
            /** 매도비용금액 / 길이 15.3 */
            BigDecimal sll_xns_amt,
            /** 매도정산금액 / 길이 15.3 */
            BigDecimal sll_xcl_amt,
            /** 매매손익금액 / 길이 15.3 */
            BigDecimal sby_pls_amt,
            /** 매매손익율 / 길이 10.3 */
            BigDecimal sby_pls_rt,
            /** 제비용1 / 길이 15.3 */
            BigDecimal sdr_xps,
            /** 실현손익금액 / 길이 15.3 */
            BigDecimal rzt_pls_amt,
            /** 실현손익수익율 / 길이 15.9 */
            BigDecimal rzt_pls_pft_rt
    ) {
    }

    /** {@code /common/inquiry/v1/periodPnl} 응답 {@code Output_1} (객체). */
    public record PeriodPnlOutput1(
            /** 소수점매수수량 / 길이 21.6 */
            BigDecimal dcp_byn_qty,
            /** 외화매수금액합계 / 길이 18.3 */
            BigDecimal fc_byn_amt_sum,
            /** 소수점매도수량 / 길이 21.6 */
            BigDecimal dcp_sll_qty,
            /** 외화매도금액합계 / 길이 18.3 */
            BigDecimal fc_sll_amt_sum,
            /** 외화매매손익합계 / 길이 15.3 */
            BigDecimal fc_sby_pls_sum,
            /** 외화매매수익율 / 길이 15.9 */
            BigDecimal fc_sby_pft_rt,
            /** 외화제비용합계 / 길이 15.3 */
            BigDecimal fc_sdr_xps_sum,
            /** 외화실현손익합계 / 길이 15.3 */
            BigDecimal fc_rzt_pls_sum,
            /** 외화실현수익율 / 길이 15.9 */
            BigDecimal fc_rzt_pft_rt
    ) {
    }

    /**
     * {@code /common/inquiry/v1/periodPnlDetail} 요청 {@code Input_0} — 기간손익 상세.
     *
     * <p>필수: {@code act_no} · {@code bnc_tp_cd} · {@code iqr_dit} · {@code orr_dt} · {@code fc_sec_trd_nat_cd} · {@code cur_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PeriodPnlDetailRequest(
            /** 필수 — 계좌번호 / 길이 11 / /n2/acctinfo 의 acct_no 사용 (운영은 acct_type=01·02, 모의투자는 03 계좌만 유효) */
            String act_no,
            /** 필수 — 잔고유형코드 / 길이 1 / 0.전체 1.온주 2.소수점 */
            String bnc_tp_cd,
            /** 필수 — 조회구분 / 길이 1 / 1.거래통화기준 2.원화기준 */
            String iqr_dit,
            /** 필수 — 주문일자 / 길이 8 / YYYYMMDD */
            String orr_dt,
            /** 필수 — 외화증권거래국가코드 / 길이 3 / 000.국내 200.미국 070.일본 120.홍콩 160.상해 170.심천 */
            String fc_sec_trd_nat_cd,
            /** 필수 — 통화코드 / 길이 3 / KRW.KRW USD.USD CNY.CNY HKD.HKD JPY.JPY */
            String cur_cd
    ) {
    }

    /**
     * {@code /common/inquiry/v1/periodPnlDetail} 응답 봉투 — 기간손익 상세. 블록은 데이터가 있을 때만 온다(없으면 null).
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

    /** {@code /common/inquiry/v1/periodPnlDetail} 응답 {@code Output_0} (배열 한 줄). */
    public record PeriodPnlDetailOutput0(
            /** 티커종목코드 / 길이 12 / 해외 */
            String iem_cd,
            /** 종목명 / 길이 60 */
            String iem_nm,
            /** 매매구분코드명 / 길이 50 */
            String sby_dit_cd_nm,
            /** 소수점체결수량 / 길이 21.6 */
            BigDecimal dcp_cns_qty,
            /** 매매단가 / 길이 18.3 */
            BigDecimal sby_uit_pr,
            /** 외화매매체결금액 / 길이 18.3 */
            BigDecimal fc_sby_cns_amt,
            /** 외화매매수수료 / 길이 18.3 */
            BigDecimal fc_sby_fee,
            /** 외화매매거래세 / 길이 18.3 */
            BigDecimal fc_sby_trd_tax,
            /** 대출이자외화환산금액 / 길이 18.3 */
            BigDecimal lon_int_fc_tsl_amt,
            /** 제비용1 / 길이 15.3 */
            BigDecimal sdr_xps,
            /** 매매손익금액 / 길이 15.3 */
            BigDecimal sby_pls_amt,
            /** 매매손익율 / 길이 10.3 */
            BigDecimal sby_pls_rt,
            /** 실현손익금액 / 길이 15.3 */
            BigDecimal rzt_pls_amt,
            /** 실현손익수익율 / 길이 15.9 */
            BigDecimal rzt_pls_pft_rt,
            /** 외화매입금액 / 길이 18.3 */
            BigDecimal fc_phs_amt,
            /** 외화매입수수료 / 길이 18.3 */
            BigDecimal fc_phs_fee
    ) {
    }
}
