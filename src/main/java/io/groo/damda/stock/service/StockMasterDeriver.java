package io.groo.damda.stock.service;

import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 새 동기화 경로 — <b>원천 → 대사 → 마스터</b>. 17개 파일의 원천 동기화가 다 끝난 뒤 한 번 돈다(두 소스의 합집합이 필요해서).
 *
 * <ol>
 *   <li>모든 파일의 활성 원천 행을 읽는다(오늘 받기에 실패한 파일은 어제까지의 원천이 그대로 활성이다)</li>
 *   <li>상장 하나로 묶고 칸별 정본으로 값을 정한다({@link ListingPlanner})</li>
 *   <li>시장마다 종목 마스터에 반영하고 원천 행에 실제 대사 결과를 적는다({@link StockMasterDerivationWriter}).
 *       어느 소스에든 활성으로 있으면 행을 만들거나 고치고, 활성 원천이 하나도 없는 파일 출처 행은 비활성으로 돌린다.
 *       KRX 금시장은 파일 출처가 아니라 손대지 않는다</li>
 * </ol>
 * 옛 경로의 소유 · 보강 개념은 쓰지 않는다 — 두 소스가 같은 상장을 주면 칸마다 정본 소스를 고른다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockMasterDeriver {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final StockMasterSourceRepository sourceRepository;
    private final StockMasterDerivationWriter writer;

    public StockMasterDeriveResult derive() {
        List<SourceFact> facts = new ArrayList<>();
        for (MasterFile file : MasterFile.values()) {
            for (StockMasterSourceRepository.SourceRow row : sourceRepository.findActiveRows(file)) {
                facts.add(SourceFact.of(row, JSON));
            }
        }
        if (facts.isEmpty()) {
            // 원천이 통째로 비면 전 종목이 비활성이 된다 — 원천 쪽 사고로 보고 손대지 않는다.
            log.warn("종목 마스터 파생 건너뜀 - 활성 원천이 없다");
            return StockMasterDeriveResult.ofSkipped();
        }

        ListingPlanner.Plan plan = ListingPlanner.plan(facts);
        int inserted = 0;
        int updated = 0;
        int deactivated = 0;
        int unchanged = 0;
        int ignored = plan.ignored().size();
        int failed = 0;
        for (StockMarket market : StockMarket.values()) {
            if (!market.isFileSourced() || market.isLegacyUs()) {
                continue;
            }
            List<ListingPlanner.Listing> listings = plan.listingsOf(market);
            if (listings.isEmpty()) {
                log.warn("종목 마스터 파생 - 활성 원천이 없는 시장은 건너뛴다: market={}", market);
                continue;
            }
            try {
                StockMasterDerivationWriter.MarketOutcome outcome = writer.applyMarket(market, listings);
                inserted += outcome.inserted();
                updated += outcome.updated();
                deactivated += outcome.deactivated();
                unchanged += outcome.unchanged();
                ignored += outcome.ignoredSources();
                if (outcome.inserted() > 0 || outcome.updated() > 0 || outcome.deactivated() > 0) {
                    log.info("종목 마스터 파생 변경: market={}, 추가={}, 수정={}, 비활성={}, 원천대사갱신={}",
                        market, outcome.inserted(), outcome.updated(), outcome.deactivated(), outcome.sourcesUpdated());
                }
            } catch (RuntimeException e) {
                // 한 시장의 오류가 나머지 시장까지 막지 않게 삼킨다.
                log.error("종목 마스터 파생 중 오류: market={}", market, e);
                failed++;
            }
        }
        try {
            writer.markIgnored(plan.ignored());
        } catch (RuntimeException e) {
            log.error("종목 원천 IGNORED 기록 실패", e);
        }

        StockMasterDeriveResult result =
            new StockMasterDeriveResult(false, inserted, updated, deactivated, unchanged, ignored, failed);
        log.info("종목 마스터 파생 완료 — 원천={}건, 추가={}, 수정={}, 비활성={}, 그대로={}, 묶지못한원천={}, 실패시장={}",
            facts.size(), inserted, updated, deactivated, unchanged, ignored, failed);
        return result;
    }
}
