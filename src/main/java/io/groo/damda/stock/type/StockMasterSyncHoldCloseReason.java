package io.groo.damda.stock.type;

/** 보류를 닫은 까닭({@code stock_master_sync_hold.close_reason}). */
public enum StockMasterSyncHoldCloseReason {
    /** 관리자 승인 — 계획이 그대로라 반영했다. */
    APPROVED,
    /** 관리자가 버렸다. */
    DISCARDED,
    /** 원천이 바뀌어 계획 지문이 달라졌다(정기 회차가 새 보류를 열거나, 승인 시점에 확인해 만료). */
    PLAN_CHANGED,
    /** 기준 안으로 들어와 정기 회차가 그대로 반영했다. */
    AUTO_APPLIED
}
