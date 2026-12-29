package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.stock.type.StockMasterSyncHoldItemAction;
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
 * 보류 미리보기 — 보류한 계획의 대상 종목 1개 = 1행. 보류를 열 때 한 번 쓰고 고치지 않는다.
 *
 * <p>이름은 INSERT 면 새 값, 그 밖은 지금 종목 마스터 값이다. {@code holdingCount} 는 DEACTIVATE 일 때만 채운다.
 */
@Entity
@Table(name = "stock_master_sync_hold_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMasterSyncHoldItem extends AuditingFieldsWithIp {

    /** {@code changed_fields} 칸 길이. */
    public static final int CHANGED_FIELDS_LENGTH = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "hold_row_id", nullable = false)
    private Long holdRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 10)
    private StockMasterSyncHoldItemAction action;

    @Column(name = "symbol", nullable = false, length = 20)
    private String symbol;

    @Column(name = "name_kr", length = 100)
    private String nameKr;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    /** 대상 종목 마스터 행. INSERT 는 아직 행이 없어 null. */
    @Column(name = "stock_master_row_id")
    private Long stockMasterRowId;

    /** UPDATE 일 때 바뀌는 칸(DB 칼럼명) 쉼표 목록. */
    @Column(name = "changed_fields", length = CHANGED_FIELDS_LENGTH)
    private String changedFields;

    /** DEACTIVATE 일 때만 — 그 종목을 가리키는 보유 행 수. */
    @Column(name = "holding_count")
    private Integer holdingCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    public static StockMasterSyncHoldItem of(Long holdRowId, StockMasterSyncHoldItemAction action, String symbol,
                                             String nameKr, String nameEn, Long stockMasterRowId,
                                             String changedFields, Integer holdingCount) {
        StockMasterSyncHoldItem item = new StockMasterSyncHoldItem();
        item.holdRowId = holdRowId;
        item.action = action;
        item.symbol = symbol;
        item.nameKr = nameKr;
        item.nameEn = nameEn;
        item.stockMasterRowId = stockMasterRowId;
        item.changedFields = changedFields == null || changedFields.length() <= CHANGED_FIELDS_LENGTH
            ? changedFields : changedFields.substring(0, CHANGED_FIELDS_LENGTH);
        item.holdingCount = holdingCount;
        item.isDeleted = YNType.N;
        return item;
    }
}
