package io.groo.damda.stock.service;

import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;

public interface StockMasterSyncService {
    /**
     * 17개 마스터파일 전체를 동기화하고 파생을 한 번 돈다. 한 파일 · 한 시장이 실패해도 나머지는 계속 진행한다.
     *
     * @param context 회차를 띄운 쪽과 회차 아이디 — 정기 회차만 보류 기준을 본다
     * @return 파일별 · 시장별 결과(회차 기록이 그대로 적는다)
     */
    StockMasterSyncReport syncAll(StockMasterSyncContext context);
}
