package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 투자 경고 이름표 하나 — 지금 {@code TossStockDto.StockWarning} 과 같은 칸이다. */
@Schema(name = "SecuritiesInstrumentWarning")
public record InstrumentWarning(String warningType, String exchange, String startDate, String endDate) {
}
