package io.groo.damda.stock.service;

import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 새 동기화 경로의 쓰기 — 시장 하나의 상장 목록을 종목 마스터에 반영하고, 원천 행에 실제 대사 결과를 적는다.
 * 시장마다 트랜잭션을 끊어 한 시장의 실패가 다른 시장을 되돌리지 않게 한다.
 */
@Component
@RequiredArgsConstructor
public class StockMasterDerivationWriter {

    /** 원천 대사 결과를 한 문장에 몇 행까지 묶어 고치나 — IN 목록이 너무 길어지지 않게. */
    static final int UPDATE_CHUNK = 1000;

    private final StockMasterRepository stockMasterRepository;
    private final StockMasterSourceRepository sourceRepository;

    /**
     * 시장 하나를 상장 목록과 맞춘다 — 없으면 만들고, 있으면 달라진 칸만 고치고, 목록에 없는 활성 행은 비활성으로 돌린다.
     * 운영자가 지운 행은 되살리지 않고 그 원천을 IGNORED 로 둔다.
     *
     * <p>상장 목록이 비면 아무것도 하지 않는다 — 시장 전체가 한꺼번에 사라지는 건 원천 쪽 사고일 가능성이 크다.
     */
    @Transactional
    public MarketOutcome applyMarket(StockMarket market, List<ListingPlanner.Listing> listings) {
        if (listings.isEmpty()) {
            return MarketOutcome.EMPTY;
        }
        List<StockMaster> existing = stockMasterRepository.findAllByMarketIncludingInactive(market);
        Map<String, StockMaster> bySymbol = new HashMap<>(existing.size() * 2);
        int activeBefore = 0;
        for (StockMaster stock : existing) {
            bySymbol.putIfAbsent(ListingPlanner.upper(stock.getSymbol()), stock);
            if (!stock.isDeleted() && stock.isActive()) {
                activeBefore++;
            }
        }

        Set<Long> listed = new HashSet<>(listings.size() * 2);
        Map<Target, List<Long>> sourceUpdates = new LinkedHashMap<>();
        int inserted = 0;
        int updated = 0;
        int unchanged = 0;
        int ignored = 0;
        for (ListingPlanner.Listing listing : listings) {
            String key = ListingPlanner.upper(listing.values().symbol());
            StockMaster row = bySymbol.get(key);
            boolean created = false;
            if (row == null) {
                row = stockMasterRepository.save(StockMaster.derive(listing.values()));
                bySymbol.put(key, row);
                created = true;
                inserted++;
            } else if (row.isDeleted()) {
                queue(sourceUpdates, listing.sources(), new Target(null, SourceMatchStatus.IGNORED));
                ignored += listing.sources().size();
                continue;
            } else if (row.applyDerived(listing.values())) {
                updated++;
            } else {
                unchanged++;
            }
            listed.add(row.getRowId());
            for (SourceFact fact : listing.sources()) {
                boolean sameRow = Objects.equals(fact.stockMasterRowId(), row.getRowId());
                // 만든 행을 가리키는 동안은 CREATED 를 지킨다 — 언제 생긴 행인지 남기려고.
                SourceMatchStatus status = created || (sameRow && fact.matchStatus() == SourceMatchStatus.CREATED)
                    ? SourceMatchStatus.CREATED : SourceMatchStatus.MATCHED;
                if (!sameRow || fact.matchStatus() != status) {
                    sourceUpdates.computeIfAbsent(new Target(row.getRowId(), status), t -> new ArrayList<>())
                        .add(fact.rowId());
                }
            }
        }

        int deactivated = 0;
        for (StockMaster stock : existing) {
            if (stock.isDeleted() || !stock.isActive() || listed.contains(stock.getRowId())) {
                continue;
            }
            // 어느 소스에도 활성으로 없는 종목(상장폐지 · 심볼 변경 등). 보유 · 관심 연결 보호를 위해 행은 남긴다.
            stock.deactivate();
            deactivated++;
        }
        int sourcesUpdated = write(sourceUpdates);
        return new MarketOutcome(activeBefore, inserted, updated, deactivated, unchanged, ignored, sourcesUpdated);
    }

    /** 상장으로 묶지 못한 원천 행을 IGNORED 로 — 이미 그렇게 적힌 행은 건너뛴다. */
    @Transactional
    public int markIgnored(List<SourceFact> facts) {
        List<Long> ids = facts.stream()
            .filter(f -> f.matchStatus() != SourceMatchStatus.IGNORED || f.stockMasterRowId() != null)
            .map(SourceFact::rowId)
            .toList();
        Map<Target, List<Long>> updates = new LinkedHashMap<>();
        if (!ids.isEmpty()) {
            updates.put(new Target(null, SourceMatchStatus.IGNORED), new ArrayList<>(ids));
        }
        return write(updates);
    }

    private static void queue(Map<Target, List<Long>> updates, List<SourceFact> facts, Target target) {
        for (SourceFact fact : facts) {
            if (!Objects.equals(fact.stockMasterRowId(), target.stockMasterRowId())
                    || fact.matchStatus() != target.status()) {
                updates.computeIfAbsent(target, t -> new ArrayList<>()).add(fact.rowId());
            }
        }
    }

    private int write(Map<Target, List<Long>> updates) {
        long total = 0;
        for (Map.Entry<Target, List<Long>> entry : updates.entrySet()) {
            List<Long> ids = entry.getValue();
            for (int from = 0; from < ids.size(); from += UPDATE_CHUNK) {
                total += sourceRepository.updateMatch(ids.subList(from, Math.min(ids.size(), from + UPDATE_CHUNK)),
                    entry.getKey().stockMasterRowId(), entry.getKey().status());
            }
        }
        return Math.toIntExact(total);
    }

    private record Target(Long stockMasterRowId, SourceMatchStatus status) {
    }

    /**
     * 시장 하나의 반영 결과. {@code activeBefore} 는 반영 전 그 시장의 활성(삭제 아님) 행 수 — 이미 읽은 행으로 센다.
     * {@code ignoredSources} 는 운영자가 지운 행을 가리켜 IGNORED 로 둔 원천 수.
     */
    public record MarketOutcome(int activeBefore, int inserted, int updated, int deactivated, int unchanged,
                                int ignoredSources, int sourcesUpdated) {
        static final MarketOutcome EMPTY = new MarketOutcome(0, 0, 0, 0, 0, 0, 0);
    }
}
