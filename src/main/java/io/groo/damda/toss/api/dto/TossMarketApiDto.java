package io.groo.damda.toss.api.dto;

import java.util.List;

/**
 * 토스증권 Open API 원본 응답 — 시세(호가 · 현재가 · 체결 · 상하한가 · 캔들).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossMarketApiDto {

    private TossMarketApiDto() {
    }

    /**
     * {@code OrderbookResponse}.
     */
    public record OrderbookResponse(
            /** 데이터 시각. 데이터 미제공 시 null */
            String timestamp,
            /** 통화 코드. */
            String currency,
            /** 매도호가 목록 (낮은 가격순) */
            List<OrderbookEntry> asks,
            /** 매수호가 목록 (높은 가격순) */
            List<OrderbookEntry> bids
    ) {
    }

    /**
     * {@code OrderbookEntry}.
     */
    public record OrderbookEntry(
            /** 호가 */
            String price,
            /** 잔량 */
            String volume
    ) {
    }

    /**
     * {@code PriceResponse}.
     */
    public record PriceResponse(
            /** 종목 심볼 */
            String symbol,
            /** 데이터 시각. 체결 미발생 등으로 시각이 없을 경우 null */
            String timestamp,
            /** 현재가 */
            String lastPrice,
            /** 통화 코드. */
            String currency
    ) {
    }

    /**
     * {@code Trade}.
     */
    public record Trade(
            /** 체결가 */
            String price,
            /** 체결 수량 */
            String volume,
            /** 체결 시각 */
            String timestamp,
            /** 통화 코드. */
            String currency
    ) {
    }

    /**
     * {@code PriceLimitResponse}.
     */
    public record PriceLimitResponse(
            /** 데이터 시각 */
            String timestamp,
            /** 상한가. 미국 주식 등 가격제한이 없는 시장에서는 null */
            String upperLimitPrice,
            /** 하한가. 미국 주식 등 가격제한이 없는 시장에서는 null */
            String lowerLimitPrice,
            /** 통화 코드. */
            String currency
    ) {
    }

    /**
     * {@code CandlePageResponse}.
     */
    public record CandlePageResponse(
            /** 캔들 목록. 최신순(`timestamp` 내림차순) 정렬 — 배열 첫 요소가 가장 최근 봉, 마지막 요소가 가장 오래된 봉입니다. */
            List<Candle> candles,
            /** 다음 페이지 조회 시 `before` 쿼리 파라미터에 그대로 전달. 마지막 페이지면 null. */
            String nextBefore
    ) {
    }

    /**
     * {@code Candle}.
     */
    public record Candle(
            /** 봉 기준 시각 */
            String timestamp,
            /** 시가 */
            String openPrice,
            /** 고가 */
            String highPrice,
            /** 저가 */
            String lowPrice,
            /** 종가 */
            String closePrice,
            /** 거래량 */
            String volume,
            /** 통화 코드. */
            String currency
    ) {
    }
}
