package io.groo.damda.stock.service.dto;

/**
 * 새 동기화 경로(원천 → 대사 → 마스터) 한 번의 결과.
 *
 * @param skipped        활성 원천이 하나도 없어 손대지 않았는지
 * @param inserted       새로 만든 종목 마스터 행
 * @param updated        값이 달라져 고친 행(되살림 포함)
 * @param deactivated    활성 원천이 없어 비활성으로 돌린 행
 * @param unchanged      그대로 둔 행
 * @param ignoredSources 상장으로 묶지 못한 원천 행(모르는 시장 · 이름 · 통화 없음 · 운영자가 지운 행)
 * @param failedMarkets  오류로 건너뛴 시장 수
 */
public record StockMasterDeriveResult(
    boolean skipped,
    int inserted,
    int updated,
    int deactivated,
    int unchanged,
    int ignoredSources,
    int failedMarkets
) {
    public static StockMasterDeriveResult ofSkipped() {
        return new StockMasterDeriveResult(true, 0, 0, 0, 0, 0, 0);
    }
}
