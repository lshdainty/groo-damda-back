package io.groo.damda.stock.type;

/** 보류 미리보기 한 행의 계획({@code stock_master_sync_hold_item.action}). */
public enum StockMasterSyncHoldItemAction {
    /** 새 종목 마스터 행을 만든다. */
    INSERT,
    /** 값을 고친다(되살림 포함). */
    UPDATE,
    /** 비활성으로 돌린다. */
    DEACTIVATE
}
