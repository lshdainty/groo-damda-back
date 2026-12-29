package io.groo.damda.stock.type;

/**
 * 종목 마스터 동기화 보류의 상태({@code stock_master_sync_hold.status}).
 *
 * <p>{@link #OPEN} 은 시장당 하나만 있을 수 있다 — DB 의 {@code open_slot} 생성 칸 유니크 키가 막는다.
 */
public enum StockMasterSyncHoldStatus {
    /** 승인 대기. 그 시장은 반영되지 않는다. */
    OPEN,
    /** 관리자 승인으로 반영했다. */
    APPROVED,
    /** 관리자가 버렸다 — 종목 마스터는 그대로. 같은 계획이 또 나오면 새 보류가 열린다. */
    DISCARDED,
    /** 계획이 바뀌었거나 기준 안으로 들어와 저절로 닫혔다({@link StockMasterSyncHoldCloseReason}). */
    EXPIRED
}
