package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 기간 실현손익. 수치는 표시용 문자열, 수익률은 % 문자열.
 *
 * @param truncated 연속조회 상한에 걸려 덜 읽었다
 */
@Schema(name = "SecuritiesRealizedPnl")
public record RealizedPnl(String from, String to, List<Total> totals, List<Item> items, boolean truncated) {

    public RealizedPnl {
        totals = totals == null ? List.of() : List.copyOf(totals);
        items = items == null ? List.of() : List.copyOf(items);
    }

    /** 통화 하나의 합계. */
    @Schema(name = "SecuritiesRealizedPnlTotal")
    public record Total(String currency, String profit, String rate) {
    }

    /** 실현 한 줄. */
    @Schema(name = "SecuritiesRealizedPnlItem")
    public record Item(String date, String symbol, String name, String currency, String sellQuantity,
                       String profit, String rate) {
    }
}
