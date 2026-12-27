package io.groo.damda.stock.service.dto;

import io.groo.damda.stock.client.dto.FetchedMasterFile;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMasterSyncFileStatus;

/**
 * 마스터파일 1개의 동기화 결과. 회차 기록({@code stock_master_sync_file_result})이 이 값을 그대로 옮긴다.
 *
 * @param file           동기화 대상 파일
 * @param status         결과 — {@code OK} 가 아니면 해당 파일을 통째로 건너뛰었다(기존 원천 유지)
 * @param inserted       새로 적재한 원천 행 수
 * @param updated        파일 값이 달라져 갱신한 원천 행 수 (재활성 포함)
 * @param deactivated    파일에서 사라져 비활성 처리한 원천 행 수
 * @param unchanged      변경 없이 넘어간 건수
 * @param recordCount    파싱한 원천 레코드 수(중복 제거 뒤). 받기 · 파싱 전에 실패하면 null
 * @param brokenCount    파서가 못 읽어 건너뛴 행. 받기 · 파싱 전에 실패하면 null
 * @param duplicateCount 원천 키가 겹쳐 버린 행. 받기 · 파싱 전에 실패하면 null
 * @param fileBytes      받은 본문 크기. 받기 · 파싱 전에 실패하면 null
 * @param durationMs     이 파일의 받기 ~ 원천 동기화 소요 시간
 * @param errorMessage   실패 사유. 성공이면 null
 */
public record StockMasterSyncResult(
    MasterFile file,
    StockMasterSyncFileStatus status,
    int inserted,
    int updated,
    int deactivated,
    int unchanged,
    Integer recordCount,
    Integer brokenCount,
    Integer duplicateCount,
    Long fileBytes,
    long durationMs,
    String errorMessage
) {
    public static StockMasterSyncResult ok(FetchedMasterFile fetched, StockMasterSourceSyncResult source,
                                           long durationMs) {
        return new StockMasterSyncResult(source.file(), StockMasterSyncFileStatus.OK, source.inserted(),
            source.updated(), source.deactivated(), source.unchanged(), fetched.records().size(),
            fetched.brokenCount(), fetched.duplicateCount(), fetched.fileBytes(), durationMs, null);
    }

    /** @param fetched 받기 · 파싱까지 됐으면 그 결과(건수 · 크기를 남긴다), 아니면 null */
    public static StockMasterSyncResult failed(MasterFile file, StockMasterSyncFileStatus status,
                                               FetchedMasterFile fetched, long durationMs, String errorMessage) {
        return new StockMasterSyncResult(file, status, 0, 0, 0, 0,
            fetched == null ? null : fetched.records().size(),
            fetched == null ? null : fetched.brokenCount(),
            fetched == null ? null : fetched.duplicateCount(),
            fetched == null ? null : fetched.fileBytes(),
            durationMs, errorMessage);
    }

    /** 다운로드·파싱·DB 오류 · 빈 파일 · 구조 개정으로 해당 파일을 통째로 건너뛰었는지. */
    public boolean failed() {
        return status != StockMasterSyncFileStatus.OK;
    }

    /** 실제로 DB 를 건드렸는지. 변경이 있을 때만 로그를 남겨 매일 도는 동기화의 소음을 줄인다. */
    public boolean hasChanges() {
        return inserted > 0 || updated > 0 || deactivated > 0;
    }
}
