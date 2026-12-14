package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 최근 체결 한 건. 지금 {@code TossMarketDto.Trade} 와 같은 모양이다 — 화면이 한 부품으로 그린다. */
@Schema(name = "SecuritiesTrade")
public record SecuritiesTrade(String price, String volume, String timestamp, String currency) {
}
