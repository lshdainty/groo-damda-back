package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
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
 * 동기화 회차 × 시장 파생 결과 — 파생이 살핀 시장마다 1행(변경 없는 시장 포함). 종목 마스터 기준의 추가 · 수정 · 비활성이다.
 *
 * <p>반영하지 않은 시장(상장 목록이 비었거나 오류 · 보류)은 건수가 null 이다. 보류한 시장은 {@code holdRowId} 가 보류를 가리킨다.
 */
@Entity
@Table(name = "stock_master_sync_market_result")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMasterSyncMarketResult extends AuditingFieldsWithIp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "run_row_id", nullable = false)
    private Long runRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "market_code", nullable = false, length = 10)
    private StockMarket marketCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private StockMasterSyncMarketStatus status;

    /** 보류 행 아이디 — HELD 일 때만. */
    @Column(name = "hold_row_id")
    private Long holdRowId;

    /** 반영 전 그 시장의 활성 종목 마스터 행 수. */
    @Column(name = "active_before")
    private Integer activeBefore;

    @Column(name = "inserted_count")
    private Integer insertedCount;

    @Column(name = "updated_count")
    private Integer updatedCount;

    @Column(name = "deactivated_count")
    private Integer deactivatedCount;

    /** 대사 결과를 고쳐 적은 원천 행 수(로그의 "원천대사갱신"). */
    @Column(name = "rematched_count")
    private Integer rematchedCount;

    @Column(name = "error_message", length = StockMasterSyncRun.ERROR_MESSAGE_LENGTH)
    private String errorMessage;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    public static StockMasterSyncMarketResult of(Long runRowId, StockMarket market, StockMasterSyncMarketStatus status,
                                                 Long holdRowId, Counts counts, String errorMessage) {
        StockMasterSyncMarketResult row = new StockMasterSyncMarketResult();
        row.runRowId = runRowId;
        row.marketCode = market;
        row.status = status;
        row.holdRowId = holdRowId;
        row.activeBefore = counts.activeBefore();
        row.insertedCount = counts.insertedCount();
        row.updatedCount = counts.updatedCount();
        row.deactivatedCount = counts.deactivatedCount();
        row.rematchedCount = counts.rematchedCount();
        row.errorMessage = StockMasterSyncRun.truncate(errorMessage);
        row.isDeleted = YNType.N;
        return row;
    }

    /** 반영 전 활성 행 수와 추가 · 수정 · 비활성 · 원천 대사 갱신. */
    public record Counts(Integer activeBefore, Integer insertedCount, Integer updatedCount,
                         Integer deactivatedCount, Integer rematchedCount) {
    }
}
