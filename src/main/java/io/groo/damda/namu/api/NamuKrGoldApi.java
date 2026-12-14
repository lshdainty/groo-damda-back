package io.groo.damda.namu.api;

import io.groo.damda.namu.api.dto.NamuKrGoldApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 나무증권 L1 — 국내금현물 조회 · 시세 — 주문가능수량 · 주문체결 · 잔고 · 현재가 · 일별 투자자 · 일별추이 · 변동거래.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 경로의 마지막 마디다. 요청은 문서 필드 이름 그대로인
 * {@link NamuKrGoldApiDto} 의 {@code *Request}({@code Input_0})로 받고, 응답은 같은 곳의 {@code *Response} 원본 봉투로 돌려준다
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
public class NamuKrGoldApi {

    private final NamuHttpClient client;

    /**
     * 금현물 주문가능수량조회 — {@code POST /krgold/inquiry/v1/goldOrderableQuantity} · 연속조회(응답 헤더 {@code cts}) · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrGoldApiDto.GoldOrderableQuantityResponse> goldOrderableQuantity(
            Long userRowId,
            NamuKrGoldApiDto.GoldOrderableQuantityRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krgold/inquiry/v1/goldOrderableQuantity", input,
            NamuKrGoldApiDto.GoldOrderableQuantityResponse.class, continuation);
    }

    /**
     * 금현물 주문체결조회 — {@code POST /krgold/inquiry/v1/goldExecution} · 연속조회(응답 헤더 {@code cts}) · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrGoldApiDto.GoldExecutionResponse> goldExecution(
            Long userRowId,
            NamuKrGoldApiDto.GoldExecutionRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krgold/inquiry/v1/goldExecution", input,
            NamuKrGoldApiDto.GoldExecutionResponse.class, continuation);
    }

    /**
     * 금현물 잔고조회 — {@code POST /krgold/inquiry/v1/goldDepositAndBalance} · 연속조회(응답 헤더 {@code cts}) · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrGoldApiDto.GoldDepositAndBalanceResponse> goldDepositAndBalance(
            Long userRowId,
            NamuKrGoldApiDto.GoldDepositAndBalanceRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krgold/inquiry/v1/goldDepositAndBalance", input,
            NamuKrGoldApiDto.GoldDepositAndBalanceResponse.class, continuation);
    }

    /**
     * 금현물 현재가 — {@code POST /krgold/quote/v1/goldCurrent} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrGoldApiDto.GoldCurrentResponse goldCurrent(Long userRowId, NamuKrGoldApiDto.GoldCurrentRequest input) {
        return client.call(userRowId, "/krgold/quote/v1/goldCurrent", input,
            NamuKrGoldApiDto.GoldCurrentResponse.class);
    }

    /**
     * {@link #goldCurrent} 인데 유량 자리를 기다릴 시간을 호출부가 정한다 — 시세 묶음처럼 <b>전체 시간 예산</b>이
     * 있는 자리가 남은 예산만큼만 기다리게. 같은 API 한 건이다(문서와 1:1 은 그대로).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param maxWait   유량 자리 대기 상한. 설정값({@code app.namu.rate-limit-max-wait-ms})보다 길게 줘도 그 값을 넘지 않는다
     */
    public NamuKrGoldApiDto.GoldCurrentResponse goldCurrent(Long userRowId, NamuKrGoldApiDto.GoldCurrentRequest input,
                                                            Duration maxWait) {
        return client.call(userRowId, "/krgold/quote/v1/goldCurrent", input,
            NamuKrGoldApiDto.GoldCurrentResponse.class, maxWait);
    }

    /**
     * 금현물 일별투자매매현황 — {@code POST /krgold/quote/v1/goldDailyInvestorTrade} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrGoldApiDto.GoldDailyInvestorTradeResponse goldDailyInvestorTrade(
            Long userRowId,
            NamuKrGoldApiDto.GoldDailyInvestorTradeRequest input) {
        return client.call(userRowId, "/krgold/quote/v1/goldDailyInvestorTrade", input,
            NamuKrGoldApiDto.GoldDailyInvestorTradeResponse.class);
    }

    /**
     * 금현물 일별추이 — {@code POST /krgold/quote/v1/goldDailyTrend} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrGoldApiDto.GoldDailyTrendResponse goldDailyTrend(
            Long userRowId,
            NamuKrGoldApiDto.GoldDailyTrendRequest input) {
        return client.call(userRowId, "/krgold/quote/v1/goldDailyTrend", input,
            NamuKrGoldApiDto.GoldDailyTrendResponse.class);
    }

    /**
     * 금현물 변동거래 — {@code POST /krgold/quote/v1/goldVolatilityTrade} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     */
    public NamuKrGoldApiDto.GoldVolatilityTradeResponse goldVolatilityTrade(
            Long userRowId,
            NamuKrGoldApiDto.GoldVolatilityTradeRequest input) {
        return client.call(userRowId, "/krgold/quote/v1/goldVolatilityTrade", input,
            NamuKrGoldApiDto.GoldVolatilityTradeResponse.class);
    }
}
