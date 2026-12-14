package io.groo.damda.namu.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.groo.damda.namu.client.dto.NamuMessage;
import io.groo.damda.namu.client.dto.NamuResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * 나무증권(NH PLUG) 원본 요청 · 응답 — 국내주식 시세 — 현재가 · 체결 · 일자별 · 투자자 · 기간별 · 시간외 · ETF.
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
public final class NamuKrStockQuoteApiDto {

    private NamuKrStockQuoteApiDto() {
    }

    /**
     * {@code /krstock/quote/v1/currentPrice} 요청 {@code Input_0} — 주식현재가 시세.
     *
     * <p>필수: {@code market_cd} · {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CurrentPriceRequest(
            /** 필수 — 시장구분코드 / 길이 3 / KRX/NXT/UNT */
            String market_cd,
            /** 필수 — 종목코드 / 길이 6 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentPrice} 응답 봉투 — 주식현재가 시세. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record CurrentPriceResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") CurrentPriceOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<CurrentPriceOutput1> output1,
            /** {@code Output_2} (객체) */
            @JsonProperty("Output_2") CurrentPriceOutput2 output2
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty()) || (output2 != null);
        }
    }

    /** {@code /krstock/quote/v1/currentPrice} 응답 {@code Output_0} (객체). */
    public record CurrentPriceOutput0(
            /** 종목코드 / 길이 6 */
            String iem_cd,
            /** 종목명 / 길이 41 */
            String iem_nm,
            /** 현재가 / 길이 10 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 10 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 매도호가 / 길이 10 */
            BigDecimal askp,
            /** 매수호가 / 길이 10 */
            BigDecimal bidp,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 거래비율 / 길이 6.2 */
            BigDecimal vol_rate,
            /** 유동주회전율 / 길이 6.2 */
            BigDecimal move_rate,
            /** 거래대금 / 길이 18 */
            BigDecimal acml_tr_pbmn,
            /** 상한가 / 길이 10 */
            BigDecimal stck_mxpr,
            /** 고가 / 길이 10 */
            BigDecimal stck_hgpr,
            /** 시가 / 길이 10 */
            BigDecimal stck_oprc,
            /** 시가대비부호 / 길이 1 */
            String stck_oprc_sign,
            /** 시가대비등락폭 / 길이 10 */
            BigDecimal stck_oprc_vrss,
            /** 저가 / 길이 10 */
            BigDecimal stck_lwpr,
            /** 하한가 / 길이 10 */
            BigDecimal stck_llam,
            /** 호가시간 / 길이 8 */
            String hoga_bsop_hour,
            /** 매도호가1 / 길이 10 */
            BigDecimal askp1,
            /** 매도호가2 / 길이 10 */
            BigDecimal askp2,
            /** 매도호가3 / 길이 10 */
            BigDecimal askp3,
            /** 매도호가4 / 길이 10 */
            BigDecimal askp4,
            /** 매도호가5 / 길이 10 */
            BigDecimal askp5,
            /** 매도호가6 / 길이 10 */
            BigDecimal askp6,
            /** 매도호가7 / 길이 10 */
            BigDecimal askp7,
            /** 매도호가8 / 길이 10 */
            BigDecimal askp8,
            /** 매도호가9 / 길이 10 */
            BigDecimal askp9,
            /** 매도호가10 / 길이 10 */
            BigDecimal askp10,
            /** 매수호가1 / 길이 10 */
            BigDecimal bidp1,
            /** 매수호가2 / 길이 10 */
            BigDecimal bidp2,
            /** 매수호가3 / 길이 10 */
            BigDecimal bidp3,
            /** 매수호가4 / 길이 10 */
            BigDecimal bidp4,
            /** 매수호가5 / 길이 10 */
            BigDecimal bidp5,
            /** 매수호가6 / 길이 10 */
            BigDecimal bidp6,
            /** 매수호가7 / 길이 10 */
            BigDecimal bidp7,
            /** 매수호가8 / 길이 10 */
            BigDecimal bidp8,
            /** 매수호가9 / 길이 10 */
            BigDecimal bidp9,
            /** 매수호가10 / 길이 10 */
            BigDecimal bidp10,
            /** 매도호가잔량1 / 길이 12 */
            BigDecimal askp_rsqn1,
            /** 매도호가잔량2 / 길이 12 */
            BigDecimal askp_rsqn2,
            /** 매도호가잔량3 / 길이 12 */
            BigDecimal askp_rsqn3,
            /** 매도호가잔량4 / 길이 12 */
            BigDecimal askp_rsqn4,
            /** 매도호가잔량5 / 길이 12 */
            BigDecimal askp_rsqn5,
            /** 매도호가잔량6 / 길이 12 */
            BigDecimal askp_rsqn6,
            /** 매도호가잔량7 / 길이 12 */
            BigDecimal askp_rsqn7,
            /** 매도호가잔량8 / 길이 12 */
            BigDecimal askp_rsqn8,
            /** 매도호가잔량9 / 길이 12 */
            BigDecimal askp_rsqn9,
            /** 매도호가잔량10 / 길이 12 */
            BigDecimal askp_rsqn10,
            /** 매수호가잔량1 / 길이 12 */
            BigDecimal bidp_rsqn1,
            /** 매수호가잔량2 / 길이 12 */
            BigDecimal bidp_rsqn2,
            /** 매수호가잔량3 / 길이 12 */
            BigDecimal bidp_rsqn3,
            /** 매수호가잔량4 / 길이 12 */
            BigDecimal bidp_rsqn4,
            /** 매수호가잔량5 / 길이 12 */
            BigDecimal bidp_rsqn5,
            /** 매수호가잔량6 / 길이 12 */
            BigDecimal bidp_rsqn6,
            /** 매수호가잔량7 / 길이 12 */
            BigDecimal bidp_rsqn7,
            /** 매수호가잔량8 / 길이 12 */
            BigDecimal bidp_rsqn8,
            /** 매수호가잔량9 / 길이 12 */
            BigDecimal bidp_rsqn9,
            /** 매수호가잔량10 / 길이 12 */
            BigDecimal bidp_rsqn10,
            /** 총매도잔량 / 길이 12 */
            BigDecimal total_askp_rsqn,
            /** 총매수잔량 / 길이 12 */
            BigDecimal total_bidp_rsqn,
            /** 시간외매도잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn,
            /** 시간외매수잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn,
            /** 피봇2차저항 / 길이 10 */
            BigDecimal pvt_scnd_dmrs,
            /** 피봇1차저항 / 길이 10 */
            BigDecimal pvt_frst_dmrs,
            /** 피봇가 / 길이 10 */
            BigDecimal pvt_pont_val,
            /** 피봇1차지지 / 길이 10 */
            BigDecimal pvt_frst_dmsp,
            /** 피봇2차지지 / 길이 10 */
            BigDecimal pvt_scnd_dmsp,
            /** 코스피코스닥구분 / 길이 6 / 코스피,코스닥,ETN, etc */
            String mrkt_div_isnm,
            /** 업종명 / 길이 40 */
            String bstp_kor_isnm,
            /** 업종코드 / 길이 6 */
            String bstp_cls_code,
            /** 자본금규모 / 길이 6 / 대형주,중형주,소형주, etc */
            String avls_scal_isnm,
            /** 결산월 / 길이 16 / MM월 결산 */
            String stac_month,
            /** 시장조치1 / 길이 16 / 텍스트 문구, etc */
            String market1,
            /** 시장조치2 / 길이 16 / 텍스트 문구, etc */
            String market2,
            /** 시장조치3 / 길이 16 / 텍스트 문구, etc */
            String market3,
            /** 시장조치4 / 길이 16 / 텍스트 문구, etc */
            String market4,
            /** 시장조치5 / 길이 16 / 텍스트 문구, etc */
            String market5,
            /** 시장조치6 / 길이 16 / 텍스트 문구, etc */
            String market6,
            /** CB구분 / 길이 6 */
            String cb_text,
            /** 액면가 / 길이 10 */
            BigDecimal stck_fcam,
            /** 전일종가타이틀 / 길이 12 / 기준가, 평가가격 */
            String prdy_clpr_title,
            /** 전일종가 / 길이 10 */
            BigDecimal stck_prdy_clpr,
            /** 대용가 / 길이 10 */
            BigDecimal stck_sspr,
            /** 공모가 / 길이 7 */
            BigDecimal gongprice,
            /** 5일고가 / 길이 10 */
            BigDecimal d5_hgpr,
            /** 5일저가 / 길이 10 */
            BigDecimal d5_lwpr,
            /** 20일고가 / 길이 10 */
            BigDecimal d20_hgpr,
            /** 20일저가 / 길이 10 */
            BigDecimal d20_lwpr,
            /** 52주최고가 / 길이 10 */
            BigDecimal w52_hgpr,
            /** 52주최고가일 / 길이 4 */
            String w52_hgpr_date,
            /** 52주최저가 / 길이 10 */
            BigDecimal w52_lwpr,
            /** 52주최저가일 / 길이 4 */
            String w52_lwpr_date,
            /** 유동주식수 / 길이 12 */
            BigDecimal move_stcn,
            /** 상장주식수 / 길이 12 */
            BigDecimal lstn_stcn_unit3,
            /** 시가총액 / 길이 12 */
            BigDecimal hts_avls,
            /** 시간 / 길이 5 / HH:MM */
            String memb_bsop_hour,
            /** 매도거래원1 / 길이 6 */
            String seln_mbcr_name1,
            /** 매수거래원1 / 길이 6 */
            String shnu_mbcr_name1,
            /** 매도거래량1 / 길이 12 */
            BigDecimal seln_qty1,
            /** 매수거래량1 / 길이 12 */
            BigDecimal shnu_qty1,
            /** 매도거래원2 / 길이 6 */
            String seln_mbcr_name2,
            /** 매수거래원2 / 길이 6 */
            String shnu_mbcr_name2,
            /** 매도거래량2 / 길이 12 */
            BigDecimal seln_qty2,
            /** 매수거래량2 / 길이 12 */
            BigDecimal shnu_qty2,
            /** 매도거래원3 / 길이 6 */
            String seln_mbcr_name3,
            /** 매수거래원3 / 길이 6 */
            String shnu_mbcr_name3,
            /** 매도거래량3 / 길이 12 */
            BigDecimal seln_qty3,
            /** 매수거래량3 / 길이 12 */
            BigDecimal shnu_qty3,
            /** 매도거래원4 / 길이 6 */
            String seln_mbcr_name4,
            /** 매수거래원4 / 길이 6 */
            String shnu_mbcr_name4,
            /** 매도거래량4 / 길이 12 */
            BigDecimal seln_qty4,
            /** 매수거래량4 / 길이 12 */
            BigDecimal shnu_qty4,
            /** 매도거래원5 / 길이 6 */
            String seln_mbcr_name5,
            /** 매수거래원5 / 길이 6 */
            String shnu_mbcr_name5,
            /** 매도거래량5 / 길이 12 */
            BigDecimal seln_qty5,
            /** 매수거래량5 / 길이 12 */
            BigDecimal shnu_qty5,
            /** 매도외국인거래량 / 길이 12 */
            BigDecimal glob_seln_qty,
            /** 매수외국인거래량 / 길이 12 */
            BigDecimal glob_shnu_qty,
            /** 외국인시간 / 길이 6 / HH:MM */
            String for_hour,
            /** 외국인지분율 / 길이 5.2 */
            BigDecimal for_rate,
            /** 결제일 / 길이 4 / MMDD, etc */
            String crdt_stlm_date,
            /** 잔고비율(%) / 길이 5.2 */
            BigDecimal crdt_rmnd_rate,
            /** 유상기준일 / 길이 4 / MMDD, etc */
            String yu_date,
            /** 무상기준일 / 길이 4 / MMDD, etc */
            String mu_date,
            /** 유상배정비율 / 길이 5.2 */
            BigDecimal yu_rate,
            /** 무상배정비율 / 길이 5.2 */
            BigDecimal mu_rate,
            /** 외국인변동주수 / 길이 10 / 0,1 */
            BigDecimal frgn_ntby_vol,
            /** 자사주 / 길이 1 */
            String jasa,
            /** 상장일 / 길이 8 */
            String stck_lstn_date,
            /** 대주주지분율 / 길이 5.2 */
            BigDecimal dae_rate,
            /** 대주주지분일자 / 길이 6 */
            String dae_date,
            /** 증거금율 / 길이 1 / 1,2,3,4,5 */
            String deposit_gb,
            /** 자본금 / 길이 12 */
            BigDecimal cpfn,
            /** 전체거래원매도합 / 길이 12 */
            BigDecimal total_seln_qty,
            /** 전체거래원매수합 / 길이 12 */
            BigDecimal total_shnu_qty,
            /** 우회상장여부 / 길이 1 / 0, etc */
            String detour_gb,
            /** 증권구분 / 길이 6 / 코스피,코스닥,ETN,ETF,리츠 */
            String scrt_grp_isnm,
            /** 공여율기준일 / 길이 4 */
            String crdt_deal_date,
            /** 공여율(%) / 길이 5.2 */
            BigDecimal crdt_loan_gvrt,
            /** PER / 길이 5.2 */
            BigDecimal per,
            /** 종목별신용한도 / 길이 1 / 0,1,2,3,4,5 */
            String hando_gb,
            /** 가중가 / 길이 10 */
            BigDecimal wghn_avrg_prc,
            /** 상장주식수_주 / 길이 12 */
            BigDecimal lstn_stcn_unit0,
            /** 추가상장주수 / 길이 12 */
            BigDecimal add_lstn_stcn,
            /** 종목comment / 길이 100 */
            String gicomment,
            /** 전일거래량 / 길이 12 */
            BigDecimal prdy_vol,
            /** 전일대비등락부호 / 길이 1 / 1E 상승, 1F 하락, 18 상한가, 19 하한가 */
            String pre_prdy_sign,
            /** 전일대비등락폭 / 길이 10 */
            BigDecimal pre_prdy_vrss,
            /** 연종최고가 / 길이 10 */
            BigDecimal stck_dryy_hgpr,
            /** 연중최고가일 / 길이 4 */
            String dryy_hgpr_date,
            /** 연중최저가 / 길이 10 */
            BigDecimal stck_dryy_lwpr,
            /** 연중최저가일 / 길이 4 */
            String dryy_lwpr_date,
            /** 외국인보유주식수 / 길이 15 */
            BigDecimal frgn_hldn_qty,
            /** 외국인한도율(%) / 길이 5.2 */
            BigDecimal issu_limt_rate,
            /** 매매수량단위 / 길이 5 / 1,0 */
            BigDecimal frml_mrkt_unit,
            /** 경쟁대량방향구분 / 길이 1 / 0, etc */
            String comp_cls_code,
            /** 대량매매구분 / 길이 1 / 0, etc */
            String largem_gb,
            /** PBR / 길이 5.2 */
            BigDecimal pbr,
            /** 디저항값 / 길이 7 */
            BigDecimal dmrs_val,
            /** 디지지값 / 길이 7 */
            BigDecimal dmsp_val,
            /** 전일거래대금 / 길이 12 */
            BigDecimal prdy_tr_pbmn,
            /** VI기준가 / 길이 10 */
            BigDecimal vi_antc_sdpr,
            /** VI상승발동가 / 길이 10 */
            BigDecimal vi_antc_mxpr,
            /** VI하락발동가 / 길이 10 */
            BigDecimal vi_antc_llam,
            /** 투자유의종목여부 / 길이 1 / Y, N */
            String invt_epmd_yn,
            /** 상한수량 / 길이 12 */
            BigDecimal uplm_qty,
            /** 단기과열구분코드 / 길이 1 / 1.단기과열예고 2.단기과열지정 3.단기과열연장 */
            String short_over_code,
            /** 투자주의경고구분코드 / 길이 1 / 1.투자주의 2.투자경고 3.투자주의&gt;투자위험예고 4.투자경고투자위험예고 5.투자위험 */
            String mrkt_alrm_code,
            /** 정리매매여부 / 길이 1 / Y.정리매매종목 */
            String sltr_yn,
            /** 담보유지비율(%) / 길이 6 / 150%, 140%, etc */
            String crd_rt_grd_nm,
            /** 중간가 / 길이 10 */
            BigDecimal mid_prc,
            /** 매도중간가잔량합계수량 / 길이 12 */
            BigDecimal midp_total_askp_rsqn,
            /** 매수중간가잔량합계수량 / 길이 12 */
            BigDecimal midp_total_bidp_rsqn,
            /** nxt중간가 / 길이 10 */
            BigDecimal nxt_mid_prc,
            /** nxt매도중간가잔량합계수량 / 길이 12 */
            BigDecimal nxt_midp_total_askp_rsqn,
            /** nxt매수중간가잔량합계수량 / 길이 12 */
            BigDecimal nxt_midp_total_bidp_rsqn,
            /** 증거금등급구분코드 / 길이 1 / A, 4, 3 */
            String marg_grad_cls_code,
            /** 정규장마감종가 / 길이 10 / KRX PRE/AFTER */
            BigDecimal main_cls_prpr,
            /** 정규장마감등락부호 / 길이 1 / KRX PRE/AFTER */
            String main_cls_vrss_sign,
            /** 정규장마감등락폭 / 길이 10 / KRX PRE/AFTER */
            BigDecimal main_cls_vrss,
            /** 정규장마감등락률 / 길이 5.2 / KRX PRE/AFTER */
            BigDecimal main_cls_ctrt,
            /** 장상태구분코드 / 길이 1 / KRX PRE/AFTER 0.프리 1.정규 2.애프터 A.단일가 C.일시마감 D.개장전 E.KRX종가 F.NXT종가 X.장마감 */
            String market_status,
            /** NXT_VI기준가 / 길이 10 / UNT 조회 시 */
            BigDecimal nxt_vi_antc_sdpr,
            /** NXT_VI상승발동가 / 길이 10 / UNT 조회 시 */
            BigDecimal nxt_vi_antc_mxpr,
            /** NXT_VI_하락발동가 / 길이 10 / UNT 조회 시 */
            BigDecimal nxt_vi_antc_llam
    ) {
    }

    /** {@code /krstock/quote/v1/currentPrice} 응답 {@code Output_1} (배열 한 줄). */
    public record CurrentPriceOutput1(
            /** 시간 / 길이 8 */
            String bsop_hour,
            /** 현재가 / 길이 10 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1E 상승, 1F 하락, 18 상한가, 19 하한가 */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 10 */
            BigDecimal prdy_vrss,
            /** 매도호가 / 길이 10 */
            BigDecimal askp,
            /** 매수호가 / 길이 10 */
            BigDecimal bidp,
            /** 변동거래량 / 길이 12 */
            BigDecimal cntg_vol,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol
    ) {
    }

    /** {@code /krstock/quote/v1/currentPrice} 응답 {@code Output_2} (객체). */
    public record CurrentPriceOutput2(
            /** 동시호가구분 / 길이 1 / 1.동시호가 이외 정규시장 */
            String cncc_aspr_code,
            /** 예상체결가 / 길이 10 */
            BigDecimal antc_cnpr,
            /** 예상체결부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String antc_cntg_sign,
            /** 예상체결등락폭 / 길이 10 */
            BigDecimal antc_cntg_vrss,
            /** 예상체결등락률 / 길이 5.2 */
            BigDecimal antc_prdy_ctrt,
            /** 예상체결수량 / 길이 12 */
            BigDecimal antc_vol,
            /** ECN정보유무구분 / 길이 1 / 0, etc */
            String chkdata,
            /** ECN전일종가 / 길이 10 */
            BigDecimal ovtm_untp_prpr,
            /** ECN부호 / 길이 1 / 1,2,3,4,5, etc */
            String ovtm_untp_sign,
            /** ECN등락폭 / 길이 10 */
            BigDecimal ovtm_untp_vrss,
            /** ECN등락률 / 길이 5.2 */
            BigDecimal ovtm_untp_ctrt,
            /** ECN체결수량 / 길이 12 */
            BigDecimal ovtm_untp_vol,
            /** ECN대비예상체결부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String ovtm_antc_sign,
            /** ECN대비예상체결등락폭 / 길이 10 */
            BigDecimal ovtm_antc_vrss,
            /** ECN대비예상체결등락률 / 길이 5.2 */
            BigDecimal ovtm_antc_ctrt,
            /** 종합스코어링 / 길이 6.2 */
            BigDecimal scoring,
            /** VI거래중지여부 / 길이 1 / UNT 조회 시에만 (정규, 애프더) 1or2.VI발동 그외 정보없음 *KRX/NXT 조회 시 정보없음 (코드값: 0.정상 1.VI발동(KRX) 2.VI발동(NXT)) */
            String vi_type_code
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentExecution} 요청 {@code Input_0} — 주식현재가 당일시간대별체결.
     *
     * <p>필수: {@code market_cd} · {@code iem_cd} · {@code view_main_yn}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CurrentExecutionRequest(
            /** 필수 — 시장구분코드 / 길이 3 / KRX/NXT/UNT */
            String market_cd,
            /** 필수 — 종목코드 / 길이 6 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd,
            /** 선택 — 읽을갯수 / 길이 4 */
            String array_cnt,
            /** 필수 — 정규장시세보기여부 / 길이 1 / Y.정규장 N.전체장(정규장,정규장외) */
            String view_main_yn
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentExecution} 응답 봉투 — 주식현재가 당일시간대별체결. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record CurrentExecutionResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<CurrentExecutionOutput0> output0,
            /** {@code Output_1} (객체) */
            @JsonProperty("Output_1") CurrentExecutionOutput1 output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null && !output0.isEmpty()) || (output1 != null);
        }
    }

    /** {@code /krstock/quote/v1/currentExecution} 응답 {@code Output_0} (배열 한 줄). */
    public record CurrentExecutionOutput0(
            /** 시간 / 길이 8 */
            String bsop_hour,
            /** 현재가 / 길이 8 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 8 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 변동거래량 / 길이 12 */
            BigDecimal cntg_vol,
            /** 누적매수체결량 / 길이 12 */
            BigDecimal shnu_cntg_smtn,
            /** 당일매수비중 / 길이 5.2 */
            BigDecimal bidrate,
            /** 누적매도체결량 / 길이 12 */
            BigDecimal seln_cntg_smtn,
            /** 당일매도비중 / 길이 5.2 */
            BigDecimal askrate,
            /** 누적보합체결량 / 길이 12 */
            BigDecimal stnr_cntg_smtn,
            /** 당일보합비중 / 길이 5.2 */
            BigDecimal unc_rate,
            /** 체결강도 / 길이 6.2 */
            BigDecimal cttr,
            /** 매도호가 / 길이 8 */
            BigDecimal askp,
            /** 매수호가 / 길이 8 */
            BigDecimal bidp,
            /** 전체거래량 / 길이 12 */
            BigDecimal acml_vol
    ) {
    }

    /** {@code /krstock/quote/v1/currentExecution} 응답 {@code Output_1} (객체). */
    public record CurrentExecutionOutput1(
            /** 종목코드 / 길이 6 */
            String iem_cd,
            /** KOR_종목명 / 길이 40 */
            String iem_nm,
            /** 누적매도가체결량 / 길이 12 */
            BigDecimal toffervol,
            /** 누적매수가체결량 / 길이 12 */
            BigDecimal tbidvol,
            /** 누적보합가체결량 / 길이 12 */
            BigDecimal tbovol,
            /** 누적매도가체결건수 / 길이 10 */
            BigDecimal toffersu,
            /** 누적매수가체결건수 / 길이 10 */
            BigDecimal tbidsu,
            /** 누적보합가체결건수 / 길이 10 */
            BigDecimal tbosu,
            /** 현재가 / 길이 8 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 8 */
            BigDecimal prdy_vrss,
            /** 전체거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 시가 / 길이 8 */
            BigDecimal stck_oprc,
            /** 고가 / 길이 8 */
            BigDecimal stck_hgpr,
            /** 저가 / 길이 8 */
            BigDecimal stck_lwpr,
            /** 매도호가 / 길이 8 */
            BigDecimal askp,
            /** 매수호가 / 길이 8 */
            BigDecimal bidp,
            /** 체결강도 / 길이 6.2 */
            BigDecimal cttr,
            /** 신규거래량 / 길이 12 */
            BigDecimal new_volume,
            /** 전일종가 / 길이 8 / 기준가 혹은 전일종가 기준가 우선 셋팅 */
            BigDecimal stck_prdy_clpr
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentDaily} 요청 {@code Input_0} — 주식현재가 일자별.
     *
     * <p>필수: {@code market_cd} · {@code iem_cd} · {@code view_main_yn}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CurrentDailyRequest(
            /** 필수 — 시장구분코드 / 길이 3 / KRX/NXT/UNT */
            String market_cd,
            /** 필수 — 종목코드 / 길이 6 / 예시&gt; NH투자증권인 경우, 005940 */
            String iem_cd,
            /** 선택 — 읽을갯수 / 길이 3 */
            String array_cnt,
            /** 필수 — 정규장시세보기여부 / 길이 1 / Y.정규장 N.전체장(정규장,정규장외) */
            String view_main_yn
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentDaily} 응답 봉투 — 주식현재가 일자별. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record CurrentDailyResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<CurrentDailyOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/quote/v1/currentDaily} 응답 {@code Output_0} (배열 한 줄). */
    public record CurrentDailyOutput0(
            /** 일자 / 길이 8 / YY/MM/DD */
            String bsop_date,
            /** 시가 / 길이 9 */
            BigDecimal stck_oprc,
            /** 고가 / 길이 9 */
            BigDecimal stck_hgpr,
            /** 저가 / 길이 9 */
            BigDecimal stck_lwpr,
            /** 종가 / 길이 9 */
            BigDecimal stck_clpr,
            /** FILLER / 길이 1 */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 거래대금 / 길이 18 */
            BigDecimal acml_tr_pbmn,
            /** 거래량전일비 / 길이 6.2 */
            BigDecimal vol_prdy_rt,
            /** 체결강도 / 길이 6.2 */
            BigDecimal cttr
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentInvestor} 요청 {@code Input_0} — 주식현재가 투자자.
     *
     * <p>필수: {@code market_cd} · {@code iem_cd} · {@code array_cnt}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CurrentInvestorRequest(
            /** 필수 — 시장구분코드 / 길이 3 / KRX/NXT/UNT */
            String market_cd,
            /** 필수 — 종목코드 / 길이 6 */
            String iem_cd,
            /** 필수 — 요청건수 / 길이 3 */
            String array_cnt
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentInvestor} 응답 봉투 — 주식현재가 투자자. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record CurrentInvestorResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<CurrentInvestorOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/quote/v1/currentInvestor} 응답 {@code Output_0} (배열 한 줄). */
    public record CurrentInvestorOutput0(
            /** 거래일자 / 길이 8 / YYYYMMDD */
            String bsop_date1,
            /** 거래일자 / 길이 8 / YYMMDD00 */
            String bsop_date2,
            /** 종가 / 길이 7 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 6 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 거래량 / 길이 10 */
            BigDecimal acml_vol,
            /** 외국인지분율 / 길이 5.2 */
            BigDecimal for_rate,
            /** 외국인순매수량 / 길이 10 */
            BigDecimal frgn_ntby_qty,
            /** 개인투자자순매수량 / 길이 10 */
            BigDecimal person,
            /** 기관계투자자순매수량 / 길이 10 */
            BigDecimal gigwan,
            /** 외국인투자자순매수량 / 길이 10 */
            BigDecimal invest,
            /** 거래원순매수량 / 길이 10 */
            BigDecimal account,
            /** 프로그램 / 길이 10 */
            BigDecimal program
    ) {
    }

    /**
     * {@code /krstock/quote/v1/period} 요청 {@code Input_0} — 국내주식기간별시세(일/주/월/년).
     *
     * <p>필수: {@code market_cd} · {@code iem_cd} · {@code view_main_yn}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PeriodRequest(
            /** 필수 — 시장구분코드 / 길이 3 / KRX/NXT/UNT */
            String market_cd,
            /** 필수 — 단축종목코드 / 길이 9 */
            String iem_cd,
            /** 선택 — 시장분류구분코드 / 길이 1 / 1.거래소 4.코스닥 A.ETN E.ELW T.K-OTC */
            String mrkt_div_cls_code,
            /** 선택 — 종료일 / 길이 8 */
            String edate,
            /** 선택 — 읽을건수 / 길이 4 */
            String array_cnt,
            /** 선택 — 최대이평 / 길이 3 */
            String maxavg,
            /** 선택 — 주기구분 / 길이 1 / 1.일 2.주 3.월 4.년 5.분 6.초 7.틱 */
            String gubun,
            /** 선택 — 분구분 / 길이 3 / 분/초/틱시 입력 */
            String xtick,
            /** 선택 — 당일조회구분 / 길이 1 / 1.당일만조회(분/초/틱에서 사용) 0.전체조회 */
            String today_cls_code,
            /** 선택 — 거래량0봉제외여부 / 길이 1 / 0.허봉+실봉 1.실봉 */
            String fake_tick,
            /** 선택 — 복기구분플래그 / 길이 1 / 0.복기사용안함 1.복기처리사용함 */
            String sur_flag,
            /** 선택 — 복기시작n일전 / 길이 2 / sur_flag값이1일때만기능함 00.D당일데이터복기 01.D-1일전 02.D-2일전 */
            String sur_gb_day_cnt,
            /** 선택 — 복기시작전종료시각 / 길이 6 / HHmmSS sur_flag값이1일때 n일전기준으로복기시작전까지 표현할시각 */
            String sur_bf_end_time,
            /** 선택 — Out1단위변경 / 길이 1 / Out1기준단위 0.변경안함 1.거래량천단위,거래대금백만단위 2.거래량단주,거래대금만백만단위 */
            String out1_scale_change,
            /** 선택 — Out2단위변경 / 길이 1 / Out2기준단위 0.변경안함 1.거래량천단위,거래대금백만단위 2.거래량단주,거래대금만백만단위 */
            String out2_scale_change,
            /** 필수 — 정규장시세보기여부 / 길이 1 / Y.정규장 N.전체장(정규장,정규장외) */
            String view_main_yn
    ) {
    }

    /**
     * {@code /krstock/quote/v1/period} 응답 봉투 — 국내주식기간별시세(일/주/월/년). 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record PeriodResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") PeriodOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<PeriodOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/quote/v1/period} 응답 {@code Output_0} (객체). */
    public record PeriodOutput0(
            /** 조회날짜 / 길이 8 / YYYYMMDD */
            String qry_date,
            /** 조회시간 / 길이 6 / HHmmSS */
            String qry_time,
            /** 단축종목코드 / 길이 9 */
            String iem_cd,
            /** 한글종목명 / 길이 41 */
            String iem_nm,
            /** 현재가 / 길이 10 */
            String stck_prpr,
            /** 전일대비부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String prdy_vrss_sign,
            /** 전일대비 / 길이 10 */
            String prdy_vrss,
            /** 전일대비율 / 길이 5 / float 5.2 */
            String prdy_ctrt,
            /** 누적거래량 / 길이 12 */
            String acml_vol,
            /** 누적거래대금 / 길이 18 */
            String acml_tr_pbmn,
            /** 전일거래량 / 길이 12 */
            String prdy_vol,
            /** 거래량전일비 / 길이 15 / float 15.2 */
            String prdy_vol_rate,
            /** 거래량회전율 / 길이 10 / float 10.5 */
            String vol_rate,
            /** 체결강도 / 길이 6 / float 6.2 */
            String cttr,
            /** 전일체결강도 / 길이 6 / float 6.2 */
            String prdy_cttr,
            /** 매도호가 / 길이 10 */
            String askp,
            /** 매수호가 / 길이 10 */
            String bidp,
            /** 매도1호가잔량 / 길이 12 */
            String askp_rsqn1,
            /** 매수1호가잔량 / 길이 12 */
            String bidp_rsqn1,
            /** 상한가 / 길이 10 */
            String stck_mxpr,
            /** 하한가 / 길이 10 */
            String stck_llam,
            /** 시가 / 길이 10 */
            String stck_oprc,
            /** 고가 / 길이 10 */
            String stck_hgpr,
            /** 저가 / 길이 10 */
            String stck_lwpr,
            /** 상장주수 / 길이 12 */
            String lstn_stcn,
            /** 시가총액 / 길이 10 / 억단위 */
            String hts_avls,
            /** 대주주지분율 / 길이 5 / float 5.2 */
            String dae_rate,
            /** PER / 길이 5 / float 5.2 */
            String per,
            /** PBR / 길이 5 / float 5.2 */
            String pbr,
            /** EPS / 길이 9 */
            String eps,
            /** BPS / 길이 10 */
            String bps,
            /** 전일시가 / 길이 10 */
            String prdy_oprc,
            /** 전일고가 / 길이 10 */
            String prdy_high,
            /** 전일저가 / 길이 10 */
            String prdy_low,
            /** 전일종가 / 길이 10 */
            String prdy_clpr,
            /** 이번주시가 / 길이 10 */
            String tdw_oprc,
            /** 이번주고가 / 길이 10 */
            String tdw_high,
            /** 이번주저가 / 길이 10 */
            String tdw_low,
            /** 이번달시가 / 길이 10 */
            String tdm_oprc,
            /** 이번달고가 / 길이 10 */
            String tdm_high,
            /** 이번달저가 / 길이 10 */
            String tdm_low,
            /** VI정적발동상승 / 길이 10 */
            String vi_sttc_mxpr,
            /** VI정적발동하락 / 길이 10 */
            String vi_sttc_llam,
            /** 장시작시간 / 길이 6 / HHmmSS */
            String start_time,
            /** 장마감시간 / 길이 6 / HHmmSS */
            String end_time,
            /** 영업일 / 길이 8 */
            String bsop_date,
            /** 주식기준가 / 길이 10 */
            String stck_sdpr,
            /** 주식액면가 / 길이 10 */
            String stck_fcam,
            /** 업종한글명 / 길이 40 */
            String bstp_kor_isnm,
            /** 업종코드 / 길이 6 */
            String bstp_cls_code,
            /** 달러환율 / 길이 8 */
            String exchange_prpr,
            /** 마지막N틱봉의틱묶음갯수 / 길이 5 / 최근봉마지막틱갯수 */
            String lasttickcount,
            /** 전송레코드건수 / 길이 5 */
            String send_cnt,
            /** 프리마켓시작시간 / 길이 6 / NXT/UNT프리마켓시작시간 */
            String pre_tr_sta_hour,
            /** 프리마켓종료시간 / 길이 6 / NXT/UNT프리마켓종료시간 */
            String pre_tr_fin_hour,
            /** 메인마겟시작시간 / 길이 6 / NXT/UNT메인마켓시작시간 */
            String main_tr_sta_hour,
            /** 메인마겟종료시간 / 길이 6 / NXT/UNT메인마켓종료시간 */
            String main_tr_fin_hour,
            /** 에프터마겟시작시간 / 길이 6 / NXT/UNT에프터마켓시작시간 */
            String aft_tr_sta_hour,
            /** 에프터마겟종료시간 / 길이 6 / NXT/UNT에프터마켓종료시간 */
            String aft_tr_fin_hour,
            /** 정규장마감전동시호가 / 길이 6 / KRX/UNT종료전동시호가시작시간 */
            String cncc_aspr_sta_hour
    ) {
    }

    /** {@code /krstock/quote/v1/period} 응답 {@code Output_1} (배열 한 줄). */
    public record PeriodOutput1(
            /** 영업일 / 길이 8 */
            String bsop_date,
            /** 시간 / 길이 6 / HHmmSS */
            String bsop_time,
            /** 주식기준가 / 길이 10 */
            String stck_sdpr,
            /** 시가 / 길이 10 */
            String stck_oprc,
            /** 고가 / 길이 10 */
            String stck_hgpr,
            /** 저가 / 길이 10 */
            String stck_lwpr,
            /** 현재가 / 길이 10 */
            String stck_prpr,
            /** 거래량 / 길이 15 */
            String vol,
            /** 거래대금 / 길이 18 */
            String tr_pbmn,
            /** 락구분코드 / 길이 2 / 0.정상 1.권리락 2.배당락or분배락 3.권리락+배당락 4.액면분할 5.액면병합 8.액면분할-권리락 9.액면분할-배당락or분배락 a.액면분할+권리락+배당락 b.액면병합-권리락 c.액면병합-배당락or분배락 d.액면병합-권배락 g.감자 h.회사분할합병 i.추가상장 j.중간배당락 k.권리락+중간배당락 l.액면분할-중간배당락 m.액면분할+권리락+중간배당락 n.액면병합+중간배당락 o.액면병합+권리락+중간배당락 q.회사분할 s.권리락+감자 t.배당락+감자 u.액면분할+감자 v.액면병합+감자 w.액면분할+권리락+감자 x.액면분할+배당락+감자 y.액면병합+권리락+감자 z.액면병합+배당락+감자 A.주식분할 B.주식병합 C.주식분할-권리락 D.주식분할-배당락or분배락 E.주식분할+권리락+배당락 F.주식병합-권리락 G.주식병합-배당락or분배락 H.주식병합+권리락+배당락 I.주식분할-중간배당락 J.주식분할+권리락+중간배당락 K.주식병합-중간배당락 L.주식병합+권리락+중간배당락 M.주식분할+감자 N.주식병합+감자 O.주식분할+권리락+감자 P.주식분할+배당락+감자 Q.주식병합+권리락+감자 R.주식병합+배당락+감자 S.액면분할+권리락+분기배당락 T.액면병합+권리락+분기배당락 U.주식분할+권리락+분기배당락 V.주식병합+권리락+분기배당락 W.권리락+분기배당락 X.ETN증권병합, 분할 */
            String flng_cls_code,
            /** 락비율 / 길이 8 / float 8.2 */
            String prtt_rate,
            /** 뉴스건수 / 길이 3 / 일간일때만처리 */
            String news_cnt,
            /** 상하한가표시 / 길이 1 / 0.기본 1.상한 4.하한 */
            String updownmark,
            /** 액면가변경구분코드 / 길이 2 / 00.해당없음 01.액면분할 02.액면병합 03.주식분할 04.주식병합 99.기타 */
            String fcam_mod_cls_code
    ) {
    }

    /**
     * {@code /krstock/quote/v1/afterHoursCurrent} 요청 {@code Input_0} — 국내주식 시간외현재가.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AfterHoursCurrentRequest(
            /** 필수 — 종목코드 / 길이 6 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/quote/v1/afterHoursCurrent} 응답 봉투 — 국내주식 시간외현재가. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record AfterHoursCurrentResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") AfterHoursCurrentOutput0 output0,
            /** {@code Output_1} (객체) */
            @JsonProperty("Output_1") AfterHoursCurrentOutput1 output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null);
        }
    }

    /** {@code /krstock/quote/v1/afterHoursCurrent} 응답 {@code Output_0} (객체). */
    public record AfterHoursCurrentOutput0(
            /** 종목코드 / 길이 6 */
            String iem_cd,
            /** 종목명 / 길이 41 */
            String iem_nm,
            /** 시장구분 / 길이 1 */
            String mrkt_cls_code,
            /** 거래구분 / 길이 1 */
            String trht_yn,
            /** 장구분 / 길이 1 */
            String mkop_cls_code,
            /** 정규장종가 / 길이 10 */
            BigDecimal stck_prpr,
            /** 기준가 / 길이 10 */
            BigDecimal ovtm_untp_sdpr,
            /** 상한가 / 길이 10 */
            BigDecimal ovtm_untp_mxpr,
            /** 하한가 / 길이 10 */
            BigDecimal ovtm_untp_llam,
            /** 체결시간 / 길이 8 */
            String ovtm_cntg_hour,
            /** 체결가 / 길이 10 */
            BigDecimal ovtm_untp_prpr,
            /** 체결등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 체결등락폭 / 길이 10 */
            BigDecimal ovtm_prdy_vrss,
            /** 체결등락률 / 길이 5.2 */
            BigDecimal ovtm_prdy_ctrt,
            /** 시가 / 길이 10 */
            BigDecimal ovtm_untp_oprc,
            /** 고가 / 길이 10 */
            BigDecimal ovtm_untp_hgpr,
            /** 저가 / 길이 10 */
            BigDecimal ovtm_untp_lwpr,
            /** 거래량 / 길이 12 */
            BigDecimal ovtm_untp_vol,
            /** 거래대금 / 길이 12 */
            BigDecimal ovtm_tr_pbmn,
            /** 매도호가 / 길이 10 */
            BigDecimal ovtm_untp_askp,
            /** 매수호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp,
            /** 호가시간 / 길이 8 */
            String ovtm_bsop_hour,
            /** 매도1차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp1,
            /** 매도2차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp2,
            /** 매도3차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp3,
            /** 매도4차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp4,
            /** 매도5차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp5,
            /** 매도6차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp6,
            /** 매도7차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp7,
            /** 매도8차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp8,
            /** 매도9차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp9,
            /** 매도10차선호가 / 길이 10 */
            BigDecimal ovtm_untp_askp10,
            /** 매수1차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp1,
            /** 매수2차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp2,
            /** 매수3차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp3,
            /** 매수4차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp4,
            /** 매수5차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp5,
            /** 매수6차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp6,
            /** 매수7차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp7,
            /** 매수8차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp8,
            /** 매수9차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp9,
            /** 매수10차선호가 / 길이 10 */
            BigDecimal ovtm_untp_bidp10,
            /** 매도1차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn1,
            /** 매도2차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn2,
            /** 매도3차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn3,
            /** 매도4차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn4,
            /** 매도5차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn5,
            /** 매도6차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn6,
            /** 매도7차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn7,
            /** 매도8차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn8,
            /** 매도9차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn9,
            /** 매도10차선잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn10,
            /** 매수1차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn1,
            /** 매수2차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn2,
            /** 매수3차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn3,
            /** 매수4차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn4,
            /** 매수5차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn5,
            /** 매수6차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn6,
            /** 매수7차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn7,
            /** 매수8차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn8,
            /** 매수9차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn9,
            /** 매수10차선잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn10,
            /** 매도잔량합 / 길이 12 */
            BigDecimal total_askp_rsqn,
            /** 매수잔량합 / 길이 12 */
            BigDecimal total_bidp_rsqn,
            /** 동시구분 / 길이 1 / 1.동시호가 이외 정규시장 */
            String ecn_dongsi,
            /** 예상체결가 / 길이 10 */
            BigDecimal ovtm_antc_cnpr,
            /** 예상체결부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String antc_vrss_sign,
            /** 예상체결등락폭 / 길이 10 */
            BigDecimal antc_cntg_vrss,
            /** 예상체결등락률 / 길이 5.2 */
            BigDecimal antc_cntg_ctrt,
            /** 예상체결수량 / 길이 12 */
            BigDecimal antc_vol,
            /** 예상대금 / 길이 12 */
            BigDecimal antc_tr_pbmn,
            /** 종목정보 / 길이 28 */
            String item_info,
            /** 투자유의종목여부 / 길이 1 / Y.투자유의종목 */
            String ivs_hed_yn,
            /** 단기과열구분코드 / 길이 1 / 1.단기과열예고 2.단기과열지정 3.단기과열연장 */
            String short_ovh_gb,
            /** 투자주의경고구분코드 / 길이 1 / 1.투자주의 2.투자경고 3.투자주의&gt;투자위험예고 4.투자경고투자위험예고 5.투자위험 */
            String alert_gb,
            /** 정리매매여부 / 길이 1 / Y.정리매매종목 */
            String jungri_yn
    ) {
    }

    /** {@code /krstock/quote/v1/afterHoursCurrent} 응답 {@code Output_1} (객체). */
    public record AfterHoursCurrentOutput1(
            /** 일자 / 길이 8 */
            String bsop_date,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 거래량전일비 / 길이 6.2 */
            BigDecimal vol_rate,
            /** 거래대금 / 길이 12 */
            BigDecimal acml_tr_pbmn,
            /** 시가 / 길이 10 */
            BigDecimal stck_oprc,
            /** 고가 / 길이 10 */
            BigDecimal stck_hgpr,
            /** 저가 / 길이 10 */
            BigDecimal stck_lwpr,
            /** 정규장종가 / 길이 10 */
            BigDecimal stck_prpr,
            /** 상한가 / 길이 10 */
            BigDecimal stck_mxpr,
            /** 하한가 / 길이 10 */
            BigDecimal stck_llam,
            /** 액면가 / 길이 10 */
            BigDecimal stck_fcam,
            /** 매도호가 / 길이 10 */
            BigDecimal askp,
            /** 매수호가 / 길이 10 */
            BigDecimal bidp,
            /** 매도잔량 / 길이 12 */
            BigDecimal askp_rsqn,
            /** 매수잔량 / 길이 12 */
            BigDecimal bidp_rsqn,
            /** 매도잔량합 / 길이 12 */
            BigDecimal total_askp_rsqn,
            /** 매수잔량합 / 길이 12 */
            BigDecimal total_bidp_rsqn,
            /** 시간외매도잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn,
            /** 시간외매수잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn,
            /** 외국인시간 / 길이 6 */
            String frgn_hour,
            /** 외국인지분율 / 길이 5.2 */
            BigDecimal for_rate,
            /** 체결등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 10 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 코스피구분 / 길이 6 */
            String sosokz6,
            /** 업종명 / 길이 40 */
            String bstp_kor_isnm,
            /** 업종코드 / 길이 6 */
            String bstp_cls_code,
            /** 자본금규모 / 길이 6 */
            String cap_size,
            /** 신규거래량 / 길이 12 */
            BigDecimal new_volume
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentAfterHoursDaily} 요청 {@code Input_0} — 주식현재가 시간외일자별주가.
     *
     * <p>필수: {@code iem_cd} · {@code date} · {@code array_cnt} · {@code maxavg} · {@code gubun}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CurrentAfterHoursDailyRequest(
            /** 필수 — 종목코드 / 길이 6 */
            String iem_cd,
            /** 필수 — 일자 / 길이 8 / YYYYMMDD */
            String date,
            /** 필수 — 읽을갯수 / 길이 4 */
            String array_cnt,
            /** 필수 — 최대이평 / 길이 3 */
            String maxavg,
            /** 필수 — 구분 / 길이 1 / 1.정규장 2.정규장+시간외단일가 이외.정규장+당일시간외단일가 */
            String gubun
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentAfterHoursDaily} 응답 봉투 — 주식현재가 시간외일자별주가. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record CurrentAfterHoursDailyResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<CurrentAfterHoursDailyOutput0> output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<CurrentAfterHoursDailyOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null && !output0.isEmpty()) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /krstock/quote/v1/currentAfterHoursDaily} 응답 {@code Output_0} (배열 한 줄). */
    public record CurrentAfterHoursDailyOutput0(
            /** 일자 / 길이 8 */
            String bsop_date,
            /** 시가 / 길이 6 */
            BigDecimal stck_oprc,
            /** 고가 / 길이 9 */
            BigDecimal stck_hgpr,
            /** 저가 / 길이 9 */
            BigDecimal stck_lwpr,
            /** 락구분 / 길이 10 */
            String nh_rights
    ) {
    }

    /** {@code /krstock/quote/v1/currentAfterHoursDaily} 응답 {@code Output_1} (배열 한 줄). */
    public record CurrentAfterHoursDailyOutput1(
            /** 현재가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 거래량 / 길이 12 */
            String acml_vol,
            /** 거래대금 / 길이 18 */
            String acml_tr_pbmn
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentAfterHoursExecution} 요청 {@code Input_0} — 주식현재가 시간외시간별체결.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CurrentAfterHoursExecutionRequest(
            /** 필수 — 종목코드 / 길이 6 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/quote/v1/currentAfterHoursExecution} 응답 봉투 — 주식현재가 시간외시간별체결. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record CurrentAfterHoursExecutionResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<CurrentAfterHoursExecutionOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/quote/v1/currentAfterHoursExecution} 응답 {@code Output_0} (배열 한 줄). */
    public record CurrentAfterHoursExecutionOutput0(
            /** 종목코드 / 길이 6 */
            String iem_cd,
            /** 시간 / 길이 8 */
            String bsop_hour,
            /** 시가 / 길이 9 */
            BigDecimal open,
            /** 고가 / 길이 9 */
            BigDecimal high,
            /** 저가 / 길이 9 */
            BigDecimal low,
            /** 현재가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 거래량 / 길이 10 */
            BigDecimal acml_vol,
            /** 변동거래량 / 길이 10 */
            BigDecimal cntg_vol,
            /** 거래대금 / 길이 14 */
            BigDecimal cntg_tr_pbmn,
            /** 매도호가 / 길이 9 */
            BigDecimal askp1,
            /** 매수호가 / 길이 9 */
            BigDecimal bidp1
    ) {
    }

    /**
     * {@code /krstock/quote/v1/afterHoursExpected} 요청 {@code Input_0} — 주식현재가 시간외시간별예상.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AfterHoursExpectedRequest(
            /** 필수 — 종목코드 / 길이 6 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/quote/v1/afterHoursExpected} 응답 봉투 — 주식현재가 시간외시간별예상. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record AfterHoursExpectedResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<AfterHoursExpectedOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/quote/v1/afterHoursExpected} 응답 {@code Output_0} (배열 한 줄). */
    public record AfterHoursExpectedOutput0(
            /** 종목코드 / 길이 6 */
            String iem_cd,
            /** 시간 / 길이 8 */
            String bsop_hour,
            /** 현재가 / 길이 9 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 9 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 거래량 / 길이 10 */
            BigDecimal cntg_vol,
            /** 매도호가 / 길이 9 */
            BigDecimal askp1,
            /** 매수호가 / 길이 9 */
            BigDecimal bidp1,
            /** 매도잔량 / 길이 10 */
            BigDecimal askp_rsqn1,
            /** 매수잔량 / 길이 10 */
            BigDecimal bidp_rsqn1
    ) {
    }

    /**
     * {@code /krstock/quote/v1/etfCurrent} 요청 {@code Input_0} — ETF/ETN 현재가.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EtfCurrentRequest(
            /** 필수 — 종목코드 / 길이 6 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/quote/v1/etfCurrent} 응답 봉투 — ETF/ETN 현재가. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record EtfCurrentResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") EtfCurrentOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<EtfCurrentOutput1> output1,
            /** {@code Output_2} (객체) */
            @JsonProperty("Output_2") EtfCurrentOutput2 output2,
            /** {@code Output_3} (객체) */
            @JsonProperty("Output_3") EtfCurrentOutput3 output3,
            /** {@code Output_4} (객체) */
            @JsonProperty("Output_4") EtfCurrentOutput4 output4
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty()) || (output2 != null) || (output3 != null) || (output4 != null);
        }
    }

    /** {@code /krstock/quote/v1/etfCurrent} 응답 {@code Output_0} (객체). */
    public record EtfCurrentOutput0(
            /** 종목코드 / 길이 6 */
            String iem_cd,
            /** 종목명 / 길이 41 */
            String iem_nm,
            /** 현재가 / 길이 10 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 10 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 5.2 */
            BigDecimal prdy_ctrt,
            /** 매도호가 / 길이 10 */
            BigDecimal askp,
            /** 매수호가 / 길이 10 */
            BigDecimal bidp,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol,
            /** 거래비율 / 길이 6.2 */
            BigDecimal acml_rate,
            /** 유동주회전율 / 길이 5.2 */
            BigDecimal yu_rate,
            /** 거래대금 / 길이 12 */
            BigDecimal acml_tr_pbmn,
            /** 상한가 / 길이 10 */
            BigDecimal stck_mxpr,
            /** 고가 / 길이 10 */
            BigDecimal stck_hgpr,
            /** 시가 / 길이 10 */
            BigDecimal stck_oprc,
            /** 시가대비부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String oprc_sign,
            /** 시가대비등락폭 / 길이 10 */
            BigDecimal oprc_vrss,
            /** 저가 / 길이 10 */
            BigDecimal stck_lwpr,
            /** 하한가 / 길이 10 */
            BigDecimal stck_llam,
            /** 호가시간 / 길이 8 */
            String bsop_hour,
            /** 매도1호가 / 길이 10 */
            BigDecimal askp1,
            /** 매도2호가 / 길이 10 */
            BigDecimal askp2,
            /** 매도3호가 / 길이 10 */
            BigDecimal askp3,
            /** 매도4호가 / 길이 10 */
            BigDecimal askp4,
            /** 매도5호가 / 길이 10 */
            BigDecimal askp5,
            /** 매도6호가 / 길이 10 */
            BigDecimal askp6,
            /** 매도7호가 / 길이 10 */
            BigDecimal askp7,
            /** 매도8호가 / 길이 10 */
            BigDecimal askp8,
            /** 매도9호가 / 길이 10 */
            BigDecimal askp9,
            /** 매도10호가 / 길이 10 */
            BigDecimal askp10,
            /** 매수1호가 / 길이 10 */
            BigDecimal bidp1,
            /** 매수2호가 / 길이 10 */
            BigDecimal bidp2,
            /** 매수3호가 / 길이 10 */
            BigDecimal bidp3,
            /** 매수4호가 / 길이 10 */
            BigDecimal bidp4,
            /** 매수5호가 / 길이 10 */
            BigDecimal bidp5,
            /** 매수6호가 / 길이 10 */
            BigDecimal bidp6,
            /** 매수7호가 / 길이 10 */
            BigDecimal bidp7,
            /** 매수8호가 / 길이 10 */
            BigDecimal bidp8,
            /** 매수9호가 / 길이 10 */
            BigDecimal bidp9,
            /** 매수10호가 / 길이 10 */
            BigDecimal bidp10,
            /** 매도1호가잔량 / 길이 12 */
            BigDecimal askp_rsqn1,
            /** 매도2호가잔량 / 길이 12 */
            BigDecimal askp_rsqn2,
            /** 매도3호가잔량 / 길이 12 */
            BigDecimal askp_rsqn3,
            /** 매도4호가잔량 / 길이 12 */
            BigDecimal askp_rsqn4,
            /** 매도5호가잔량 / 길이 12 */
            BigDecimal askp_rsqn5,
            /** 매도6호가잔량 / 길이 12 */
            BigDecimal askp_rsqn6,
            /** 매도7호가잔량 / 길이 12 */
            BigDecimal askp_rsqn7,
            /** 매도8호가잔량 / 길이 12 */
            BigDecimal askp_rsqn8,
            /** 매도9호가잔량 / 길이 12 */
            BigDecimal askp_rsqn9,
            /** 매도10호가잔량 / 길이 12 */
            BigDecimal askp_rsqn10,
            /** 매수1호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn1,
            /** 매수2호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn2,
            /** 매수3호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn3,
            /** 매수4호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn4,
            /** 매수5호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn5,
            /** 매수6호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn6,
            /** 매수7호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn7,
            /** 매수8호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn8,
            /** 매수9호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn9,
            /** 매수10호가잔량 / 길이 12 */
            BigDecimal bidp_rsqn10,
            /** 총매도호가잔량 / 길이 12 */
            BigDecimal total_askp_rsqn,
            /** 총매수호가잔량 / 길이 12 */
            BigDecimal total_bidp_rsqn,
            /** 시간외매도잔량 / 길이 12 */
            BigDecimal ovtm_askp_rsqn,
            /** 시간외매수잔량 / 길이 12 */
            BigDecimal ovtm_bidp_rsqn,
            /** 피벗2차저항 / 길이 10 */
            BigDecimal pvt_scnd_dmrs,
            /** 피벗1차저항 / 길이 10 */
            BigDecimal pvt_frst_dmrs,
            /** 피벗가 / 길이 10 */
            BigDecimal pvt_pont_val,
            /** 피벗1차지지 / 길이 10 */
            BigDecimal pvt_frst_dmsp,
            /** 피벗2차지지 / 길이 10 */
            BigDecimal pvt_scnd_dmsp,
            /** 코스닥코스피구분 / 길이 6 */
            String mrkt_div_code,
            /** 지수코드 / 길이 6 */
            String bstp_cls_code,
            /** 업종명 / 길이 40 */
            String bstp_kor_isnm,
            /** 자본금규모 / 길이 6 */
            String cap_size,
            /** 결산월 / 길이 16 */
            String stac_month,
            /** 시장조치1 / 길이 16 */
            String market1,
            /** 시장조치2 / 길이 16 */
            String market2,
            /** 시장조치3 / 길이 16 */
            String market3,
            /** 시장조치4 / 길이 16 */
            String market4,
            /** 시장조치5 / 길이 16 */
            String market5,
            /** 시장조치6 / 길이 16 */
            String market6,
            /** CB구분 / 길이 6 */
            String cb_text,
            /** 액면가 / 길이 10 */
            BigDecimal stck_fcam,
            /** 전일종가타이틀 / 길이 12 */
            String prdy_clpr_title,
            /** 전일종가 / 길이 10 */
            BigDecimal prdy_clpr,
            /** 대용가 / 길이 10 */
            BigDecimal stck_sspr,
            /** 공모가 / 길이 10 */
            BigDecimal gongprice,
            /** 5일고가 / 길이 10 */
            BigDecimal d5_hgpr,
            /** 5일저가 / 길이 10 */
            BigDecimal d5_lwpr,
            /** 20일고가 / 길이 10 */
            BigDecimal d20_hgpr,
            /** 20일저가 / 길이 10 */
            BigDecimal d20_lwpr,
            /** 52주최고가 / 길이 10 */
            BigDecimal w52_hgpr,
            /** 52주최저가 / 길이 10 */
            BigDecimal w52_lwpr,
            /** 유동주식수 / 길이 12 */
            BigDecimal move_stcn,
            /** 상장주식수_천주 / 길이 12 */
            BigDecimal lstn_stcn1,
            /** 시가총액 / 길이 12 */
            BigDecimal hts_avls,
            /** 시간 / 길이 5 */
            String cntg_hour,
            /** 매도거래원1 / 길이 6 */
            String seln_mbcr_no1,
            /** 매수거래원1 / 길이 6 */
            String shnu_mbcr_no1,
            /** 매도거래량1 / 길이 12 */
            BigDecimal seln_acml_vol1,
            /** 매수거래량1 / 길이 12 */
            BigDecimal shnu_acml_vol1,
            /** 매도거래원2 / 길이 6 */
            String seln_mbcr_no2,
            /** 매수거래원2 / 길이 6 */
            String shnu_mbcr_no2,
            /** 매도거래량2 / 길이 12 */
            BigDecimal seln_acml_vol2,
            /** 매수거래량2 / 길이 12 */
            BigDecimal shnu_acml_vol2,
            /** 매도거래원3 / 길이 6 */
            String seln_mbcr_no3,
            /** 매수거래원3 / 길이 6 */
            String shnu_mbcr_no3,
            /** 매도거래량3 / 길이 12 */
            BigDecimal seln_acml_vol3,
            /** 매수거래량3 / 길이 12 */
            BigDecimal shnu_acml_vol3,
            /** 매도거래원4 / 길이 6 */
            String seln_mbcr_no4,
            /** 매수거래원4 / 길이 6 */
            String shnu_mbcr_no4,
            /** 매도거래량4 / 길이 12 */
            BigDecimal seln_acml_vol4,
            /** 매수거래량4 / 길이 12 */
            BigDecimal shnu_acml_vol4,
            /** 매도거래원5 / 길이 6 */
            String seln_mbcr_no5,
            /** 매수거래원5 / 길이 6 */
            String shnu_mbcr_no5,
            /** 매도거래량5 / 길이 12 */
            BigDecimal seln_acml_vol5,
            /** 매수거래량5 / 길이 12 */
            BigDecimal shnu_acml_vol5,
            /** 매도외국인거래량 / 길이 12 */
            BigDecimal seln_frgn_vol,
            /** 매수외국인거래량 / 길이 12 */
            BigDecimal shnu_frgn_vol,
            /** 외국인시간 / 길이 6 */
            String frgn_hour,
            /** 외국인지분율 / 길이 5.2 */
            BigDecimal for_rate,
            /** 결제일 / 길이 4 */
            String settdate,
            /** 잔고비율(%) / 길이 5.2 */
            BigDecimal crate,
            /** 유상기준일 / 길이 4 */
            String yudate,
            /** 무상기준일 / 길이 4 */
            String mudate,
            /** 유상배정비율 / 길이 5.2 */
            BigDecimal yurate,
            /** 무상배정비율 / 길이 5.2 */
            BigDecimal murate,
            /** 상장일 / 길이 8 */
            String lstn_date,
            /** 상장주식수_주 / 길이 12 */
            BigDecimal lstn_stcn,
            /** 전체거래원매도합 / 길이 12 */
            BigDecimal total_seln_qty,
            /** 전체거래원매수합 / 길이 12 */
            BigDecimal total_shnu_qty,
            /** 신규거래량 / 길이 12 */
            BigDecimal new_volume
    ) {
    }

    /** {@code /krstock/quote/v1/etfCurrent} 응답 {@code Output_1} (배열 한 줄). */
    public record EtfCurrentOutput1(
            /** 호가시간 / 길이 8 */
            String bsop_hour,
            /** 현재가 / 길이 10 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 10 */
            BigDecimal prdy_vrss,
            /** 매도호가 / 길이 10 */
            BigDecimal askp,
            /** 매수호가 / 길이 10 */
            BigDecimal bidp,
            /** 변동거래량 / 길이 12 */
            BigDecimal cntg_vol,
            /** 거래량 / 길이 12 */
            BigDecimal acml_vol
    ) {
    }

    /** {@code /krstock/quote/v1/etfCurrent} 응답 {@code Output_2} (객체). */
    public record EtfCurrentOutput2(
            /** 동시호가구분 / 길이 1 / 1.동시호가 이외 정규시장 */
            String aspr_cls_code,
            /** 예상체결가 / 길이 10 */
            BigDecimal antc_cnpr,
            /** 예상체결부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String antc_sign,
            /** 예상체결등락폭 / 길이 10 */
            BigDecimal antc_vrss,
            /** 예상체결등락률 / 길이 5.2 */
            BigDecimal antc_ctrt,
            /** 예상체결수량 / 길이 12 */
            BigDecimal antc_vol
    ) {
    }

    /** {@code /krstock/quote/v1/etfCurrent} 응답 {@code Output_3} (객체). */
    public record EtfCurrentOutput3(
            /** ETF구분 / 길이 1 */
            String bu12,
            /** 장중/최종NAV / 길이 10.2 */
            BigDecimal itmt_last_nav,
            /** NAV등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String nav_sign,
            /** NAV등락폭 / 길이 10.2 */
            BigDecimal nav_vrss,
            /** 전일NAV / 길이 10.2 */
            BigDecimal prdy_last_nav,
            /** 괴리율 / 길이 10.2 */
            BigDecimal dprt,
            /** 괴리율부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String dprt_sign,
            /** 구성종목수 / 길이 10 */
            BigDecimal cnfg_cnt,
            /** 순자산총액(억원) / 길이 12 */
            BigDecimal totvalue,
            /** 추적오차율 / 길이 10.2 */
            BigDecimal trc_errt,
            /** LP매도호가잔량1 / 길이 12 */
            BigDecimal lp_askp_rsqn1,
            /** LP매도호가잔량2 / 길이 12 */
            BigDecimal lp_askp_rsqn2,
            /** LP매도호가잔량3 / 길이 12 */
            BigDecimal lp_askp_rsqn3,
            /** LP매도호가잔량4 / 길이 12 */
            BigDecimal lp_askp_rsqn4,
            /** LP매도호가잔량5 / 길이 12 */
            BigDecimal lp_askp_rsqn5,
            /** LP매도호가잔량6 / 길이 12 */
            BigDecimal lp_askp_rsqn6,
            /** LP매도호가잔량7 / 길이 12 */
            BigDecimal lp_askp_rsqn7,
            /** LP매도호가잔량8 / 길이 12 */
            BigDecimal lp_askp_rsqn8,
            /** LP매도호가잔량9 / 길이 12 */
            BigDecimal lp_askp_rsqn9,
            /** LP매도호가잔량10 / 길이 12 */
            BigDecimal lp_askp_rsqn10,
            /** LP매수호가잔량1 / 길이 12 */
            BigDecimal lp_bidp_rsqn1,
            /** LP매수호가잔량2 / 길이 12 */
            BigDecimal lp_bidp_rsqn2,
            /** LP매수호가잔량3 / 길이 12 */
            BigDecimal lp_bidp_rsqn3,
            /** LP매수호가잔량4 / 길이 12 */
            BigDecimal lp_bidp_rsqn4,
            /** LP매수호가잔량5 / 길이 12 */
            BigDecimal lp_bidp_rsqn5,
            /** LP매수호가잔량6 / 길이 12 */
            BigDecimal lp_bidp_rsqn6,
            /** LP매수호가잔량7 / 길이 12 */
            BigDecimal lp_bidp_rsqn7,
            /** LP매수호가잔량8 / 길이 12 */
            BigDecimal lp_bidp_rsqn8,
            /** LP매수호가잔량9 / 길이 12 */
            BigDecimal lp_bidp_rsqn9,
            /** LP매수호가잔량10 / 길이 12 */
            BigDecimal lp_bidp_rsqn10,
            /** ETF복제방법구분코드 / 길이 12 */
            String clon_cls_code,
            /** ETF과세유형코드 / 길이 18 */
            String txtn_type_code
    ) {
    }

    /** {@code /krstock/quote/v1/etfCurrent} 응답 {@code Output_4} (객체). */
    public record EtfCurrentOutput4(
            /** 지수코드 / 길이 6 */
            String bstp_cls_code,
            /** 업종명 / 길이 40 */
            String bstp_kor_isnm,
            /** 지수 / 길이 10.2 */
            BigDecimal prpr_nmix,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 10 */
            BigDecimal prdy_vrss,
            /** 채권지수코드 / 길이 6 */
            String ubjiid,
            /** 채권지수세부코드 / 길이 1 */
            String ubjiid2,
            /** 채권지수 / 길이 10.4 */
            BigDecimal ubjisu,
            /** 채권등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String ubsign,
            /** 채권등락폭 / 길이 10.4 */
            BigDecimal ubchange,
            /** 해외지수심볼 / 길이 12 */
            String symbol,
            /** 해외지수 / 길이 10.2 */
            BigDecimal ovrs_nmix,
            /** 해외지수등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String ovrs_sign,
            /** 해외지수등락폭 / 길이 10.2 */
            BigDecimal ovrs_vrss,
            /** 지수거래소구분 / 길이 1 / 1.코스피 2.코스닥 */
            String jisukpgubun
    ) {
    }

    /**
     * {@code /krstock/quote/v1/etfComponents} 요청 {@code Input_0} — ETF 구성종목시세.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EtfComponentsRequest(
            /** 필수 — ETF종목코드 / 길이 6 */
            String iem_cd
    ) {
    }

    /**
     * {@code /krstock/quote/v1/etfComponents} 응답 봉투 — ETF 구성종목시세. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record EtfComponentsResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<EtfComponentsOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /krstock/quote/v1/etfComponents} 응답 {@code Output_0} (배열 한 줄). */
    public record EtfComponentsOutput0(
            /** 종목코드 / 길이 12 */
            String iem_cd,
            /** 종목명 / 길이 40 */
            String iem_nm,
            /** 현재가 / 길이 7 */
            BigDecimal stck_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보합+리버스(기세) */
            String prdy_vrss_sign,
            /** 등락폭 / 길이 6 */
            BigDecimal prdy_vrss,
            /** 등락률 / 길이 6.2 */
            BigDecimal prdy_ctrt,
            /** 1CU단위증권수(주) / 길이 18.2 */
            BigDecimal cu_unit,
            /** 평가금액2 / 길이 12 */
            BigDecimal totprice,
            /** 비중 / 길이 6.2 */
            BigDecimal vol,
            /** 평가금액 / 길이 18.0 */
            BigDecimal vltn_amt
    ) {
    }
}
