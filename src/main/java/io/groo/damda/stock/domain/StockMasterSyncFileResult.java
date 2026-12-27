package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMasterSyncFileStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 동기화 회차 × 마스터파일 결과 — 회차마다 17행. 받은 크기 · 파싱 건수 · 원천({@code stock_master_source}) 변경을 남긴다.
 *
 * <p>추가 · 수정 · 비활성은 원천 테이블 기준이다(종목 마스터 변경은 시장 결과에 있다). 파일을 반영하지 못했으면 null.
 */
@Entity
@Table(name = "stock_master_sync_file_result")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMasterSyncFileResult extends AuditingFieldsWithIp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "run_row_id", nullable = false)
    private Long runRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "master_file", nullable = false, length = 20)
    private MasterFile masterFile;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private StockMasterSyncFileStatus status;

    @Column(name = "record_count")
    private Integer recordCount;

    @Column(name = "broken_count")
    private Integer brokenCount;

    @Column(name = "duplicate_count")
    private Integer duplicateCount;

    @Column(name = "inserted_count")
    private Integer insertedCount;

    @Column(name = "updated_count")
    private Integer updatedCount;

    @Column(name = "deactivated_count")
    private Integer deactivatedCount;

    @Column(name = "file_bytes")
    private Long fileBytes;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "error_message", length = StockMasterSyncRun.ERROR_MESSAGE_LENGTH)
    private String errorMessage;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    public static StockMasterSyncFileResult of(Long runRowId, MasterFile masterFile, StockMasterSyncFileStatus status,
                                               Counts counts, Long fileBytes, Long durationMs, String errorMessage) {
        StockMasterSyncFileResult row = new StockMasterSyncFileResult();
        row.runRowId = runRowId;
        row.masterFile = masterFile;
        row.status = status;
        row.recordCount = counts.recordCount();
        row.brokenCount = counts.brokenCount();
        row.duplicateCount = counts.duplicateCount();
        row.insertedCount = counts.insertedCount();
        row.updatedCount = counts.updatedCount();
        row.deactivatedCount = counts.deactivatedCount();
        row.fileBytes = fileBytes;
        row.durationMs = durationMs;
        row.errorMessage = StockMasterSyncRun.truncate(errorMessage);
        row.isDeleted = YNType.N;
        return row;
    }

    /** 파싱 건수(레코드 · 깨진 행 · 중복)와 원천 변경(추가 · 수정 · 비활성). */
    public record Counts(Integer recordCount, Integer brokenCount, Integer duplicateCount,
                         Integer insertedCount, Integer updatedCount, Integer deactivatedCount) {
    }
}
