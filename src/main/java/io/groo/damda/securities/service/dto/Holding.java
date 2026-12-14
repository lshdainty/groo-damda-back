package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.InstrumentKind;

/**
 * 보유 한 종목. 수치는 표시용 문자열, 수익률은 % 문자열이다.
 */
@Schema(name = "SecuritiesHolding")
public record Holding(
        String symbol,
        String marketCode,
        String name,
        InstrumentKind holdingType,
        String currency,
        String quantity,
        String sellableQuantity,
        String avgPrice,
        String currentPrice,
        String purchaseAmount,
        String evalAmount,
        String profitLoss,
        String profitRate,
        String dailyProfitLoss,
        String dailyProfitRate,
        String commission,
        String tax
) {
}
