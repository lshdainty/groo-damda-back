package io.groo.damda.stock.type;

/** 회차 안 시장 하나의 파생 결과({@code stock_master_sync_market_result.status}). */
public enum StockMasterSyncMarketStatus {
    /** 종목 마스터에 추가 · 수정 · 비활성이 하나 이상 있었다. */
    APPLIED,
    /** 반영했지만 종목 마스터가 그대로다. */
    UNCHANGED,
    /**
     * 그 시장의 상장 목록이 비어 손대지 않았다 — 비활성으로 돌릴 활성 행이 없거나, 보류가 걸리지 않는 회차(백필 · 보류 끔)다.
     * 정기 회차에 활성 행이 남아 있으면 {@link #HELD} 다.
     */
    SKIPPED_EMPTY,
    /** 오류로 그 시장을 건너뛰었다(시장 트랜잭션은 되돌려졌다). */
    FAILED,
    /** 계획이 기준을 넘었거나 상장 목록이 비어 반영하지 않고 보류했다({@code hold_row_id}). 반영한 건수가 없어 건수는 비운다. */
    HELD
}
