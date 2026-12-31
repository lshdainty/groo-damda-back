package io.groo.damda.stock.service;

import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.domain.StockMasterSyncHoldItem;
import io.groo.damda.stock.domain.StockMasterValues;
import io.groo.damda.stock.repository.StockMasterSyncHoldRepository;
import io.groo.damda.stock.service.StockMasterDerivationWriter.Decision;
import io.groo.damda.stock.service.StockMasterDerivationWriter.Kind;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketPlan;
import io.groo.damda.stock.service.StockMasterHoldJudge.Judgement;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncHoldCloseReason;
import io.groo.damda.stock.type.StockMasterSyncHoldItemAction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 정기 회차의 보류 기록 — 기준을 넘었거나 상장 목록이 빈 시장의 보류를 열거나 그대로 두고, 반영된 시장의 열린 보류를 닫는다.
 *
 * <ul>
 *   <li>OPEN 보류가 있고 계획 지문이 같으면 그 보류를 유지하고 {@code last_run_row_id} 만 고친다</li>
 *   <li>OPEN 보류가 있고 지문이 다르면 옛 보류를 EXPIRED(PLAN_CHANGED) 로 닫고 새 보류를 연다(미리보기 포함)</li>
 *   <li>OPEN 보류가 없으면 새로 연다 — 버린(DISCARDED) 뒤 같은 계획이 또 나와도 다시 연다(원천을 고칠 때까지 보이게)</li>
 *   <li>보류 없이 반영된 시장에 OPEN 보류가 있으면 EXPIRED(AUTO_APPLIED)</li>
 * </ul>
 * 메서드마다 트랜잭션 하나 — 한 시장의 기록 실패가 다른 시장을 되돌리지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockMasterSyncHoldService {

    private final StockMasterSyncHoldRepository repository;
    private final Clock clock;

    /**
     * 시장 하나를 보류한다.
     *
     * @param plan 이 보류를 적기 직전에 계산한 계획 — 숫자 · 지문 · 미리보기가 모두 여기서 나온다
     * @return 그 시장의 OPEN 보류 아이디(유지했거나 새로 연 것)
     */
    @Transactional
    public Long hold(Long runRowId, MarketPlan plan, StockMasterHoldJudge.Decision decision, Judgement judgement) {
        LocalDateTime now = now();
        Optional<StockMasterSyncHold> open = repository.findOpenByMarket(plan.market());
        if (open.isPresent() && open.get().getPlanHash().equals(plan.planHash())) {
            open.get().seenAgain(runRowId);
            return open.get().getRowId();
        }
        open.ifPresent(old -> {
            old.expire(StockMasterSyncHoldCloseReason.PLAN_CHANGED, null, now);
            // open_slot 자리를 비워야 새 OPEN 이 들어간다.
            repository.flush();
            log.warn("종목 마스터 보류 - 계획이 바뀌어 옛 보류를 닫고 새로 연다: market={}, 옛보류={}", plan.market(), old.getRowId());
        });

        Map<String, Long> holdings = holdingsOf(plan);
        List<Item> items = items(plan, holdings);
        int holdingTotal = items.stream()
            .filter(i -> i.holdingCount() != null)
            .mapToInt(Item::holdingCount)
            .sum();
        StockMasterSyncHold hold = repository.insert(StockMasterSyncHold.open(runRowId, plan.market(), decision.reasons(),
            new StockMasterSyncHold.Figures(plan.activeBefore(), plan.inserted(), plan.updated(), plan.deactivated(),
                holdingTotal, decision.insertLimit(), decision.deactivateLimit(), judgement.runDeactivatedTotal(),
                judgement.runDeactivateLimit()),
            plan.planHash(), now));
        repository.saveItems(items.stream().map(i -> StockMasterSyncHoldItem.of(hold.getRowId(), i.action(), i.symbol(),
            i.nameKr(), i.nameEn(), i.stockMasterRowId(), i.changedFields(), i.holdingCount())).toList());
        return hold.getRowId();
    }

    /**
     * 보류 없이 반영된 시장의 OPEN 보류를 EXPIRED(AUTO_APPLIED) 로 닫는다.
     *
     * @return 닫은 보류가 있었으면 true
     */
    @Transactional
    public boolean expireAutoApplied(StockMarket market) {
        Optional<StockMasterSyncHold> open = repository.findOpenByMarket(market);
        open.ifPresent(hold -> {
            hold.expire(StockMasterSyncHoldCloseReason.AUTO_APPLIED, null, now());
            log.info("종목 마스터 보류 - 기준 안으로 들어와 반영해 보류를 닫는다: market={}, 보류={}", market, hold.getRowId());
        });
        return open.isPresent();
    }

    /** 비활성 대상 종목마다 보유 행 수 — 심볼은 대소문자 무시로 맞춘다(DB 콜레이션과 같게). */
    private Map<String, Long> holdingsOf(MarketPlan plan) {
        if (plan.deactivations().isEmpty()) {
            return Map.of();
        }
        List<String> symbols = plan.deactivations().stream().map(StockMaster::getSymbol).toList();
        Map<String, Long> byUpper = new HashMap<>();
        repository.countActiveHoldings(plan.market(), symbols)
            .forEach((symbol, count) -> byUpper.merge(ListingPlanner.upper(symbol), count, Long::sum));
        return byUpper;
    }

    /** 미리보기 행 — INSERT 는 새 값, 그 밖은 지금 종목 마스터 값. 비활성만 보유 행 수를 단다. */
    static List<Item> items(MarketPlan plan, Map<String, Long> holdingsByUpperSymbol) {
        List<Item> items = new ArrayList<>();
        for (Decision d : plan.of(Kind.INSERT)) {
            StockMasterValues v = d.listing().values();
            items.add(new Item(StockMasterSyncHoldItemAction.INSERT, v.symbol(), v.nameKr(), v.nameEn(), null, null, null));
        }
        for (Decision d : plan.of(Kind.UPDATE)) {
            StockMaster row = d.row();
            items.add(new Item(StockMasterSyncHoldItemAction.UPDATE, row.getSymbol(), row.getNameKr(), row.getNameEn(),
                row.getRowId(), String.join(",", d.changes()), null));
        }
        for (StockMaster row : plan.deactivations()) {
            long holdings = holdingsByUpperSymbol.getOrDefault(ListingPlanner.upper(row.getSymbol()), 0L);
            items.add(new Item(StockMasterSyncHoldItemAction.DEACTIVATE, row.getSymbol(), row.getNameKr(), row.getNameEn(),
                row.getRowId(), null, Math.toIntExact(holdings)));
        }
        return items;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 미리보기 한 행의 값. */
    record Item(StockMasterSyncHoldItemAction action, String symbol, String nameKr, String nameEn, Long stockMasterRowId,
                String changedFields, Integer holdingCount) {
    }
}
