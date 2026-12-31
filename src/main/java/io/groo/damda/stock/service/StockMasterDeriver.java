package io.groo.damda.stock.service;

import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketPlan;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketSummary;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 종목 마스터 파생 — <b>원천 → 대사 → 마스터</b>. 17개 파일의 원천 동기화가 다 끝난 뒤 한 번 돈다(두 소스의 합집합이 필요해서).
 *
 * <ol>
 *   <li>모든 파일의 활성 원천 행을 읽는다(오늘 받기에 실패한 파일은 어제까지의 원천이 그대로 활성이다)</li>
 *   <li>상장 하나로 묶고 칸별 정본으로 값을 정한다({@link ListingPlanner})</li>
 *   <li>시장마다 계획을 먼저 계산하고, 정기 회차는 기준을 넘은 시장과 상장 목록이 빈 시장(활성 행이 남아 있을 때)을
 *       보류한다({@link StockMasterHoldJudge})</li>
 *   <li>보류 안 된 시장마다 종목 마스터에 반영하고 원천 행에 실제 대사 결과를 적는다({@link StockMasterDerivationWriter}).
 *       어느 소스에든 활성으로 있으면 행을 만들거나 고치고, 활성 원천이 하나도 없는 파일 출처 행은 비활성으로 돌린다.
 *       KRX 금시장은 파일 출처가 아니라 손대지 않는다</li>
 * </ol>
 * 두 소스가 같은 상장을 주면 칸마다 정본 소스를 고른다.
 *
 * <p><b>메모리</b> — 시장 계획 하나는 그 시장의 종목 마스터 행을 전부 물고 있다. 17개 시장(4만 7천 행)의 계획을 판정이 끝날 때까지
 * 함께 들면 GC 뒤에도 남는 힙이 약 45MB 더 든다(실측). 그래서 계획 단계에서는 시장마다 요약({@link MarketSummary})만 남기고,
 * 보류할 시장의 계획은 보류를 적기 직전에 다시 계산한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockMasterDeriver {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /** 원천을 이만큼씩 나눠 읽는다(rowId 키셋). */
    static final int READ_CHUNK_SIZE = 2_000;

    private final StockMasterSourceRepository sourceRepository;
    private final StockMasterDerivationWriter writer;
    private final StockMasterHoldJudge judge;
    private final StockMasterSyncHoldService holdService;

    /**
     * 파생 한 번. 정기 회차는 모든 시장의 계획을 먼저 계산하고({@link StockMasterDerivationWriter#planMarket}), 보류 기준을
     * 넘은 시장은 반영하지 않고 보류로 남긴 뒤({@link StockMasterSyncHoldService}) 나머지만 반영한다.
     * 백필 · 승인 회차는 기준을 보지 않는다. 합계는 실제로 반영한 것만 센다.
     *
     * <p>상장 목록이 빈 시장은 저절로 반영하지 않는다 — 보류가 걸리는 회차에 활성 행이 남아 있으면 보류하고, 그 밖에는
     * 손대지 않는다(SKIPPED_EMPTY).
     */
    public StockMasterDeriveResult derive(StockMasterSyncContext context) {
        Snapshot snapshot = snapshot();
        if (snapshot.sourceCount() == 0) {
            // 원천이 통째로 비면 전 종목이 비활성이 된다 — 원천 쪽 사고로 보고 손대지 않는다.
            log.warn("종목 마스터 파생 건너뜀 - 활성 원천이 없다");
            return StockMasterDeriveResult.ofSkipped();
        }
        ListingPlanner.Plan plan = snapshot.plan();

        // ① 시장마다 계획만 계산한다 — 아직 쓰지 않는다. 계획은 요약만 남기고 바로 버린다(클래스 설명의 메모리).
        boolean holdActive = judge.isActive(context.appliesHold());
        Map<StockMarket, MarketResult> results = new EnumMap<>(StockMarket.class);
        Map<StockMarket, MarketSummary> summaries = new EnumMap<>(StockMarket.class);
        for (StockMarket market : StockMarket.values()) {
            if (!market.isFileSourced()) {
                continue;
            }
            List<ListingPlanner.Listing> listings = plan.listingsOf(market);
            if (listings.isEmpty() && !holdActive) {
                results.put(market, skipEmpty(market));
                continue;
            }
            try {
                summaries.put(market, writer.planMarket(market, listings).summary());
            } catch (RuntimeException e) {
                // 한 시장의 오류가 나머지 시장까지 막지 않게 삼킨다.
                log.error("종목 마스터 파생 중 오류(계획): market={}", market, e);
                results.put(market, MarketResult.failed(market, describe(e)));
            }
        }

        // ② 보류할 시장을 정한다.
        StockMasterHoldJudge.Judgement judgement = judge.judge(summaries.values(), context.appliesHold());

        // ③ 보류 안 된 시장은 반영하고, 보류된 시장은 보류를 남긴다.
        int ignored = plan.ignored().size();
        int unchanged = 0;
        for (MarketSummary summary : summaries.values()) {
            StockMarket market = summary.market();
            StockMasterHoldJudge.Decision decision = judgement.decisionOf(market);
            if (decision != null) {
                results.put(market, hold(context, summary, plan.listingsOf(market), decision, judgement));
                continue;
            }
            if (summary.emptyListing()) {
                results.put(market, skipEmpty(market));
                continue;
            }
            try {
                StockMasterDerivationWriter.MarketOutcome outcome = writer.applyMarket(market, plan.listingsOf(market));
                ignored += outcome.ignoredSources();
                unchanged += outcome.unchanged();
                MarketResult result = MarketResult.applied(market, outcome.activeBefore(), outcome.inserted(),
                    outcome.updated(), outcome.deactivated(), outcome.sourcesUpdated());
                if (result.status() == StockMasterSyncMarketStatus.APPLIED) {
                    log.info("종목 마스터 파생 변경: market={}, 추가={}, 수정={}, 비활성={}, 원천대사갱신={}",
                        market, outcome.inserted(), outcome.updated(), outcome.deactivated(), outcome.sourcesUpdated());
                }
                results.put(market, result);
            } catch (RuntimeException e) {
                log.error("종목 마스터 파생 중 오류: market={}", market, e);
                results.put(market, MarketResult.failed(market, describe(e)));
                continue;
            }
            try {
                holdService.expireAutoApplied(market);
            } catch (RuntimeException e) {
                log.error("종목 마스터 보류 기록 실패 - 반영된 시장의 보류 닫기: market={}", market, e);
            }
        }
        try {
            writer.markIgnored(plan.ignored());
        } catch (RuntimeException e) {
            log.error("종목 원천 IGNORED 기록 실패", e);
        }

        List<MarketResult> markets = List.copyOf(results.values());
        int inserted = markets.stream().mapToInt(MarketResult::inserted).sum();
        int updated = markets.stream().mapToInt(MarketResult::updated).sum();
        int deactivated = markets.stream().mapToInt(MarketResult::deactivated).sum();
        int failed = (int) markets.stream().filter(m -> m.status() == StockMasterSyncMarketStatus.FAILED).count();
        int held = (int) markets.stream().filter(m -> m.status() == StockMasterSyncMarketStatus.HELD).count();

        StockMasterDeriveResult result = new StockMasterDeriveResult(false, snapshot.sourceCount(), inserted, updated,
            deactivated, unchanged, ignored, failed, held, markets);
        log.info("종목 마스터 파생 완료 — 원천={}건, 추가={}, 수정={}, 비활성={}, 그대로={}, 묶지못한원천={}, 실패시장={}, 보류시장={}",
            snapshot.sourceCount(), inserted, updated, deactivated, unchanged, ignored, failed, held);
        return result;
    }

    /** 상장 목록이 비었고 보류하지도 않는 시장 — 손대지 않는다. */
    private static MarketResult skipEmpty(StockMarket market) {
        log.warn("종목 마스터 파생 - 상장 목록이 빈 시장은 건너뛴다: market={}", market);
        return MarketResult.skippedEmpty(market);
    }

    /**
     * 보류할 시장 — 반영하지 않는다. 미리보기에 쓸 계획은 여기서 다시 계산하고, 보류에는 그 계획의 숫자와 지문을 남긴다.
     * 다시 계산하거나 기록하는 데 실패하면 반영도 보류도 없이 FAILED 로 남긴다(다음 회차에 다시 판정).
     */
    private MarketResult hold(StockMasterSyncContext context, MarketSummary summary,
                              List<ListingPlanner.Listing> listings, StockMasterHoldJudge.Decision decision,
                              StockMasterHoldJudge.Judgement judgement) {
        StockMarket market = summary.market();
        if (summary.emptyListing()) {
            log.warn("종목 마스터 파생 보류 - 상장 목록이 비어 활성 행 전부가 비활성 대상이라 반영하지 않는다: market={}, 사유={}, 활성={}, "
                    + "비활성={}", market, decision.reasons(), summary.activeBefore(), summary.deactivated());
        } else {
            log.warn("종목 마스터 파생 보류 - 기준을 넘어 반영하지 않는다: market={}, 사유={}, 활성={}, 추가={}(기준 {}), 수정={}, "
                    + "비활성={}(기준 {}), 회차비활성합={}(기준 {})",
                market, decision.reasons(), summary.activeBefore(), summary.inserted(), decision.insertLimit(),
                summary.updated(), summary.deactivated(), decision.deactivateLimit(), judgement.runDeactivatedTotal(),
                judgement.runDeactivateLimit());
        }
        if (context.runRowId() == null) {
            log.error("종목 마스터 보류 기록 불가 - 회차 기록이 없어 보류를 남기지 못하고 반영도 하지 않는다: market={}", market);
            return MarketResult.failed(market, HOLD_WITHOUT_RUN_MESSAGE);
        }
        try {
            MarketPlan plan = writer.planMarket(market, listings);
            return MarketResult.held(market, holdService.hold(context.runRowId(), plan, decision, judgement));
        } catch (RuntimeException e) {
            log.error("종목 마스터 보류 기록 실패 - 반영하지 않는다: market={}", market, e);
            return MarketResult.failed(market, describe(e));
        }
    }

    static final String HOLD_WITHOUT_RUN_MESSAGE = "보류할 계획인데 회차 기록이 없어 보류를 남기지 못함 — 반영하지 않음";

    /** 모든 파일의 활성 원천을 읽어 상장으로 묶는다 — 정기 파생과 승인 반영이 같은 계산을 쓴다. */
    Snapshot snapshot() {
        List<SourceFact> facts = new ArrayList<>();
        for (MasterFile file : MasterFile.values()) {
            readFacts(file, facts);
        }
        if (facts.isEmpty()) {
            return new Snapshot(0, new ListingPlanner.Plan(Map.of(), List.of()));
        }
        return new Snapshot(facts.size(), ListingPlanner.plan(facts));
    }

    /** 원천을 읽어 묶은 결과 — 읽은 활성 원천 행 수와 상장 계획. */
    record Snapshot(int sourceCount, ListingPlanner.Plan plan) {
    }

    /** 회차 기록용 실패 사유 — 메시지가 없는 예외는 타입 이름으로. */
    static String describe(RuntimeException e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /**
     * 파일 하나의 활성 원천을 {@link #READ_CHUNK_SIZE} 건씩 rowId 키셋으로 읽어 {@link SourceFact} 로 바꾼다.
     * 덩어리마다 payload 원문은 바로 버린다 — 한 파일의 payload(수 MB)를 한꺼번에 들고 있지 않으려고.
     */
    void readFacts(MasterFile file, List<SourceFact> facts) {
        Long after = null;
        while (true) {
            List<StockMasterSourceRepository.SourceRow> rows = sourceRepository.findActiveRows(file, after, READ_CHUNK_SIZE);
            for (StockMasterSourceRepository.SourceRow row : rows) {
                facts.add(SourceFact.of(row, JSON));
            }
            if (rows.size() < READ_CHUNK_SIZE) {
                return;
            }
            after = rows.getLast().rowId();
        }
    }
}
