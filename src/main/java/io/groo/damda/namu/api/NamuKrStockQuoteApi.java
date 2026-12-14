package io.groo.damda.namu.api;

import io.groo.damda.namu.api.dto.NamuKrStockQuoteApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 나무증권 L1 — 국내주식 시세 — 현재가 · 체결 · 일자별 · 투자자 · 기간별 · 시간외 · ETF.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 경로의 마지막 마디다. 요청은 문서 필드 이름 그대로인
 * {@link NamuKrStockQuoteApiDto} 의 {@code *Request}({@code Input_0})로 받고, 응답은 같은 곳의 {@code *Response} 원본 봉투로 돌려준다
 * (가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 *
 * <p>유량은 그룹이 없다 — 나무 한도는 AppKey(= 담다 사용자 한 명) 기준 <b>전 API 합산</b>이라
 * {@link NamuHttpClient} 의 조절기 하나를 모두 같이 지난다.
 *
 * <p>연속조회 API 는 한 쪽과 응답 헤더의 표({@code cts} · {@code cts_flag})를 {@link NamuHttpClient.NamuPage} 로 그대로
 * 돌려준다. 끝까지 모으려면 호출부가 {@code ContinuationPager} 로 감싼다(응답코드로만 끝을 알리는 API 판정도 거기 있다).
 */
@Component
@RequiredArgsConstructor
public class NamuKrStockQuoteApi {

    private final NamuHttpClient client;

    /**
     * 주식현재가 시세 — {@code POST /krstock/quote/v1/currentPrice} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.CurrentPriceResponse currentPrice(
            Long userRowId,
            NamuKrStockQuoteApiDto.CurrentPriceRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/currentPrice", input,
            NamuKrStockQuoteApiDto.CurrentPriceResponse.class);
    }

    /**
     * {@link #currentPrice} 인데 유량 자리를 기다릴 시간을 호출부가 정한다 — 시세 묶음처럼 <b>전체 시간 예산</b>이
     * 있는 자리가 남은 예산만큼만 기다리게. 같은 API 한 건이다(문서와 1:1 은 그대로).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param maxWait   유량 자리 대기 상한. 설정값({@code app.namu.rate-limit-max-wait-ms})보다 길게 줘도 그 값을 넘지 않는다
     */
    public NamuKrStockQuoteApiDto.CurrentPriceResponse currentPrice(
            Long userRowId,
            NamuKrStockQuoteApiDto.CurrentPriceRequest input,
            Duration maxWait) {
        return client.call(userRowId, "/krstock/quote/v1/currentPrice", input,
            NamuKrStockQuoteApiDto.CurrentPriceResponse.class, maxWait);
    }

    /**
     * 주식현재가 당일시간대별체결 — {@code POST /krstock/quote/v1/currentExecution} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.CurrentExecutionResponse currentExecution(
            Long userRowId,
            NamuKrStockQuoteApiDto.CurrentExecutionRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/currentExecution", input,
            NamuKrStockQuoteApiDto.CurrentExecutionResponse.class);
    }

    /**
     * 주식현재가 일자별 — {@code POST /krstock/quote/v1/currentDaily} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.CurrentDailyResponse currentDaily(
            Long userRowId,
            NamuKrStockQuoteApiDto.CurrentDailyRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/currentDaily", input,
            NamuKrStockQuoteApiDto.CurrentDailyResponse.class);
    }

    /**
     * 주식현재가 투자자 — {@code POST /krstock/quote/v1/currentInvestor} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.CurrentInvestorResponse currentInvestor(
            Long userRowId,
            NamuKrStockQuoteApiDto.CurrentInvestorRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/currentInvestor", input,
            NamuKrStockQuoteApiDto.CurrentInvestorResponse.class);
    }

    /**
     * 국내주식기간별시세(일/주/월/년) — {@code POST /krstock/quote/v1/period} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.PeriodResponse period(Long userRowId, NamuKrStockQuoteApiDto.PeriodRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/period", input,
            NamuKrStockQuoteApiDto.PeriodResponse.class);
    }

    /**
     * 국내주식 시간외현재가 — {@code POST /krstock/quote/v1/afterHoursCurrent} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.AfterHoursCurrentResponse afterHoursCurrent(
            Long userRowId,
            NamuKrStockQuoteApiDto.AfterHoursCurrentRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/afterHoursCurrent", input,
            NamuKrStockQuoteApiDto.AfterHoursCurrentResponse.class);
    }

    /**
     * 주식현재가 시간외일자별주가 — {@code POST /krstock/quote/v1/currentAfterHoursDaily} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.CurrentAfterHoursDailyResponse currentAfterHoursDaily(
            Long userRowId,
            NamuKrStockQuoteApiDto.CurrentAfterHoursDailyRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/currentAfterHoursDaily", input,
            NamuKrStockQuoteApiDto.CurrentAfterHoursDailyResponse.class);
    }

    /**
     * 주식현재가 시간외시간별체결 — {@code POST /krstock/quote/v1/currentAfterHoursExecution} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.CurrentAfterHoursExecutionResponse currentAfterHoursExecution(
            Long userRowId,
            NamuKrStockQuoteApiDto.CurrentAfterHoursExecutionRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/currentAfterHoursExecution", input,
            NamuKrStockQuoteApiDto.CurrentAfterHoursExecutionResponse.class);
    }

    /**
     * 주식현재가 시간외시간별예상 — {@code POST /krstock/quote/v1/afterHoursExpected} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.AfterHoursExpectedResponse afterHoursExpected(
            Long userRowId,
            NamuKrStockQuoteApiDto.AfterHoursExpectedRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/afterHoursExpected", input,
            NamuKrStockQuoteApiDto.AfterHoursExpectedResponse.class);
    }

    /**
     * ETF/ETN 현재가 — {@code POST /krstock/quote/v1/etfCurrent} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.EtfCurrentResponse etfCurrent(
            Long userRowId,
            NamuKrStockQuoteApiDto.EtfCurrentRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/etfCurrent", input,
            NamuKrStockQuoteApiDto.EtfCurrentResponse.class);
    }

    /**
     * ETF 구성종목시세 — {@code POST /krstock/quote/v1/etfComponents} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrStockQuoteApiDto.EtfComponentsResponse etfComponents(
            Long userRowId,
            NamuKrStockQuoteApiDto.EtfComponentsRequest input) {
        return client.call(userRowId, "/krstock/quote/v1/etfComponents", input,
            NamuKrStockQuoteApiDto.EtfComponentsResponse.class);
    }
}
