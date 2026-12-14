package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossMarketInfoApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * 토스증권 L1 — 시장 정보 — 환율 · 국내/해외 장 운영.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossMarketInfoApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossMarketInfoApi {

    private static final ParameterizedTypeReference<TossEnvelope<TossMarketInfoApiDto.ExchangeRateResponse>> GET_EXCHANGE_RATE =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossMarketInfoApiDto.KrMarketCalendarResponse>> GET_KR_MARKET_CALENDAR =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossMarketInfoApiDto.UsMarketCalendarResponse>> GET_US_MARKET_CALENDAR =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 환율 조회 — {@code GET /api/v1/exchange-rate} · 유량 그룹 {@code MARKET_INFO}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param baseCurrency 필수 — 기준 통화
     * @param quoteCurrency 필수 — 표시 통화 (quote currency)
     * @param dateTime 선택(null 이면 싣지 않는다) — 조회할 환율 시각. 특정 시점의 환율을 조회할 수 있습니다.
     */
    public TossMarketInfoApiDto.ExchangeRateResponse getExchangeRate(Long userRowId, String baseCurrency, String quoteCurrency, String dateTime) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_INFO, null,
            BrokerRequest.get("/api/v1/exchange-rate")
                .query("baseCurrency", baseCurrency)
                .query("quoteCurrency", quoteCurrency)
                .query("dateTime", dateTime), GET_EXCHANGE_RATE);
    }

    /**
     * 국내 장 운영 정보 조회 — {@code GET /api/v1/market-calendar/KR} · 유량 그룹 {@code MARKET_INFO}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param date 선택(null 이면 싣지 않는다) — 조회 기준일 (YYYY-MM-DD)
     */
    public TossMarketInfoApiDto.KrMarketCalendarResponse getKrMarketCalendar(Long userRowId, String date) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_INFO, null,
            BrokerRequest.get("/api/v1/market-calendar/KR")
                .query("date", date), GET_KR_MARKET_CALENDAR);
    }

    /**
     * 해외 장 운영 정보 조회 — {@code GET /api/v1/market-calendar/US} · 유량 그룹 {@code MARKET_INFO}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param date 선택(null 이면 싣지 않는다) — 조회 기준일 (YYYY-MM-DD, 미국 현지 날짜)
     */
    public TossMarketInfoApiDto.UsMarketCalendarResponse getUsMarketCalendar(Long userRowId, String date) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_INFO, null,
            BrokerRequest.get("/api/v1/market-calendar/US")
                .query("date", date), GET_US_MARKET_CALENDAR);
    }
}
