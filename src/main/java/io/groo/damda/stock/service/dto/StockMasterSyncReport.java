package io.groo.damda.stock.service.dto;

import java.util.List;

/**
 * 동기화 한 번({@code syncAll})의 전체 결과 — 파일별 원천 동기화와 시장별 파생. 회차 기록이 이걸 받아 적는다.
 *
 * @param files       마스터파일별 결과(17개)
 * @param derive      파생 결과. 파생이 예외로 끝났으면 null
 * @param deriveError 파생이 예외로 끝났으면 그 사유, 아니면 null
 */
public record StockMasterSyncReport(
    List<StockMasterSyncResult> files,
    StockMasterDeriveResult derive,
    String deriveError
) {
    public long failedFileCount() {
        return files.stream().filter(StockMasterSyncResult::failed).count();
    }
}
