package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.SecuritiesBroker;

import java.util.List;

/**
 * 계좌 보유 전체. 나무는 원화 · 달러 잔고가 따로라 서버가 두 콜을 합친다.
 *
 * @param byCurrency 통화별 요약
 * @param totalKrw   원화 환산 합계. 환율이 없으면 null
 */
@Schema(name = "SecuritiesHoldingsOverview")
public record HoldingsOverview(
        SecuritiesBroker broker,
        String accountId,
        List<Holding> items,
        List<HoldingSummary> byCurrency,
        HoldingSummary totalKrw,
        String asOf
) {

    public HoldingsOverview {
        items = items == null ? List.of() : List.copyOf(items);
        byCurrency = byCurrency == null ? List.of() : List.copyOf(byCurrency);
    }
}
