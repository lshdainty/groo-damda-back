package io.groo.damda.stock.service;

import io.groo.damda.stock.config.StockMasterSyncHoldProperties;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketSummary;
import io.groo.damda.stock.service.StockMasterHoldJudge.Judgement;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncHoldReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 보류 판정 — 기준 경계(같으면 통과 · 넘으면 보류) · 비율 · 회차 전체 200 규칙 · 끔 · 기준을 안 보는 회차 · 빈 시장. */
class StockMasterHoldJudgeTest {

    private StockMasterSyncHoldProperties properties;
    private StockMasterHoldJudge judge;

    @BeforeEach
    void setUp() {
        properties = new StockMasterSyncHoldProperties();
        judge = new StockMasterHoldJudge(properties);
    }

    /** 숫자만 맞춘 요약 — 판정은 숫자만 본다. */
    private static MarketSummary plan(StockMarket market, int activeBefore, int inserts, int updates, int deactivates) {
        return new MarketSummary(market, activeBefore, inserts, updates, deactivates, "h", false);
    }

    /** 상장 목록이 빈 시장 — 활성 행 전부가 비활성 대상이다. */
    private static MarketSummary empty(StockMarket market, int active) {
        return new MarketSummary(market, active, 0, 0, active, "h", true);
    }

    @Test
    @DisplayName("기준 계산 — 최소값과 floor(활성 × 비율) 중 큰 값, 비율은 BigDecimal 로 내림")
    void limitIsMaxOfMinAndFlooredRatio() {
        assertThat(StockMasterHoldJudge.limit(0, 50, new BigDecimal("0.05"))).isEqualTo(50);
        assertThat(StockMasterHoldJudge.limit(1_000, 50, new BigDecimal("0.05"))).isEqualTo(50);
        assertThat(StockMasterHoldJudge.limit(1_019, 50, new BigDecimal("0.05"))).isEqualTo(50);
        assertThat(StockMasterHoldJudge.limit(1_039, 50, new BigDecimal("0.05"))).isEqualTo(51);
        assertThat(StockMasterHoldJudge.limit(10_099, 30, new BigDecimal("0.01"))).isEqualTo(100);
    }

    @Test
    @DisplayName("시장 추가 — 기준과 같으면 통과, 하나 넘으면 MARKET_INSERT")
    void insertBoundary() {
        Judgement equal = judge.judge(List.of(plan(StockMarket.KOSPI, 2_000, 100, 0, 0)), true);
        Judgement over = judge.judge(List.of(plan(StockMarket.KOSPI, 2_000, 101, 0, 0)), true);

        assertThat(equal.held()).isEmpty();
        assertThat(over.decisionOf(StockMarket.KOSPI).reasons()).containsExactly(StockMasterSyncHoldReason.MARKET_INSERT);
        assertThat(over.decisionOf(StockMarket.KOSPI).insertLimit()).isEqualTo(100);
        assertThat(over.decisionOf(StockMarket.KOSPI).deactivateLimit()).isEqualTo(30);
    }

    @Test
    @DisplayName("시장 비활성 — 기준과 같으면 통과, 하나 넘으면 MARKET_DEACTIVATE")
    void deactivateBoundary() {
        Judgement equal = judge.judge(List.of(plan(StockMarket.US, 100, 0, 0, 30)), true);
        Judgement over = judge.judge(List.of(plan(StockMarket.US, 100, 0, 0, 31)), true);

        assertThat(equal.held()).isEmpty();
        assertThat(over.decisionOf(StockMarket.US).reasons()).containsExactly(StockMasterSyncHoldReason.MARKET_DEACTIVATE);
    }

    @Test
    @DisplayName("수정만으로는 보류하지 않는다")
    void updatesAloneNeverHold() {
        assertThat(judge.judge(List.of(plan(StockMarket.KOSPI, 100, 0, 5_000, 0)), true).held()).isEmpty();
    }

    @Test
    @DisplayName("회차 전체 — 비활성 합이 200 이면 통과, 201 이면 비활성이 있는 시장을 모두 RUN_DEACTIVATE 로 보류")
    void runTotalRule() {
        // 시장마다 기준(30) 안이지만 합은 7 × 29 = 203 → 회차 기준을 넘는다
        List<MarketSummary> over = new ArrayList<>();
        StockMarket[] markets = {StockMarket.KOSPI, StockMarket.KOSDAQ, StockMarket.US, StockMarket.SHS, StockMarket.TSE,
            StockMarket.HKS, StockMarket.HSX};
        for (StockMarket m : markets) {
            over.add(plan(m, 100, 0, 0, 29));
        }
        over.add(plan(StockMarket.HNX, 100, 3, 0, 0));
        Judgement judged = judge.judge(over, true);

        assertThat(judged.runDeactivatedTotal()).isEqualTo(203);
        assertThat(judged.runDeactivateLimit()).isEqualTo(200);
        assertThat(judged.held()).containsOnlyKeys(markets);
        assertThat(judged.decisionOf(StockMarket.KOSPI).reasons()).containsExactly(StockMasterSyncHoldReason.RUN_DEACTIVATE);

        // 합이 정확히 200 이면 아무도 보류하지 않는다
        List<MarketSummary> equal = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            equal.add(plan(markets.length > i ? markets[i] : StockMarket.HNX, 100, 0, 0, 25));
        }
        Judgement atLimit = judge.judge(equal, true);
        assertThat(atLimit.runDeactivatedTotal()).isEqualTo(200);
        assertThat(atLimit.held()).isEmpty();
    }

    @Test
    @DisplayName("사유는 겹쳐 붙는다 — 추가 · 비활성 · 회차")
    void reasonsCombine() {
        Judgement judged = judge.judge(List.of(plan(StockMarket.US, 100, 51, 0, 201)), true);

        assertThat(judged.decisionOf(StockMarket.US).reasons()).containsExactly(StockMasterSyncHoldReason.MARKET_INSERT,
            StockMasterSyncHoldReason.MARKET_DEACTIVATE, StockMasterSyncHoldReason.RUN_DEACTIVATE);
    }

    @Test
    @DisplayName("기준을 안 보는 회차(백필 · 승인)와 꺼 둔 설정은 아무것도 보류하지 않는다 — 합계는 그대로 센다")
    void notApplyingOrDisabled() {
        List<MarketSummary> huge = List.of(plan(StockMarket.US, 100, 5_000, 0, 5_000));

        Judgement backfill = judge.judge(huge, false);
        assertThat(backfill.held()).isEmpty();
        assertThat(backfill.runDeactivatedTotal()).isEqualTo(5_000);

        properties.setEnabled(false);
        assertThat(judge.judge(huge, true).held()).isEmpty();
    }

    @Test
    @DisplayName("설정값을 따른다 — 최소 · 비율 · 회차 기준")
    void followsProperties() {
        properties.setInsertMin(5);
        properties.setInsertRatio(new BigDecimal("0.10"));
        properties.setDeactivateMin(1);
        properties.setDeactivateRatio(BigDecimal.ZERO);
        properties.setRunDeactivateMax(1_000);

        Judgement judged = judge.judge(List.of(plan(StockMarket.KOSPI, 100, 10, 0, 2)), true);

        assertThat(judged.decisionOf(StockMarket.KOSPI).reasons())
            .containsExactly(StockMasterSyncHoldReason.MARKET_DEACTIVATE);
        assertThat(judged.decisionOf(StockMarket.KOSPI).insertLimit()).isEqualTo(10);
        assertThat(judged.runDeactivateLimit()).isEqualTo(1_000);
    }

    @Test
    @DisplayName("빈 시장 — 활성 행이 하나라도 있으면 기준 이하여도 MARKET_DEACTIVATE 로 보류, 없으면 보류하지 않는다")
    void emptyMarketAlwaysHeld() {
        Judgement judged = judge.judge(List.of(empty(StockMarket.HNX, 1), empty(StockMarket.JKT, 0)), true);

        assertThat(judged.held()).containsOnlyKeys(StockMarket.HNX);
        assertThat(judged.decisionOf(StockMarket.HNX).reasons())
            .containsExactly(StockMasterSyncHoldReason.MARKET_DEACTIVATE);
        assertThat(judged.decisionOf(StockMarket.HNX).deactivateLimit()).isEqualTo(30);
    }

    @Test
    @DisplayName("빈 시장의 비활성은 회차 전체 합에서 빠진다 — 299건이 비어도 비활성 1건인 다른 시장은 묶이지 않는다")
    void emptyMarketExcludedFromRunTotal() {
        Judgement judged = judge.judge(List.of(empty(StockMarket.HNX, 299), plan(StockMarket.US, 13_000, 0, 0, 1)), true);

        assertThat(judged.runDeactivatedTotal()).isEqualTo(1);
        assertThat(judged.held()).containsOnlyKeys(StockMarket.HNX);

        // 다른 시장만으로 회차 기준을 넘어도 빈 시장의 사유는 그대로다
        Judgement over = judge.judge(List.of(empty(StockMarket.HNX, 299), plan(StockMarket.US, 30_000, 0, 0, 201)), true);
        assertThat(over.decisionOf(StockMarket.US).reasons()).containsExactly(StockMasterSyncHoldReason.RUN_DEACTIVATE);
        assertThat(over.decisionOf(StockMarket.HNX).reasons())
            .containsExactly(StockMasterSyncHoldReason.MARKET_DEACTIVATE);
    }

    @Test
    @DisplayName("빈 시장도 백필 · 승인 회차나 보류를 꺼 둔 설정에서는 보류하지 않는다")
    void emptyMarketNotHeldWhenInactive() {
        List<MarketSummary> plans = List.of(empty(StockMarket.HNX, 299));

        assertThat(judge.isActive(true)).isTrue();
        assertThat(judge.isActive(false)).isFalse();
        assertThat(judge.judge(plans, false).held()).isEmpty();

        properties.setEnabled(false);
        assertThat(judge.isActive(true)).isFalse();
        assertThat(judge.judge(plans, true).held()).isEmpty();
    }
}
