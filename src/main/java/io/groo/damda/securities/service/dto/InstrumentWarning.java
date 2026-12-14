package io.groo.damda.securities.service.dto;

/** 투자 경고 이름표 하나(4b) — 지금 {@code TossStockDto.StockWarning} 과 같은 칸이다. */
public record InstrumentWarning(String warningType, String exchange, String startDate, String endDate) {
}
