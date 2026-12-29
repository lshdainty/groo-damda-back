package io.groo.damda.stock.service;

import io.groo.damda.stock.config.StockMasterSyncHoldProperties;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketPlan;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncHoldReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 보류 판정 — 모든 시장의 계획을 다 계산한 뒤, 어느 시장을 반영하지 않고 멈출지 정한다. DB 를 보지 않는 계산이다.
 *
 * <ul>
 *   <li>시장 추가 기준 {@code max(insertMin, floor(활성 × insertRatio))} — 추가가 넘으면 {@code MARKET_INSERT}</li>
 *   <li>시장 비활성 기준 {@code max(deactivateMin, floor(활성 × deactivateRatio))} — 비활성이 넘으면 {@code MARKET_DEACTIVATE}</li>
 *   <li>회차 전체 비활성 합이 {@code runDeactivateMax} 를 넘으면 비활성이 하나라도 있는 시장 전부 {@code RUN_DEACTIVATE}</li>
 * </ul>
 * 기준과 같으면 통과다(넘어야 보류). 수정만으로는 보류하지 않는다.
 */
@Component
@RequiredArgsConstructor
public class StockMasterHoldJudge {

    private final StockMasterSyncHoldProperties properties;

    /**
     * @param plans   이번 회차에 계산한 시장 계획(빈 시장 · 실패 시장은 빠진다)
     * @param applies 이 회차가 기준을 보는가(정기 회차만). 아니면 아무 시장도 보류하지 않는다
     */
    public Judgement judge(Collection<MarketPlan> plans, boolean applies) {
        int runTotal = plans.stream().mapToInt(MarketPlan::deactivated).sum();
        int runLimit = properties.getRunDeactivateMax();
        Map<StockMarket, Decision> held = new EnumMap<>(StockMarket.class);
        if (!applies || !properties.isEnabled()) {
            return new Judgement(held, runTotal, runLimit);
        }
        boolean runOver = runTotal > runLimit;
        for (MarketPlan plan : plans) {
            int insertLimit = limit(plan.activeBefore(), properties.getInsertMin(), properties.getInsertRatio());
            int deactivateLimit = limit(plan.activeBefore(), properties.getDeactivateMin(), properties.getDeactivateRatio());
            List<StockMasterSyncHoldReason> reasons = new ArrayList<>();
            if (plan.inserted() > insertLimit) {
                reasons.add(StockMasterSyncHoldReason.MARKET_INSERT);
            }
            if (plan.deactivated() > deactivateLimit) {
                reasons.add(StockMasterSyncHoldReason.MARKET_DEACTIVATE);
            }
            if (runOver && plan.deactivated() > 0) {
                reasons.add(StockMasterSyncHoldReason.RUN_DEACTIVATE);
            }
            if (!reasons.isEmpty()) {
                held.put(plan.market(), new Decision(List.copyOf(reasons), insertLimit, deactivateLimit));
            }
        }
        return new Judgement(held, runTotal, runLimit);
    }

    /** {@code max(min, floor(active × ratio))}. */
    static int limit(int activeBefore, int min, BigDecimal ratio) {
        int byRatio = BigDecimal.valueOf(activeBefore).multiply(ratio).setScale(0, RoundingMode.FLOOR).intValueExact();
        return Math.max(min, byRatio);
    }

    /**
     * 시장 하나의 보류 결정.
     *
     * @param insertLimit     그 시장 추가 기준
     * @param deactivateLimit 그 시장 비활성 기준
     */
    public record Decision(List<StockMasterSyncHoldReason> reasons, int insertLimit, int deactivateLimit) {
    }

    /**
     * 회차 하나의 판정.
     *
     * @param held               보류할 시장 → 결정
     * @param runDeactivatedTotal 모든 시장 계획의 비활성 합(보류 전)
     * @param runDeactivateLimit  회차 전체 기준
     */
    public record Judgement(Map<StockMarket, Decision> held, int runDeactivatedTotal, int runDeactivateLimit) {
        public Decision decisionOf(StockMarket market) {
            return held.get(market);
        }
    }
}
