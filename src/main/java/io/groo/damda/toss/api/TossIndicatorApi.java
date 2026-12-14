package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossIndicatorApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 토스증권 L1 — 시장 지표 — 지표 현재가 · 지표 캔들 · 지수 투자자별 매매대금.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossIndicatorApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossIndicatorApi {

    private static final ParameterizedTypeReference<TossEnvelope<List<TossIndicatorApiDto.MarketIndicatorPriceResponse>>> GET_MARKET_INDICATOR_PRICES =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossIndicatorApiDto.MarketIndicatorCandlePageResponse>> GET_MARKET_INDICATOR_CANDLES =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossIndicatorApiDto.InvestorTradingResponse>> GET_MARKET_INDICATOR_INVESTOR_TRADING =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 시장 지표 현재가 조회 — {@code GET /api/v1/market-indicators/prices} · 유량 그룹 {@code MARKET_INDICATOR}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbols 필수 — 시장 지표 심볼. 최대 200 개를 콤마(`,`)로 구분. 예: `KOSPI,KOSDAQ`. 심볼 카탈로그의 심볼만 지원한다.
     */
    public List<TossIndicatorApiDto.MarketIndicatorPriceResponse> getMarketIndicatorPrices(Long userRowId, String symbols) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_INDICATOR, null,
            BrokerRequest.get("/api/v1/market-indicators/prices")
                .query("symbols", symbols), GET_MARKET_INDICATOR_PRICES);
    }

    /**
     * 시장 지표 캔들 차트 조회 — {@code GET /api/v1/market-indicators/{symbol}/candles} · 유량 그룹 {@code MARKET_INDICATOR_CHART}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 시장 지표 심볼. 그룹 상단 Market Indicators 설명의 심볼 카탈로그 참조
     * @param interval 필수 — 봉 단위. `1m`(분봉)은 지수(`KOSPI`·`KOSDAQ`)만 지원하고, 국채(`KR_BOND_*`)는 `1d`(일봉)만 지원합니다.
     * @param count 선택(null 이면 싣지 않는다) — 조회 봉 수 (최대 200)
     * @param before 선택(null 이면 싣지 않는다) — 페이지네이션 상한 (inclusive, ISO 8601). 이 시각과 같거나 이전인 봉만 반환합니다. 미지정 시 가장 최신 봉부터 반환.
     */
    public TossIndicatorApiDto.MarketIndicatorCandlePageResponse getMarketIndicatorCandles(Long userRowId, String symbol, String interval, Integer count, String before) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_INDICATOR_CHART, null,
            BrokerRequest.get("/api/v1/market-indicators/{symbol}/candles")
                .pathVar("symbol", symbol)
                .query("interval", interval)
                .query("count", count)
                .query("before", before), GET_MARKET_INDICATOR_CANDLES);
    }

    /**
     * 투자자별 매매대금 조회 — {@code GET /api/v1/market-indicators/{symbol}/investor-trading} · 유량 그룹 {@code MARKET_INDICATOR}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 시장 지표 심볼. `KOSPI` / `KOSDAQ` 만 지원
     * @param interval 필수 — 집계 단위 — 한 기록이 집계하는 기간입니다.
     * @param count 선택(null 이면 싣지 않는다) — 조회 수 (최대 100)
     * @param until 선택(null 이면 싣지 않는다) — 조회 기준일 (inclusive, `YYYY-MM-DD`). 이 날짜까지의 데이터를 최신순으로 `count` 개 반환합니다.
     */
    public TossIndicatorApiDto.InvestorTradingResponse getMarketIndicatorInvestorTrading(Long userRowId, String symbol, String interval, Integer count, String until) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_INDICATOR, null,
            BrokerRequest.get("/api/v1/market-indicators/{symbol}/investor-trading")
                .pathVar("symbol", symbol)
                .query("interval", interval)
                .query("count", count)
                .query("until", until), GET_MARKET_INDICATOR_INVESTOR_TRADING);
    }
}
