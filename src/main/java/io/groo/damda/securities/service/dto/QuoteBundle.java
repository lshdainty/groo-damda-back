package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 상세 시세 + 호가. 나무는 시세와 호가가 한 응답에 오므로 같이 싣는다 — 호가 요청이 오면 파사드가 이 묶음의 호가를
 * 먼저 보고, 없을 때만 {@code getOrderbook} 을 부른다(상류 1콜 절약).
 *
 * @param orderbook 같은 응답에 호가가 없는 증권사면 null
 * @param info      같은 응답에 딸려 온 종목 정보(나무 국내 {@code currentPrice(UNT)} 의 업종 · 상장일 · 경고 등). 없으면
 *                  null. <b>응답에는 싣지 않는다</b> — 파사드가 종목 정보 캐시를 채우는 데만 쓰고, 화면에는
 *                  {@code /securities/instruments} 가 따로 낸다. 같은 상류 응답을 종목 정보 때문에 한 번 더 부르지
 *                  않으려는 것이다
 */
@Schema(name = "SecuritiesQuoteBundle")
public record QuoteBundle(QuoteDetail quote, Orderbook orderbook, @JsonIgnore InstrumentInfo info) {

    public QuoteBundle(QuoteDetail quote, Orderbook orderbook) {
        this(quote, orderbook, null);
    }

    /** 지난 값으로 낼 때 — 상세만 지난 값 표시를 달고 호가는 버린다(호가는 지나면 뜻이 없다). */
    public QuoteBundle asStale() {
        return new QuoteBundle(quote == null ? null : quote.asStale(), null, info);
    }
}
