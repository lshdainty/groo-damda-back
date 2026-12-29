package io.groo.damda.stock.repository;

import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.domain.StockMasterSyncHoldItem;
import io.groo.damda.stock.type.StockMarket;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/** 종목 마스터 동기화 보류와 그 미리보기. 쓰는 곳은 보류 서비스 · 관리자 요청 처리다. */
public interface StockMasterSyncHoldRepository {

    /**
     * 보류 행을 넣고 바로 flush 한다 — {@code open_slot} 유니크 키(시장당 OPEN 하나)가 이 자리에서 걸리고,
     * 미리보기 행이 붙을 아이디가 생긴다.
     */
    StockMasterSyncHold insert(StockMasterSyncHold hold);

    void saveItems(Collection<StockMasterSyncHoldItem> items);

    Optional<StockMasterSyncHold> findById(Long rowId);

    /** 그 시장의 OPEN 보류(있으면 하나뿐이다). */
    Optional<StockMasterSyncHold> findOpenByMarket(StockMarket market);

    /** 보류를 닫은 변경을 DB 에 먼저 내보낸다 — 같은 시장에 새 OPEN 을 넣기 전에 자리를 비운다. */
    void flush();

    /**
     * 그 시장 · 심볼들을 가리키는 보유(asset_holding, 삭제 아님) 행 수 — 심볼 → 행 수. 없는 심볼은 빠진다.
     * 보유는 종목 마스터 아이디가 아니라 (market_code, symbol) 로 종목을 가리킨다.
     */
    Map<String, Long> countActiveHoldings(StockMarket market, Collection<String> symbols);
}
