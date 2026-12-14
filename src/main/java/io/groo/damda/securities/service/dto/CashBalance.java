package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.SecuritiesBroker;

/**
 * 예수금. 증권사마다 주는 칸이 달라 못 주는 칸은 null 이다(토스는 {@code orderable} 만, 나무 달러는
 * {@code orderable} 이 없다).
 */
@Schema(name = "SecuritiesCashBalance")
public record CashBalance(
        SecuritiesBroker broker,
        String accountId,
        String currency,
        String deposit,
        String depositD2,
        String orderable,
        String withdrawable,
        String asOf
) {
}
