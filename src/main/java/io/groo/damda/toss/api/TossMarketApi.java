package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossMarketApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 토스증권 L1 — 시세 — 호가 · 현재가 · 체결 · 상하한가 · 캔들.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossMarketApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossMarketApi {

    private static final ParameterizedTypeReference<TossEnvelope<TossMarketApiDto.OrderbookResponse>> GET_ORDERBOOK =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<List<TossMarketApiDto.PriceResponse>>> GET_PRICES =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<List<TossMarketApiDto.Trade>>> GET_TRADES =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossMarketApiDto.PriceLimitResponse>> GET_PRICE_LIMIT =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossMarketApiDto.CandlePageResponse>> GET_CANDLES =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 호가 조회 — {@code GET /api/v1/orderbook} · 유량 그룹 {@code MARKET_DATA}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL). 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     */
    public TossMarketApiDto.OrderbookResponse getOrderbook(Long userRowId, String symbol) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_DATA, null,
            BrokerRequest.get("/api/v1/orderbook")
                .query("symbol", symbol), GET_ORDERBOOK);
    }

    /**
     * 현재가 조회 — {@code GET /api/v1/prices} · 유량 그룹 {@code MARKET_DATA}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbols 필수 — 종목 심볼. 최대 200 개를 콤마(`,`)로 구분. 예: `005930,000660` 또는 `AAPL,MSFT`. 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     */
    public List<TossMarketApiDto.PriceResponse> getPrices(Long userRowId, String symbols) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_DATA, null,
            BrokerRequest.get("/api/v1/prices")
                .query("symbols", symbols), GET_PRICES);
    }

    /**
     * 최근 체결 내역 조회 — {@code GET /api/v1/trades} · 유량 그룹 {@code MARKET_DATA}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL). 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     * @param count 선택(null 이면 싣지 않는다) — 조회 건수 (최대 50)
     */
    public List<TossMarketApiDto.Trade> getTrades(Long userRowId, String symbol, Integer count) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_DATA, null,
            BrokerRequest.get("/api/v1/trades")
                .query("symbol", symbol)
                .query("count", count), GET_TRADES);
    }

    /**
     * 상/하한가 조회 — {@code GET /api/v1/price-limits} · 유량 그룹 {@code MARKET_DATA}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL). 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     */
    public TossMarketApiDto.PriceLimitResponse getPriceLimit(Long userRowId, String symbol) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_DATA, null,
            BrokerRequest.get("/api/v1/price-limits")
                .query("symbol", symbol), GET_PRICE_LIMIT);
    }

    /**
     * 캔들 차트 조회 — {@code GET /api/v1/candles} · 유량 그룹 {@code MARKET_DATA_CHART}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL). 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     * @param interval 필수 — 봉 단위
     * @param count 선택(null 이면 싣지 않는다) — 조회 봉 수 (최대 200)
     * @param before 선택(null 이면 싣지 않는다) — 페이지네이션 상한 (inclusive, ISO 8601). 이 시각과 같거나 이전인 봉만 반환합니다. 미지정 시 가장 최신 봉부터 반환.
     * @param adjusted 선택(null 이면 싣지 않는다) — 수정주가 적용 여부. `true` 면 수정주가 적용, `false` 면 미적용.
     */
    public TossMarketApiDto.CandlePageResponse getCandles(Long userRowId, String symbol, String interval, Integer count, String before, Boolean adjusted) {
        return client.call(userRowId, TossRateLimitGroup.MARKET_DATA_CHART, null,
            BrokerRequest.get("/api/v1/candles")
                .query("symbol", symbol)
                .query("interval", interval)
                .query("count", count)
                .query("before", before)
                .query("adjusted", adjusted), GET_CANDLES);
    }
}
