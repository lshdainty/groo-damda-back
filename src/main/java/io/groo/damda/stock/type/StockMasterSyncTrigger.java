package io.groo.damda.stock.type;

/**
 * 종목 마스터 동기화 회차를 누가 띄웠나({@code stock_master_sync_run.trigger_type}).
 *
 * <p>관리자 화면의 다시 돌리기({@code ADMIN})는 뒤의 PR 에서 더한다.
 */
public enum StockMasterSyncTrigger {
    /** 매일 07:00(KST) 스케줄러. */
    SCHEDULE,
    /** 기동 시 종목 마스터 · 원천이 비어 있어 채우는 백필. */
    BACKFILL
}
