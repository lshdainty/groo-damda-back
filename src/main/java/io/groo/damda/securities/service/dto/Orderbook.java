package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 호가. 가격 · 잔량은 표시용 문자열. {@code asks · bids} 는 비어도 빈 목록이다. */
@Schema(name = "SecuritiesOrderbook")
public record Orderbook(String timestamp, String currency, List<OrderbookLevel> asks, List<OrderbookLevel> bids) {

    public Orderbook {
        asks = asks == null ? List.of() : List.copyOf(asks);
        bids = bids == null ? List.of() : List.copyOf(bids);
    }
}
