package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.type.StockMasterSyncRunStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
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

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 종목 마스터 동기화 회차 — 한 번 돌 때마다 1행. 지금까지 결과가 로그에만 남아 관리자 화면이 이력을 읽을 곳이 없었다.
 *
 * <p>DB 의 {@code running_slot} 생성 칸({@code status = 'RUNNING'} 이면 'X', 아니면 NULL)에 유니크 키가 걸려
 * RUNNING 행은 DB 하나에 하나만 있을 수 있다 — 서버가 여러 대여도 동기화가 겹치지 않게 하는 자리 잡기다.
 * 그 칸은 DB 가 계산하므로 매핑하지 않는다(스키마 검사는 매핑 → DB 방향만 본다).
 *
 * <p>로그성 테이블이라 낙관적 락 {@code version} 이 없다. 시각은 전부 [UTC].
 */
@Entity
@Table(name = "stock_master_sync_run")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMasterSyncRun extends AuditingFieldsWithIp {

    /** {@code error_message} 칸 길이. 넘치는 사유는 잘라 적는다. */
    public static final int ERROR_MESSAGE_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 10)
    private StockMasterSyncTrigger triggerType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private StockMasterSyncRunStatus status;

    /** 시작 시각 [UTC]. */
    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    /** 끝난 시각 [UTC]. 도는 중이면 null. */
    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    /** 파생이 읽은 활성 원천 행 수(로그의 "원천"). */
    @Column(name = "source_row_count")
    private Integer sourceRowCount;

    @Column(name = "inserted_count")
    private Integer insertedCount;

    @Column(name = "updated_count")
    private Integer updatedCount;

    @Column(name = "deactivated_count")
    private Integer deactivatedCount;

    @Column(name = "unchanged_count")
    private Integer unchangedCount;

    /** 상장으로 묶지 못한 원천 행 수(로그의 "묶지못한원천"). */
    @Column(name = "unmatched_source_count")
    private Integer unmatchedSourceCount;

    @Column(name = "failed_file_count")
    private Integer failedFileCount;

    @Column(name = "failed_market_count")
    private Integer failedMarketCount;

    /** 기준을 넘었거나 상장 목록이 비어 반영하지 않고 보류한 시장 수. 파생을 안 했으면 null. */
    @Column(name = "held_market_count")
    private Integer heldMarketCount;

    @Column(name = "error_message", length = ERROR_MESSAGE_LENGTH)
    private String errorMessage;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    /** 도는 중인 회차 — 이 행이 들어가는 순간 자리를 잡는다. */
    public static StockMasterSyncRun start(StockMasterSyncTrigger trigger, LocalDateTime now) {
        StockMasterSyncRun run = new StockMasterSyncRun();
        run.triggerType = trigger;
        run.status = StockMasterSyncRunStatus.RUNNING;
        run.startedAt = now;
        run.isDeleted = YNType.N;
        return run;
    }

    /** 자리를 못 잡아 돌지 않은 회차 — 시작과 동시에 끝난다. */
    public static StockMasterSyncRun skipped(StockMasterSyncTrigger trigger, LocalDateTime now, String reason) {
        StockMasterSyncRun run = start(trigger, now);
        run.status = StockMasterSyncRunStatus.SKIPPED;
        run.finishedAt = now;
        run.durationMs = 0L;
        run.errorMessage = truncate(reason);
        return run;
    }

    /** 끝난 회차의 결과와 합계를 적는다. 합계를 모르면(파생 실패 등) null 로 둔다. */
    public void finish(StockMasterSyncRunStatus status, LocalDateTime now, Totals totals, String errorMessage) {
        this.status = status;
        this.finishedAt = now;
        this.durationMs = Duration.between(startedAt, now).toMillis();
        this.sourceRowCount = totals.sourceRowCount();
        this.insertedCount = totals.insertedCount();
        this.updatedCount = totals.updatedCount();
        this.deactivatedCount = totals.deactivatedCount();
        this.unchangedCount = totals.unchangedCount();
        this.unmatchedSourceCount = totals.unmatchedSourceCount();
        this.failedFileCount = totals.failedFileCount();
        this.failedMarketCount = totals.failedMarketCount();
        this.heldMarketCount = totals.heldMarketCount();
        this.errorMessage = truncate(errorMessage);
    }

    /** RUNNING 인 채로 남은 회차를 닫는다 — 프로세스가 도중에 죽어 끝을 못 적은 경우. 실제 소요 시간은 몰라 비워 둔다. */
    public void abandon(LocalDateTime now, String reason) {
        this.status = StockMasterSyncRunStatus.ABANDONED;
        this.finishedAt = now;
        this.errorMessage = truncate(reason);
    }

    public static String truncate(String message) {
        if (message == null || message.length() <= ERROR_MESSAGE_LENGTH) {
            return message;
        }
        return message.substring(0, ERROR_MESSAGE_LENGTH);
    }

    /** 회차 합계 — 파생 합계(추가 · 수정 · 비활성 · 그대로 · 묶지못한원천)와 실패 파일 · 실패 시장 · 보류 시장 수. */
    public record Totals(Integer sourceRowCount, Integer insertedCount, Integer updatedCount,
                         Integer deactivatedCount, Integer unchangedCount, Integer unmatchedSourceCount,
                         Integer failedFileCount, Integer failedMarketCount, Integer heldMarketCount) {
    }
}
