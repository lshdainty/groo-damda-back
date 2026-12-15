package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.SecuritiesMarketState;

/**
 * 종목 상세 시세. 표시용 칸이라 수치는 문자열(toPlainString)이다 — 증권사마다 자릿수가 달라 숫자로 바꾸면 뒤
 * 0 이 잘린다. 칸은 모두 null 허용이고 {@code symbol · currency · asOf · stale} 만 늘 찬다.
 */
@Schema(name = "SecuritiesQuoteDetail")
public record QuoteDetail(
        String symbol,
        String marketCode,
        /** stock_master 거래소 — 미국은 NASDAQ · NYSE …, 그 밖은 시장코드와 같은 값. 모르면 null. */
        String exchangeCode,
        String name,
        String currency,
        String price,
        String previousClose,
        String open,
        String high,
        String low,
        String volume,
        String upperLimit,
        String lowerLimit,
        SecuritiesMarketState marketState,
        String asOf,
        boolean stale
) {

    public QuoteDetail asStale() {
        return new QuoteDetail(symbol, marketCode, exchangeCode, name, currency, price, previousClose, open, high, low, volume,
            upperLimit, lowerLimit, marketState, asOf, true);
    }
}
