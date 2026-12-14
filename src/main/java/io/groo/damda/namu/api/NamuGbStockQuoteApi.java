package io.groo.damda.namu.api;

import io.groo.damda.namu.api.dto.NamuGbStockQuoteApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 나무증권 L1 — 해외주식 시세 — 현재가 · 체결추이 · 기간별(개별종목 · 지수 · 환율).
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 경로의 마지막 마디다. 요청은 문서 필드 이름 그대로인
 * {@link NamuGbStockQuoteApiDto} 의 {@code *Request}({@code Input_0})로 받고, 응답은 같은 곳의 {@code *Response} 원본 봉투로 돌려준다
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
public class NamuGbStockQuoteApi {

    private final NamuHttpClient client;

    /**
     * 해외주식 현재가상세 — {@code POST /gbstock/quote/v1/current} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuGbStockQuoteApiDto.CurrentResponse current(Long userRowId, NamuGbStockQuoteApiDto.CurrentRequest input) {
        return client.call(userRowId, "/gbstock/quote/v1/current", input,
            NamuGbStockQuoteApiDto.CurrentResponse.class);
    }

    /**
     * {@link #current} 인데 유량 자리를 기다릴 시간을 호출부가 정한다 — 시세 묶음처럼 <b>전체 시간 예산</b>이
     * 있는 자리가 남은 예산만큼만 기다리게. 같은 API 한 건이다(문서와 1:1 은 그대로).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param maxWait   유량 자리 대기 상한. 설정값({@code app.namu.rate-limit-max-wait-ms})보다 길게 줘도 그 값을 넘지 않는다
     */
    public NamuGbStockQuoteApiDto.CurrentResponse current(
            Long userRowId,
            NamuGbStockQuoteApiDto.CurrentRequest input,
            Duration maxWait) {
        return client.call(userRowId, "/gbstock/quote/v1/current", input,
            NamuGbStockQuoteApiDto.CurrentResponse.class, maxWait);
    }

    /**
     * 해외주식 체결추이 — {@code POST /gbstock/quote/v1/executionTrend} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuGbStockQuoteApiDto.ExecutionTrendResponse executionTrend(
            Long userRowId,
            NamuGbStockQuoteApiDto.ExecutionTrendRequest input) {
        return client.call(userRowId, "/gbstock/quote/v1/executionTrend", input,
            NamuGbStockQuoteApiDto.ExecutionTrendResponse.class);
    }

    /**
     * 해외주식 기간별시세(개별종목) — {@code POST /gbstock/quote/v1/period} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuGbStockQuoteApiDto.PeriodResponse period(Long userRowId, NamuGbStockQuoteApiDto.PeriodRequest input) {
        return client.call(userRowId, "/gbstock/quote/v1/period", input,
            NamuGbStockQuoteApiDto.PeriodResponse.class);
    }

    /**
     * 해외주식 기간별시세(지수·환율) — {@code POST /gbstock/quote/v1/symbolIndexFxPeriod} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuGbStockQuoteApiDto.SymbolIndexFxPeriodResponse symbolIndexFxPeriod(
            Long userRowId,
            NamuGbStockQuoteApiDto.SymbolIndexFxPeriodRequest input) {
        return client.call(userRowId, "/gbstock/quote/v1/symbolIndexFxPeriod", input,
            NamuGbStockQuoteApiDto.SymbolIndexFxPeriodResponse.class);
    }
}
