package io.groo.damda.stock.type;

/**
 * 종목 마스터 동기화 회차 하나의 결과({@code stock_master_sync_run.status}).
 *
 * <p>{@link #RUNNING} 인 행은 DB 에 하나만 있을 수 있다 — {@code running_slot} 생성 칸의 유니크 키가 막는다.
 */
public enum StockMasterSyncRunStatus {
    /** 도는 중. */
    RUNNING,
    /** 파일 · 시장이 전부 성공했다. */
    SUCCEEDED,
    /** 파일 또는 시장이 하나 이상 실패했고 나머지는 반영됐다. */
    PARTIAL,
    /** 회차가 통째로 실패했다 — 동기화가 예외로 끝났거나 오늘 파일을 하나도 반영하지 못했다. */
    FAILED,
    /** RUNNING 인 채로 30분이 넘었다 — 도중에 프로세스가 죽은 것으로 본다. 다음 회차가 시작할 때 이 값으로 닫는다. */
    ABANDONED,
    /** 다른 회차가 도는 중이라 자리를 못 잡아 돌지 않았다. */
    SKIPPED,
    /** 실패 없이 끝났고, 기준을 넘었거나 상장 목록이 비어 반영하지 않고 보류한 시장이 하나 이상 있다 — 관리자 승인 대기({@code stock_master_sync_hold}). */
    HELD
}
