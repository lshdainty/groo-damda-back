package io.groo.damda.stock.service.dto;

import io.groo.damda.stock.type.StockMasterSyncTrigger;

/**
 * 동기화 한 번을 누가 · 어느 회차로 띄웠나 — 파생이 보류를 판정하고(정기 회차만) 보류 행을 회차에 붙일 때 쓴다.
 *
 * @param trigger   회차를 띄운 쪽
 * @param runRowId  회차 행 아이디. 회차 기록에 실패해 없으면 null — 그때 보류할 시장은 반영하지 않고 보류 행도 남기지 못한다
 */
public record StockMasterSyncContext(StockMasterSyncTrigger trigger, Long runRowId) {

    public boolean appliesHold() {
        return trigger.appliesHold();
    }
}
