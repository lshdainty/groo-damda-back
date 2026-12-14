package io.groo.damda.securities.service.dto;

/**
 * 상세 시세 + 호가(4b). 나무는 시세와 호가가 한 응답에 오므로 같이 싣는다 — 호가 요청이 오면 L2 가 이 묶음의 호가를
 * 먼저 보고, 없을 때만 {@code getOrderbook} 을 부른다(상류 1콜 절약).
 *
 * @param orderbook 같은 응답에 호가가 없는 증권사면 null
 */
public record QuoteBundle(QuoteDetail quote, Orderbook orderbook) {
}
