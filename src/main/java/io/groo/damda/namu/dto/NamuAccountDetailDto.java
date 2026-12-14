package io.groo.damda.namu.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 나무증권 "계좌 자세히" 응답 (13b-0 · N5-나) — 계좌 자산 · 실현손익 · 권리(배당).
 *
 * <p>모든 칸은 null 허용이고 숫자는 나무가 주는 문자열 그대로다. 열 때만 불러 본인 키 호출을 줄인다.
 */
public final class NamuAccountDetailDto {

    private NamuAccountDetailDto() {
    }

    /** 계좌 자산(원화) — {@code assetStatus}. */
    @Schema(name = "NamuAssetStatus")
    public record AssetStatus(String totalAssets, String netAssets, String deposit,
                              String depositD2, String withdrawable) {
    }

    /**
     * 실현손익. 한쪽 조회가 실패하면 그쪽({@code kr*} 또는 {@code us*})만 null 이다 — 다른 쪽은 남긴다.
     * 미국 줄에는 종목 이름이 없다(문서) → 날짜별 줄.
     *
     * @param truncated 연속조회가 최대 쪽 수에서 끊겼다 — 줄 · 합계가 덜 셌을 수 있다(화면이 알려야 한다)
     */
    @Schema(name = "NamuRealizedPnl")
    public record RealizedPnl(String krTotal, List<KrPnlItem> krItems,
                              String usTotal, List<UsPnlRow> usRows, boolean truncated) {
    }

    @Schema(name = "NamuKrPnlItem")
    public record KrPnlItem(String symbol, String name, String sellQuantity, String profit, String rate) {
    }

    @Schema(name = "NamuUsPnlRow")
    public record UsPnlRow(String date, String sellQuantity, String profit, String rate) {
    }

    /** 권리 한 줄. {@code typeName} 은 예정만, {@code amount} · {@code payDate} 는 지난 것만 채워진다. */
    @Schema(name = "NamuRight")
    public record Right(String symbol, String name, String typeCode, String typeName, String baseDate,
                        String quantity, String amount, String payDate) {
    }

    /**
     * 권리 응답 — 연속조회가 최대 쪽 수에서 끊겼거나 코드로만 알리는 연속조회(00165 · 00218)였으면
     * {@code truncated=true}. 줄이 덜 보일 수 있다는 뜻이다.
     */
    @Schema(name = "NamuRights")
    public record Rights(List<Right> items, boolean truncated) {
    }
}
