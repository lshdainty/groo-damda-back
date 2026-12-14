package io.groo.damda.securities.service.dto;

import java.util.List;

/** 호가(4b). 가격 · 잔량은 표시용 문자열. {@code asks · bids} 는 비어도 빈 목록이다. */
public record Orderbook(String timestamp, String currency, List<OrderbookLevel> asks, List<OrderbookLevel> bids) {

    public Orderbook {
        asks = asks == null ? List.of() : List.copyOf(asks);
        bids = bids == null ? List.of() : List.copyOf(bids);
    }
}
