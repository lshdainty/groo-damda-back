package io.groo.damda.stock.service.dto;

import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.SourceMatchStatus;

import java.util.Map;

/**
 * 마스터파일 1개의 원천({@code stock_master_source}) 동기화 결과.
 *
 * @param file        동기화 대상 파일
 * @param failed      빈 파일이라 손대지 않았는지
 * @param inserted    새로 넣은 행
 * @param updated     값 · 대사 결과가 달라져 고친 행(되살림 포함)
 * @param deactivated 오늘 파일에 없어 비활성으로 돌린 행
 * @param unchanged   그대로 둔 행
 * @param statuses    오늘 파일 행의 대사 상태별 건수
 */
public record StockMasterSourceSyncResult(
    MasterFile file,
    boolean failed,
    int inserted,
    int updated,
    int deactivated,
    int unchanged,
    Map<SourceMatchStatus, Integer> statuses
) {
    public static StockMasterSourceSyncResult failed(MasterFile file) {
        return new StockMasterSourceSyncResult(file, true, 0, 0, 0, 0, Map.of());
    }

    public boolean hasChanges() {
        return inserted > 0 || updated > 0 || deactivated > 0;
    }
}
