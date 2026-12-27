package io.groo.damda.stock.type;

/** 회차 안 마스터파일 하나의 결과({@code stock_master_sync_file_result.status}). */
public enum StockMasterSyncFileStatus {
    /** 받기 · 파싱 · 원천 동기화까지 끝났다. */
    OK,
    /** 받기 · 파싱 · 원천 동기화 중 오류, 또는 빈 파일이라 기존 원천을 그대로 뒀다. */
    FAILED,
    /** 레코드 경계가 안 맞아 파일 구조가 바뀐 것으로 보고 한 건도 쓰지 않았다 — 레이아웃 개정을 확인해야 한다. */
    LAYOUT_CHANGED
}
