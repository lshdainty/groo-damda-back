package io.groo.damda.stock.type;

/**
 * 종목 마스터 동기화 회차를 누가 띄웠나({@code stock_master_sync_run.trigger_type}).
 *
 * <p>관리자 화면의 다시 돌리기는 뒤의 PR 에서 더한다.
 */
public enum StockMasterSyncTrigger {
    /** 매일 07:00(KST) 스케줄러. */
    SCHEDULE,
    /** 기동 시 종목 마스터 · 원천이 비어 있어 채우는 백필. 보류 기준을 보지 않는다. */
    BACKFILL,
    /** 관리자 보류 승인을 반영하는 회차 — 그 시장 하나만, 보류 기준을 보지 않는다. 정기 회차와 같은 자리({@code running_slot})를 잡는다. */
    APPROVAL;

    /** 이 회차가 보류 기준을 보는가 — 정기 회차만 본다(빈 DB 첫 적재 · 승인 반영은 보지 않는다). */
    public boolean appliesHold() {
        return this == SCHEDULE;
    }
}
