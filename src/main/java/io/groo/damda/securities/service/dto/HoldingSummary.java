package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 통화 하나의 보유 요약. 수익률은 % 문자열. */
@Schema(name = "SecuritiesHoldingSummary")
public record HoldingSummary(
        String currency,
        String purchaseAmount,
        String evalAmount,
        String profitLoss,
        String profitRate,
        String dailyProfitLoss,
        String dailyProfitRate,
        int count
) {
}
