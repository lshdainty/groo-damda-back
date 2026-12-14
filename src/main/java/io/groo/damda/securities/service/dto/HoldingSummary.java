package io.groo.damda.securities.service.dto;

/** 통화 하나의 보유 요약(4b). 수익률은 % 문자열. */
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
