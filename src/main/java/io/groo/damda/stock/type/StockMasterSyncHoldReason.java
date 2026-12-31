package io.groo.damda.stock.type;

/** 보류 사유({@code stock_master_sync_hold.reasons} 의 쉼표 목록 원소). */
public enum StockMasterSyncHoldReason {
    /** 시장의 추가 행 수가 시장 추가 기준을 넘었다. */
    MARKET_INSERT,
    /** 시장의 비활성 행 수가 시장 비활성 기준을 넘었다. 상장 목록이 비어 활성 행 전부가 비활성 대상이면 건수와 무관하게 이 사유다. */
    MARKET_DEACTIVATE,
    /** 회차 전체 비활성 합(상장 목록이 빈 시장 제외)이 회차 기준을 넘었다 — 비활성이 하나라도 있는 시장을 모두 보류한다. */
    RUN_DEACTIVATE
}
