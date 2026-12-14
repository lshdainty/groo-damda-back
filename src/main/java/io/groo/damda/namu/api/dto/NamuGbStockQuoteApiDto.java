package io.groo.damda.namu.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.groo.damda.namu.client.dto.NamuMessage;
import io.groo.damda.namu.client.dto.NamuResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * 나무증권(NH PLUG) 원본 요청 · 응답 — 해외주식 시세 — 현재가 · 체결추이 · 기간별(개별종목 · 지수 · 환율).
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
public final class NamuGbStockQuoteApiDto {

    private NamuGbStockQuoteApiDto() {
    }

    /**
     * {@code /gbstock/quote/v1/current} 요청 {@code Input_0} — 해외주식 현재가상세.
     *
     * <p>필수: {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CurrentRequest(
            /** 필수 — 종목코드 / 길이 15 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd
    ) {
    }

    /**
     * {@code /gbstock/quote/v1/current} 응답 봉투 — 해외주식 현재가상세. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record CurrentResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") CurrentOutput0 output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null;
        }
    }

    /** {@code /gbstock/quote/v1/current} 응답 {@code Output_0} (객체). */
    public record CurrentOutput0(
            /** 종목코드 / 길이 15 */
            String iem_cd,
            /** 종목명 / 길이 40 */
            String iem_nm,
            /** 업종코드 / 길이 4 */
            String industry_code,
            /** 업종명 / 길이 100 */
            String industry_name,
            /** 현재가 / 길이 17 */
            BigDecimal trdprc,
            /** 전일대비구분 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String netchng_cls,
            /** 전일대비 / 길이 17 */
            BigDecimal netchng,
            /** 전일대비율 / 길이 8 */
            BigDecimal pctchng,
            /** 시가 / 길이 17 */
            BigDecimal open_prc,
            /** 고가 / 길이 17 */
            BigDecimal high,
            /** 저가 / 길이 17 */
            BigDecimal low,
            /** 거래량 / 길이 15 */
            BigDecimal acvol,
            /** 상한가 / 길이 17 */
            BigDecimal uplimit,
            /** 상한가비율 / 길이 8 */
            BigDecimal uplimit_rate,
            /** 하한가 / 길이 17 */
            BigDecimal lolimit,
            /** 하한가비율 / 길이 8 */
            BigDecimal lolimit_rate,
            /** 52주최고가 / 길이 17 */
            BigDecimal w52high_prc,
            /** 52주최고가대비 / 길이 17 */
            BigDecimal w52highprc_netchng,
            /** 52주최고일자 / 길이 8 */
            String w52high_date,
            /** 52주최저가 / 길이 17 */
            BigDecimal w52low_prc,
            /** 52주최저가대비 / 길이 17 */
            BigDecimal w52lowprc_netchng,
            /** 52주최저일자 / 길이 8 */
            String w52low_date,
            /** 호가시간 / 길이 6 / 미국 동부 현지시각. 24 이상 가능 — 240000~275959 = 다음 날 00:00~03:59(날짜 필드는 전 거래일) */
            String quote_time,
            /** 매도1호가 / 길이 17 */
            BigDecimal best_ask1,
            /** 매수1호가 / 길이 17 */
            BigDecimal best_bid1,
            /** 매도1호가수량 / 길이 15 */
            BigDecimal best_asiz1,
            /** 매수1호가수량 / 길이 15 */
            BigDecimal best_bsiz1,
            /** 매도2호가 / 길이 17 */
            BigDecimal best_ask2,
            /** 매수2호가 / 길이 17 */
            BigDecimal best_bid2,
            /** 매도2호가수량 / 길이 15 */
            BigDecimal best_asiz2,
            /** 매수2호가수량 / 길이 15 */
            BigDecimal best_bsiz2,
            /** 매도3호가 / 길이 17 */
            BigDecimal best_ask3,
            /** 매수3호가 / 길이 17 */
            BigDecimal best_bid3,
            /** 매도3호가수량 / 길이 15 */
            BigDecimal best_asiz3,
            /** 매수3호가수량 / 길이 15 */
            BigDecimal best_bsiz3,
            /** 매도4호가 / 길이 17 */
            BigDecimal best_ask4,
            /** 매수4호가 / 길이 17 */
            BigDecimal best_bid4,
            /** 매도4호가수량 / 길이 15 */
            BigDecimal best_asiz4,
            /** 매수4호가수량 / 길이 15 */
            BigDecimal best_bsiz4,
            /** 매도5호가 / 길이 17 */
            BigDecimal best_ask5,
            /** 매수5호가 / 길이 17 */
            BigDecimal best_bid5,
            /** 매도5호가수량 / 길이 15 */
            BigDecimal best_asiz5,
            /** 매수5호가수량 / 길이 15 */
            BigDecimal best_bsiz5,
            /** 총매도잔량 / 길이 15 */
            BigDecimal asksize,
            /** 총매수잔량 / 길이 15 */
            BigDecimal bidsize,
            /** 환산가 / 길이 17 */
            BigDecimal cov_pric,
            /** 환율 / 길이 17 */
            BigDecimal currency_prc,
            /** 발행주식수 / 길이 17 */
            BigDecimal list_num,
            /** 시가총액 / 길이 17 */
            BigDecimal list_amt,
            /** 시가총액(원화) / 길이 17 */
            BigDecimal list_amt_2,
            /** 거래대금 / 길이 17 */
            BigDecimal turnover,
            /** 거래통화 / 길이 3 */
            String currency_unit,
            /** 전일종가 / 길이 17 */
            BigDecimal hst_trdprc,
            /** 자본금 / 길이 17 */
            BigDecimal capital_amt,
            /** 기준가 / 길이 17 */
            BigDecimal base_prc,
            /** EPS일자 / 길이 8 */
            String eps_date,
            /** EPS / 길이 17 */
            BigDecimal eps_prc,
            /** PER / 길이 17 */
            BigDecimal per_prc,
            /** 매매단위 / 길이 17 */
            BigDecimal trading_unit,
            /** 전일거래량 / 길이 15 */
            BigDecimal hst_acvol,
            /** 거래일자 / 길이 8 */
            String trade_date,
            /** 거래소ID / 길이 3 */
            String exch_id,
            /** 거래소명 / 길이 40 */
            String exch_name,
            /** 자산구분코드 / 길이 2 */
            String com_kind,
            /** 자산구분명 / 길이 40 */
            String com_kind_name,
            /** (PF)장구분 / 길이 1 */
            String pf_jgubun,
            /** (PF)현재가 / 길이 17 */
            BigDecimal pf_trdprc,
            /** (PF)전일대비구분 / 길이 1 */
            String pf_netchng_cls,
            /** (PF)전일대비 / 길이 17 */
            BigDecimal pf_netchng,
            /** (PF)전일대비율 / 길이 8 */
            BigDecimal pf_pctchng,
            /** 매도6호가 / 길이 17 */
            BigDecimal best_ask6,
            /** 매수6호가 / 길이 17 */
            BigDecimal best_bid6,
            /** 매도6호가수량 / 길이 15 */
            BigDecimal best_asiz6,
            /** 매수6호가수량 / 길이 15 */
            BigDecimal best_bsiz6,
            /** 매도7호가 / 길이 17 */
            BigDecimal best_ask7,
            /** 매수7호가 / 길이 17 */
            BigDecimal best_bid7,
            /** 매도7호가수량 / 길이 15 */
            BigDecimal best_asiz7,
            /** 매수7호가수량 / 길이 15 */
            BigDecimal best_bsiz7,
            /** 매도8호가 / 길이 17 */
            BigDecimal best_ask8,
            /** 매수8호가 / 길이 17 */
            BigDecimal best_bid8,
            /** 매도8호가수량 / 길이 15 */
            BigDecimal best_asiz8,
            /** 매수8호가수량 / 길이 15 */
            BigDecimal best_bsiz8,
            /** 매도9호가 / 길이 17 */
            BigDecimal best_ask9,
            /** 매수9호가 / 길이 17 */
            BigDecimal best_bid9,
            /** 매도9호가수량 / 길이 15 */
            BigDecimal best_asiz9,
            /** 매수9호가수량 / 길이 15 */
            BigDecimal best_bsiz9,
            /** 매도10호가 / 길이 17 */
            BigDecimal best_ask10,
            /** 매수10호가 / 길이 17 */
            BigDecimal best_bid10,
            /** 매도10호가수량 / 길이 15 */
            BigDecimal best_asiz10,
            /** 매수10호가수량 / 길이 15 */
            BigDecimal best_bsiz10,
            /** 현재시장구분 / 길이 1 / 0.프리마켓 1.정규장 2.애프터마켓 3.주간거래 */
            String marketperiod_cls,
            /** 정규장종가 / 길이 17 */
            BigDecimal normal_trdprc,
            /** 정규장대비구분 / 길이 1 / 2.상승 3.보합 5.하락 */
            String normal_netchng_cls,
            /** 정규장전일대비 / 길이 17 */
            BigDecimal normal_netchng,
            /** 정규장전일대비율 / 길이 8 */
            BigDecimal normal_pctchng,
            /** 정규장누적거래량 / 길이 15 */
            BigDecimal normal_acvol,
            /** 정규장시가 / 길이 17 */
            BigDecimal normal_open_prc,
            /** 정규장고가 / 길이 17 */
            BigDecimal normal_high,
            /** 정규장저가 / 길이 17 */
            BigDecimal normal_low
    ) {
    }

    /**
     * {@code /gbstock/quote/v1/executionTrend} 요청 {@code Input_0} — 해외주식 체결추이.
     *
     * <p>필수: {@code period_type} · {@code req_cnt} · {@code iem_cd}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ExecutionTrendRequest(
            /** 필수 — 기간구분 / 길이 1 / 1.시간별 2.일별 */
            String period_type,
            /** 필수 — 요청건수 / 길이 4 */
            BigDecimal req_cnt,
            /** 필수 — 종목코드 / 길이 15 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd
    ) {
    }

    /**
     * {@code /gbstock/quote/v1/executionTrend} 응답 봉투 — 해외주식 체결추이. 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record ExecutionTrendResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<ExecutionTrendOutput0> output0
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return output0 != null && !output0.isEmpty();
        }
    }

    /** {@code /gbstock/quote/v1/executionTrend} 응답 {@code Output_0} (배열 한 줄). */
    public record ExecutionTrendOutput0(
            /** 종목코드 / 길이 15 */
            String iem_cd,
            /** 체결일자 / 길이 8 / YYYYMMDD */
            String trade_date,
            /** 체결시간 / 길이 6 / HHMMSS / 미국 동부 현지시각. 24 이상 가능 — 240000~275959 = 다음 날 00:00~03:59(날짜 필드는 전 거래일) */
            String trade_time,
            /** 체결가 / 길이 17 */
            BigDecimal trdprc,
            /** 전일대비구분 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String netchng_cls,
            /** 전일대비가 / 길이 17 */
            BigDecimal netchng,
            /** 전일대비율 / 길이 8 */
            BigDecimal pctchng,
            /** 거래대금 / 길이 17 */
            BigDecimal turnover,
            /** 변동량 / 길이 15 */
            BigDecimal fill_size,
            /** 체결량 / 길이 15 */
            BigDecimal acvol,
            /** 시가 / 길이 17 */
            BigDecimal open_prc,
            /** 고가 / 길이 17 */
            BigDecimal high,
            /** 저가 / 길이 17 */
            BigDecimal low,
            /** 매도1호가 / 길이 17 */
            BigDecimal best_ask1,
            /** 매수1호가 / 길이 17 */
            BigDecimal best_bid1,
            /** 당일체결강도 / 길이 8 */
            BigDecimal cont_rate
    ) {
    }

    /**
     * {@code /gbstock/quote/v1/period} 요청 {@code Input_0} — 해외주식 기간별시세(개별종목).
     *
     * <p>필수: {@code iem_cd} · {@code end_dt} · {@code count} · {@code maxavg} · {@code gubun} · {@code xtick} · {@code today_cls} · {@code market_cls}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PeriodRequest(
            /** 필수 — 종목코드 / 길이 15 / 예시&gt; 미국주식 APPLE인 경우, AAPL */
            String iem_cd,
            /** 필수 — 검색종료일 / 길이 8 / YYYYMMDD */
            String end_dt,
            /** 필수 — 조회건수 / 길이 4 */
            String count,
            /** 필수 — 최대이평 / 길이 3 */
            String maxavg,
            /** 필수 — 조회구분 / 길이 1 / 1.틱 2.분 3.일 4.주 5.월 */
            String gubun,
            /** 필수 — 조회단위 / 길이 4 / 주기구분 일인경우 0001 분/초/틱에서는 별도 설정 가능 */
            String xtick,
            /** 필수 — 당일조회 / 길이 1 / 0.종료일조회 1.당일조회 */
            String today_cls,
            /** 필수 — 장시간구분 / 길이 1 / 0.전체 1.정규장 */
            String market_cls
    ) {
    }

    /**
     * {@code /gbstock/quote/v1/period} 응답 봉투 — 해외주식 기간별시세(개별종목). 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record PeriodResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (배열) */
            @JsonProperty("Output_0") List<PeriodOutput0> output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<PeriodOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null && !output0.isEmpty()) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /gbstock/quote/v1/period} 응답 {@code Output_0} (배열 한 줄). */
    public record PeriodOutput0(
            /** 조회날짜 / 길이 8 / YYYYMMDD */
            String date,
            /** 조회시간 / 길이 6 / HHMMSS / 미국 동부 현지시각. 24 이상 가능 — 240000~275959 = 다음 날 00:00~03:59(날짜 필드는 전 거래일) */
            String time,
            /** 종목코드 / 길이 15 */
            String iem_cd,
            /** 종목명 / 길이 40 */
            String iem_nm,
            /** 현재가 / 길이 17 */
            BigDecimal trdprc,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String netchng_cls,
            /** 대비 / 길이 17 */
            BigDecimal netchng,
            /** 대비율 / 길이 8 */
            BigDecimal pctchng,
            /** 거래량 / 길이 15 */
            BigDecimal acvol,
            /** 거래대금 / 길이 15 */
            BigDecimal turnover,
            /** 시가 / 길이 17 */
            BigDecimal open_prc,
            /** 고가 / 길이 17 */
            BigDecimal high,
            /** 저가 / 길이 17 */
            BigDecimal low,
            /** PER / 길이 11 */
            BigDecimal per,
            /** PBR / 길이 11 */
            BigDecimal pbr,
            /** EPS / 길이 14 */
            BigDecimal eps,
            /** 상장주수 / 길이 18 */
            BigDecimal list_num,
            /** 시가총액 / 길이 18 */
            BigDecimal list_amt,
            /** 전일시가 / 길이 17 */
            BigDecimal hst_open_prc,
            /** 전일고가 / 길이 17 */
            BigDecimal hst_high,
            /** 전일저가 / 길이 17 */
            BigDecimal hst_low,
            /** 전일종가 / 길이 17 */
            BigDecimal hst_trdprc,
            /** 전일거래량 / 길이 18 */
            BigDecimal hst_acvol,
            /** 전일거래량대비 / 길이 18 */
            BigDecimal hst_acvol_rate,
            /** 매도호가 / 길이 17 */
            BigDecimal best_ask,
            /** 매수호가 / 길이 17 */
            BigDecimal best_bid,
            /** 이번주시가 / 길이 17 */
            BigDecimal week_open_prc,
            /** 이번주고가 / 길이 17 */
            BigDecimal week_high,
            /** 이번주저가 / 길이 17 */
            BigDecimal week_low,
            /** 이번달시가 / 길이 17 */
            BigDecimal mon_open_prc,
            /** 이번달고가 / 길이 17 */
            BigDecimal mon_high,
            /** 이번달저가 / 길이 17 */
            BigDecimal mon_low,
            /** 장시작시간 / 길이 6 / HHMMSS */
            String market_start_time,
            /** 장마감시간 / 길이 6 / HHMMSS */
            String market_end_time,
            /** 영업일 / 길이 8 / YYYYMMDD */
            String bsop_date,
            /** 환율 / 길이 10 */
            BigDecimal fx_rate,
            /** 실시간구분 / 길이 1 */
            String trading_cls,
            /** 소수점 / 길이 1 */
            String decimal,
            /** 기준가 / 길이 17 */
            BigDecimal base_prc,
            /** 마지막틱봉갯수 / 길이 5 */
            String tick_cnt,
            /** 조회건수 / 길이 4 */
            String count,
            /** 현재시장구분 / 길이 1 */
            String marketperiod_cls,
            /** 직전정규장기준가 / 길이 17 */
            BigDecimal r_base_prc
    ) {
    }

    /** {@code /gbstock/quote/v1/period} 응답 {@code Output_1} (배열 한 줄). */
    public record PeriodOutput1(
            /** 체결일자 / 길이 8 / YYYYMMDD */
            String trade_date,
            /** 체결시간 / 길이 6 / HHmmSS / 미국 동부 현지시각. 24 이상 가능 — 240000~275959 = 다음 날 00:00~03:59(날짜 필드는 전 거래일) */
            String trade_time,
            /** 시가 / 길이 17 */
            BigDecimal open_prc,
            /** 고가 / 길이 17 */
            BigDecimal high,
            /** 저가 / 길이 17 */
            BigDecimal low,
            /** 종가 / 길이 17 */
            BigDecimal close_prc,
            /** 변동거래량 / 길이 15 */
            BigDecimal movolume,
            /** 변동거래대금 / 길이 17 */
            BigDecimal movalue,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String netchng_cls,
            /** 영업일 / 길이 8 / YYYYMMDD */
            String bsop_date
    ) {
    }

    /**
     * {@code /gbstock/quote/v1/symbolIndexFxPeriod} 요청 {@code Input_0} — 해외주식 기간별시세(지수·환율).
     *
     * <p>필수: {@code iem_cd} · {@code end_dt} · {@code array_cnt} · {@code maxavg} · {@code gubun} · {@code today_cls}. null 칸은 싣지 않는다(문서의 "선택" 칸을 비워 보낸다는 뜻).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SymbolIndexFxPeriodRequest(
            /** 필수 — SYMBOL / 길이 14 / 지수코드 */
            String iem_cd,
            /** 필수 — 검색종료일 / 길이 8 */
            String end_dt,
            /** 필수 — 조회건수 / 길이 4 */
            String array_cnt,
            /** 필수 — 최대이평 / 길이 3 */
            String maxavg,
            /** 필수 — 조회구분 / 길이 1 / 1.일 2.주 3.월 */
            String gubun,
            /** 선택 — 조회단위 / 길이 3 / 주기구분 일인경우 001 분/초/틱에서는 별도 설정 가능 */
            String xtick,
            /** 필수 — 당일조회 / 길이 1 / 1.당일만조회(분/초/틱에서 사용) 0.전체조회 */
            String today_cls,
            /** 선택 — 단위변경 / 길이 1 / Output_1에만 적용 1.거래량천단위 그외.단주 */
            String scale_change
    ) {
    }

    /**
     * {@code /gbstock/quote/v1/symbolIndexFxPeriod} 응답 봉투 — 해외주식 기간별시세(지수·환율). 블록은 데이터가 있을 때만 온다(없으면 null).
     */
    public record SymbolIndexFxPeriodResponse(
            @JsonProperty("rsp_cd") String rspCd,
            @JsonProperty("rsp_msg") String rspMsg,
            @JsonProperty("message") NamuMessage message,
            /** {@code Output_0} (객체) */
            @JsonProperty("Output_0") SymbolIndexFxPeriodOutput0 output0,
            /** {@code Output_1} (배열) */
            @JsonProperty("Output_1") List<SymbolIndexFxPeriodOutput1> output1
    ) implements NamuResponse {

        @Override
        public boolean hasPayload() {
            return (output0 != null) || (output1 != null && !output1.isEmpty());
        }
    }

    /** {@code /gbstock/quote/v1/symbolIndexFxPeriod} 응답 {@code Output_0} (객체). */
    public record SymbolIndexFxPeriodOutput0(
            /** 조회날짜 / 길이 8 / YYYYMMDD */
            String qry_date,
            /** 조회시간 / 길이 6 / HHMMSS */
            String qry_time,
            /** 해외종목타입 / 길이 1 */
            String data_code,
            /** SYMBOL / 길이 14 */
            String iem_cd,
            /** 종목명 / 길이 40 */
            String iem_nm,
            /** 현재가 / 길이 10 */
            String ovrs_prpr,
            /** 등락부호 / 길이 1 / 1or6.상한가 2or7.상승 3or0.보합 4or8.하한 5or9.하락 그외.보함+리버스(기세) */
            String prdy_vrss_sign,
            /** 대비 / 길이 10 */
            String prdy_vrss,
            /** 대비율 / 길이 10 */
            String prdy_ctrt,
            /** 거래량 / 길이 15 */
            String acml_vol,
            /** 거래대금 / 길이 18 */
            String acml_tr_pbmn,
            /** 전일종가 / 길이 10 */
            String prdy_clpr,
            /** 시가 / 길이 10 */
            String ovrs_oprc,
            /** 고가 / 길이 10 */
            String ovrs_hgpr,
            /** 저가 / 길이 10 */
            String ovrs_lwpr,
            /** 전일시가 / 길이 10 */
            String prdy_oprc,
            /** 전일고가 / 길이 10 */
            String prdy_hgpr,
            /** 전일저가 / 길이 10 */
            String prdy_lwpr,
            /** 전일종가 / 길이 10 */
            String prdy_prpr,
            /** 이번주시가 / 길이 10 */
            String tdw_ovrs_oprc,
            /** 이번주고가 / 길이 10 */
            String tdw_ovrs_hgpr,
            /** 이번주저가 / 길이 10 */
            String tdw_ovrs_lwpr,
            /** 이번달시가 / 길이 10 */
            String tdm_ovrs_oprc,
            /** 이번달고가 / 길이 10 */
            String tdm_ovrs_hgpr,
            /** 이번달저가 / 길이 10 */
            String tdm_ovrs_lwpr,
            /** 전송레코드건수 / 길이 7 */
            String send_cnt
    ) {
    }

    /** {@code /gbstock/quote/v1/symbolIndexFxPeriod} 응답 {@code Output_1} (배열 한 줄). */
    public record SymbolIndexFxPeriodOutput1(
            /** 영업일 / 길이 8 */
            String bsop_date,
            /** 시간 / 길이 6 / HHmmSS */
            String bsop_time,
            /** 시가 / 길이 10 */
            String ovrs_oprc,
            /** 고가 / 길이 10 */
            String ovrs_hgpr,
            /** 저가 / 길이 10 */
            String ovrs_lwpr,
            /** 현재가 / 길이 10 */
            String ovrs_prpr,
            /** 거래량 / 길이 12 */
            String vol
    ) {
    }
}
