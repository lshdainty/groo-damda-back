package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 호가 한 칸. */
@Schema(name = "SecuritiesOrderbookLevel")
public record OrderbookLevel(String price, String volume) {
}
