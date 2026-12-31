package io.groo.damda.stock.service.dto;

import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;

import java.util.List;

/**
 * 새 동기화 경로(원천 → 대사 → 마스터) 한 번의 결과.
 *
 * @param skipped        활성 원천이 하나도 없어 손대지 않았는지
 * @param sourceCount    파생이 읽은 활성 원천 행 수
 * @param inserted       새로 만든 종목 마스터 행 — 합계는 전부 실제로 반영한 것만 센다(보류한 계획 숫자는 보류 행에 있다)
 * @param updated        값이 달라져 고친 행(되살림 포함)
 * @param deactivated    활성 원천이 없어 비활성으로 돌린 행
 * @param unchanged      그대로 둔 행
 * @param ignoredSources 상장으로 묶지 못한 원천 행(모르는 시장 · 이름 · 통화 없음 · 운영자가 지운 행)
 * @param failedMarkets  오류로 건너뛴 시장 수
 * @param heldMarkets    기준을 넘었거나 상장 목록이 비어 반영하지 않고 보류한 시장 수
 * @param markets        파생이 살핀 시장마다의 결과(변경 없는 시장 포함). 건너뛰었으면 빈 목록
 */
public record StockMasterDeriveResult(
    boolean skipped,
    int sourceCount,
    int inserted,
    int updated,
    int deactivated,
    int unchanged,
    int ignoredSources,
    int failedMarkets,
    int heldMarkets,
    List<MarketResult> markets
) {
    public static StockMasterDeriveResult ofSkipped() {
        return new StockMasterDeriveResult(true, 0, 0, 0, 0, 0, 0, 0, 0, List.of());
    }

    /**
     * 시장 하나의 파생 결과. 회차 기록({@code stock_master_sync_market_result})이 그대로 옮긴다.
     *
     * @param activeBefore 반영 전 그 시장의 활성 종목 마스터 행 수(쓰기가 이미 읽은 행으로 센다). 반영하지 않았으면 null
     * @param rematched    대사 결과를 고쳐 적은 원천 행 수(로그의 "원천대사갱신")
     * @param holdRowId    보류 행 아이디 — HELD 일 때만(보류 기록에 실패했으면 HELD 인데도 null)
     * @param errorMessage 실패 사유. 실패가 아니면 null
     */
    public record MarketResult(
        StockMarket market,
        StockMasterSyncMarketStatus status,
        Integer activeBefore,
        int inserted,
        int updated,
        int deactivated,
        int rematched,
        Long holdRowId,
        String errorMessage
    ) {
        public static MarketResult skippedEmpty(StockMarket market) {
            return new MarketResult(market, StockMasterSyncMarketStatus.SKIPPED_EMPTY, null, 0, 0, 0, 0, null, null);
        }

        public static MarketResult failed(StockMarket market, String errorMessage) {
            return new MarketResult(market, StockMasterSyncMarketStatus.FAILED, null, 0, 0, 0, 0, null, errorMessage);
        }

        /** 반영하지 않고 보류한 시장 — 반영한 건수가 없다. */
        public static MarketResult held(StockMarket market, Long holdRowId) {
            return new MarketResult(market, StockMasterSyncMarketStatus.HELD, null, 0, 0, 0, 0, holdRowId, null);
        }

        /** 반영한 시장 — 바뀐 것이 있으면 APPLIED, 없으면 UNCHANGED. */
        public static MarketResult applied(StockMarket market, int activeBefore, int inserted, int updated,
                                           int deactivated, int rematched) {
            boolean changed = inserted > 0 || updated > 0 || deactivated > 0;
            return new MarketResult(market,
                changed ? StockMasterSyncMarketStatus.APPLIED : StockMasterSyncMarketStatus.UNCHANGED,
                activeBefore, inserted, updated, deactivated, rematched, null, null);
        }
    }
}
