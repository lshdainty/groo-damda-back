package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncHoldCloseReason;
import io.groo.damda.stock.type.StockMasterSyncHoldReason;
import io.groo.damda.stock.type.StockMasterSyncHoldStatus;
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

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.stream.Collectors;

/**
 * 종목 마스터 동기화 보류 — 정기 회차가 시장 하나의 계획(추가 · 비활성)이 기준을 넘었거나 상장 목록이 비어
 * 반영하지 않고 멈춘 것 1건.
 *
 * <p>DB 의 {@code open_slot} 생성 칸({@code status = 'OPEN'} 이면 market_code, 아니면 NULL)에 유니크 키가 걸려
 * 시장당 열린 보류는 하나뿐이다. 그 칸은 DB 가 계산하므로 매핑하지 않는다(스키마 검사는 매핑 → DB 방향만 본다).
 *
 * <p>로그성 테이블이라 낙관적 락 {@code version} 이 없다. 시각은 전부 [UTC].
 */
@Entity
@Table(name = "stock_master_sync_hold")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMasterSyncHold extends AuditingFieldsWithIp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    /** 보류를 연 회차. */
    @Column(name = "run_row_id", nullable = false)
    private Long runRowId;

    /** 같은 계획을 마지막으로 다시 본 회차. 열 때는 {@code runRowId} 와 같다. */
    @Column(name = "last_run_row_id", nullable = false)
    private Long lastRunRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "market_code", nullable = false, length = 10)
    private StockMarket marketCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private StockMasterSyncHoldStatus status;

    /** 보류 사유 쉼표 목록({@link StockMasterSyncHoldReason}). */
    @Column(name = "reasons", nullable = false, length = 100)
    private String reasons;

    @Column(name = "active_before", nullable = false)
    private Integer activeBefore;

    @Column(name = "inserted_count", nullable = false)
    private Integer insertedCount;

    @Column(name = "updated_count", nullable = false)
    private Integer updatedCount;

    @Column(name = "deactivated_count", nullable = false)
    private Integer deactivatedCount;

    /** 비활성 대상 종목을 가리키는 보유(asset_holding, 삭제 아님) 행 수. */
    @Column(name = "holding_count", nullable = false)
    private Integer holdingCount;

    @Column(name = "insert_limit", nullable = false)
    private Integer insertLimit;

    @Column(name = "deactivate_limit", nullable = false)
    private Integer deactivateLimit;

    /** 그 회차 전체 비활성 합(보류 전 계획 기준). 상장 목록이 빈 시장은 넣지 않는다 — 빈 시장의 보류면 자기 비활성 수도 빠져 있다. */
    @Column(name = "run_deactivated_total", nullable = false)
    private Integer runDeactivatedTotal;

    @Column(name = "run_deactivate_limit", nullable = false)
    private Integer runDeactivateLimit;

    /** 계획 지문 — SHA-256 hex 64자. */
    @Column(name = "plan_hash", nullable = false, length = 64)
    private String planHash;

    /** 연 시각 [UTC]. */
    @Column(name = "opened_at", nullable = false)
    private LocalDateTime openedAt;

    /** 닫은 시각 [UTC]. OPEN 이면 null. */
    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "close_reason", length = 20)
    private StockMasterSyncHoldCloseReason closeReason;

    /** 닫은 관리자 요청. 요청 없이 닫혔으면 null. */
    @Column(name = "close_request_row_id")
    private Long closeRequestRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    /** 보류 숫자 — 보류한 계획의 건수와 그 회차의 기준. */
    public record Figures(int activeBefore, int inserted, int updated, int deactivated, int holdingCount,
                          int insertLimit, int deactivateLimit, int runDeactivatedTotal, int runDeactivateLimit) {
    }

    /** 새 보류를 연다 — 연 회차가 곧 마지막으로 본 회차다. */
    public static StockMasterSyncHold open(Long runRowId, StockMarket market, Collection<StockMasterSyncHoldReason> reasons,
                                           Figures figures, String planHash, LocalDateTime now) {
        StockMasterSyncHold hold = new StockMasterSyncHold();
        hold.runRowId = runRowId;
        hold.lastRunRowId = runRowId;
        hold.marketCode = market;
        hold.status = StockMasterSyncHoldStatus.OPEN;
        hold.reasons = reasons.stream().map(Enum::name).collect(Collectors.joining(","));
        hold.activeBefore = figures.activeBefore();
        hold.insertedCount = figures.inserted();
        hold.updatedCount = figures.updated();
        hold.deactivatedCount = figures.deactivated();
        hold.holdingCount = figures.holdingCount();
        hold.insertLimit = figures.insertLimit();
        hold.deactivateLimit = figures.deactivateLimit();
        hold.runDeactivatedTotal = figures.runDeactivatedTotal();
        hold.runDeactivateLimit = figures.runDeactivateLimit();
        hold.planHash = planHash;
        hold.openedAt = now;
        hold.isDeleted = YNType.N;
        return hold;
    }

    public boolean isOpen() {
        return status == StockMasterSyncHoldStatus.OPEN;
    }

    /** 같은 계획을 다시 본 회차를 적는다 — 보류는 그대로다. */
    public void seenAgain(Long runRowId) {
        this.lastRunRowId = runRowId;
    }

    /** 관리자 승인으로 반영했다. */
    public void approve(Long requestRowId, LocalDateTime now) {
        close(StockMasterSyncHoldStatus.APPROVED, StockMasterSyncHoldCloseReason.APPROVED, requestRowId, now);
    }

    /** 관리자가 버렸다. */
    public void discard(Long requestRowId, LocalDateTime now) {
        close(StockMasterSyncHoldStatus.DISCARDED, StockMasterSyncHoldCloseReason.DISCARDED, requestRowId, now);
    }

    /** 저절로 닫힌다 — 계획이 바뀌었거나({@code PLAN_CHANGED}) 기준 안으로 들어와 반영됐다({@code AUTO_APPLIED}). */
    public void expire(StockMasterSyncHoldCloseReason reason, Long requestRowId, LocalDateTime now) {
        close(StockMasterSyncHoldStatus.EXPIRED, reason, requestRowId, now);
    }

    private void close(StockMasterSyncHoldStatus status, StockMasterSyncHoldCloseReason reason, Long requestRowId,
                       LocalDateTime now) {
        this.status = status;
        this.closeReason = reason;
        this.closeRequestRowId = requestRowId;
        this.closedAt = now;
    }
}
