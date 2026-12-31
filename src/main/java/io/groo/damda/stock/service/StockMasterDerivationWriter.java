package io.groo.damda.stock.service;

import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.domain.StockMasterValues;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 새 동기화 경로의 쓰기 — 시장 하나의 상장 목록을 종목 마스터에 반영하고, 원천 행에 실제 대사 결과를 적는다.
 * 시장마다 트랜잭션을 끊어 한 시장의 실패가 다른 시장을 되돌리지 않게 한다.
 *
 * <p>계산과 쓰기가 나뉜다 — {@link #planMarket} 은 쓰지 않고 계획(추가 · 수정 · 비활성)과 그 지문만 낸다(보류 판정 · 미리보기용).
 * 계획은 그 시장의 종목 마스터 행을 전부 물고 있어 크다. 여러 시장의 숫자만 필요하면 {@link MarketPlan#summary()} 만 남기고 버린다.
 * {@link #applyMarket} 은 같은 계산을 자기 트랜잭션 안에서 다시 해 그대로 쓴다. 승인 반영({@link #applyMarketIfPlan})은
 * 트랜잭션 안에서 다시 계산한 지문이 보류 때와 같을 때만 쓴다.
 */
@Component
@RequiredArgsConstructor
public class StockMasterDerivationWriter {

    /** 원천 대사 결과를 한 문장에 몇 행까지 묶어 고치나 — IN 목록이 너무 길어지지 않게. */
    static final int UPDATE_CHUNK = 1000;

    private final StockMasterRepository stockMasterRepository;
    private final StockMasterSourceRepository sourceRepository;

    /** 시장 하나의 계획만 낸다 — 아무것도 쓰지 않는다. */
    @Transactional(readOnly = true)
    public MarketPlan planMarket(StockMarket market, List<ListingPlanner.Listing> listings) {
        return plan(market, stockMasterRepository.findAllByMarketIncludingInactive(market), listings);
    }

    /**
     * 시장 하나를 상장 목록과 맞춘다 — 없으면 만들고, 있으면 달라진 칸만 고치고, 목록에 없는 활성 행은 비활성으로 돌린다.
     * 운영자가 지운 행은 되살리지 않고 그 원천을 IGNORED 로 둔다.
     *
     * <p>상장 목록이 비면 아무것도 하지 않는다 — 시장 전체를 비활성으로 돌리는 일은 저절로 하지 않는다. 정기 회차는 빈 시장을
     * 여기로 보내지 않고 보류하며({@link StockMasterHoldJudge}), 이 가드는 그래도 들어왔을 때의 안전판이다.
     */
    @Transactional
    public MarketOutcome applyMarket(StockMarket market, List<ListingPlanner.Listing> listings) {
        if (listings.isEmpty()) {
            return MarketOutcome.EMPTY;
        }
        return execute(plan(market, stockMasterRepository.findAllByMarketIncludingInactive(market), listings));
    }

    /**
     * 승인 반영 — 트랜잭션 안에서 계획을 다시 계산해 지문이 {@code expectedHash} 와 같을 때만 쓴다.
     * 보류 기준은 보지 않는다. 상장 목록이 비어도 지문이 같으면 쓴다 — 빈 시장의 보류(활성 행 전부 비활성)를 관리자가 보고
     * 승인한 것이다.
     *
     * @return 반영했으면 결과, 지문이 달라 쓰지 않았으면 비어 있다. 어느 쪽이든 다시 계산한 계획을 함께 준다
     */
    @Transactional
    public ApprovalApply applyMarketIfPlan(StockMarket market, List<ListingPlanner.Listing> listings,
                                           String expectedHash) {
        MarketPlan plan = plan(market, stockMasterRepository.findAllByMarketIncludingInactive(market), listings);
        if (!plan.planHash().equals(expectedHash)) {
            return new ApprovalApply(plan, Optional.empty());
        }
        return new ApprovalApply(plan, Optional.of(execute(plan)));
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

    /**
     * 계획 계산 — 행을 건드리지 않는다. 상장마다 추가 · 수정 · 그대로 · 무시(운영자가 지운 행)를 정하고,
     * 목록에 없는 활성 행을 비활성 대상으로 모은다.
     */
    static MarketPlan plan(StockMarket market, List<StockMaster> existing, List<ListingPlanner.Listing> listings) {
        Map<String, StockMaster> bySymbol = new HashMap<>(existing.size() * 2);
        int activeBefore = 0;
        for (StockMaster stock : existing) {
            bySymbol.putIfAbsent(ListingPlanner.upper(stock.getSymbol()), stock);
            if (!stock.isDeleted() && stock.isActive()) {
                activeBefore++;
            }
        }

        List<Decision> decisions = new ArrayList<>(listings.size());
        Set<String> plannedInserts = new HashSet<>();
        Set<Long> listed = new HashSet<>(listings.size() * 2);
        for (ListingPlanner.Listing listing : listings) {
            String key = ListingPlanner.upper(listing.values().symbol());
            StockMaster row = bySymbol.get(key);
            if (row == null) {
                // 같은 시장 안 심볼은 대소문자 무시 유일하다(ListingPlanner) — 두 번째 같은 키는 첫 추가 행을 가리키게 된다.
                decisions.add(new Decision(plannedInserts.add(key) ? Kind.INSERT : Kind.UNCHANGED, listing, null, List.of()));
                continue;
            }
            if (row.isDeleted()) {
                decisions.add(new Decision(Kind.IGNORED, listing, row, List.of()));
                continue;
            }
            listed.add(row.getRowId());
            List<String> changes = row.derivedChanges(listing.values());
            decisions.add(new Decision(changes.isEmpty() ? Kind.UNCHANGED : Kind.UPDATE, listing, row, changes));
        }

        List<StockMaster> deactivations = new ArrayList<>();
        for (StockMaster stock : existing) {
            if (stock.isDeleted() || !stock.isActive() || listed.contains(stock.getRowId())) {
                continue;
            }
            deactivations.add(stock);
        }
        return new MarketPlan(market, activeBefore, List.copyOf(decisions), List.copyOf(deactivations),
            hash(market, decisions, deactivations));
    }

    /** 계획을 그대로 쓴다 — {@code plan} 은 이 트랜잭션에서 읽은 행으로 계산한 것이어야 한다. */
    private MarketOutcome execute(MarketPlan plan) {
        Map<String, StockMaster> created = new HashMap<>();
        Map<Target, List<Long>> sourceUpdates = new LinkedHashMap<>();
        int inserted = 0;
        int updated = 0;
        int unchanged = 0;
        int ignored = 0;
        for (Decision decision : plan.decisions()) {
            ListingPlanner.Listing listing = decision.listing();
            StockMaster row = decision.row();
            boolean isNew = false;
            switch (decision.kind()) {
                case IGNORED -> {
                    queue(sourceUpdates, listing.sources(), new Target(null, SourceMatchStatus.IGNORED));
                    ignored += listing.sources().size();
                    continue;
                }
                case INSERT -> {
                    row = stockMasterRepository.save(StockMaster.derive(listing.values()));
                    created.put(ListingPlanner.upper(listing.values().symbol()), row);
                    isNew = true;
                    inserted++;
                }
                case UPDATE -> {
                    row.applyDerived(listing.values());
                    updated++;
                }
                case UNCHANGED -> {
                    if (row == null) {
                        row = created.get(ListingPlanner.upper(listing.values().symbol()));
                    }
                    unchanged++;
                }
            }
            for (SourceFact fact : listing.sources()) {
                boolean sameRow = Objects.equals(fact.stockMasterRowId(), row.getRowId());
                // 만든 행을 가리키는 동안은 CREATED 를 지킨다 — 언제 생긴 행인지 남기려고.
                SourceMatchStatus status = isNew || (sameRow && fact.matchStatus() == SourceMatchStatus.CREATED)
                    ? SourceMatchStatus.CREATED : SourceMatchStatus.MATCHED;
                if (!sameRow || fact.matchStatus() != status) {
                    sourceUpdates.computeIfAbsent(new Target(row.getRowId(), status), t -> new ArrayList<>())
                        .add(fact.rowId());
                }
            }
        }
        // 어느 소스에도 활성으로 없는 종목(상장폐지 · 심볼 변경 등). 보유 · 관심 연결 보호를 위해 행은 남긴다.
        plan.deactivations().forEach(StockMaster::deactivate);
        int sourcesUpdated = write(sourceUpdates);
        return new MarketOutcome(plan.activeBefore(), inserted, updated, plan.deactivations().size(), unchanged, ignored,
            sourcesUpdated);
    }

    /**
     * 계획 지문 — 적용 계획(추가 새 값 · 수정 대상 행과 새 값 · 비활성 대상 행)을 한 줄씩 만들어 정렬한 뒤 SHA-256.
     * 같은 원천 · 같은 종목 마스터면 언제 계산해도 같다(시각 같은 비결정 값은 넣지 않는다). 원천 대사 갱신은 넣지 않는다.
     */
    static String hash(StockMarket market, List<Decision> decisions, List<StockMaster> deactivations) {
        List<String> lines = new ArrayList<>();
        for (Decision d : decisions) {
            if (d.kind() == Kind.INSERT) {
                lines.add(line("I", values(d.listing().values())));
            } else if (d.kind() == Kind.UPDATE) {
                lines.add(line("U", d.row().getRowId(), values(d.listing().values())));
            }
        }
        for (StockMaster stock : deactivations) {
            lines.add(line("D", stock.getRowId(), stock.getSymbol()));
        }
        lines.sort(null);
        StringBuilder text = new StringBuilder("M").append(SEP).append(market.name());
        lines.forEach(l -> text.append('\n').append(l));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없다", e);
        }
    }

    /** 칸 구분 — 값 안에 나올 일이 없는 제어 문자. null 은 따로 표시해 빈 문자열과 가른다. */
    private static final char SEP = '\u001F';
    private static final String NULL = "\u0000";

    private static Object[] values(StockMasterValues v) {
        return new Object[] {v.symbol(), v.standardCode(), v.nameKr(), v.nameSource(), v.nameEn(), v.securityType(),
            v.currency(), v.exchangeCode(), v.priceDecimals(), v.nxtTradable()};
    }

    private static String line(String kind, Object... parts) {
        StringBuilder sb = new StringBuilder(kind);
        for (Object part : parts) {
            if (part instanceof Object[] nested) {
                for (Object p : nested) {
                    sb.append(SEP).append(p == null ? NULL : p.toString());
                }
            } else {
                sb.append(SEP).append(part == null ? NULL : part.toString());
            }
        }
        return sb.toString();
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

    /** 상장 하나에 대한 결정. */
    enum Kind { INSERT, UPDATE, UNCHANGED, IGNORED }

    /**
     * @param row     대상 종목 마스터 행(계산한 트랜잭션에서 읽은 것). INSERT 는 null
     * @param changes UPDATE 일 때 바뀌는 칸의 DB 칼럼명
     */
    record Decision(Kind kind, ListingPlanner.Listing listing, StockMaster row, List<String> changes) {
    }

    /**
     * 시장 하나의 적용 계획 — 쓰기 전에 보류를 판정하려고 낸다. {@code deactivations} · 결정의 행은 계산한 트랜잭션에서 읽은
     * 것이라 그 밖에서는 값만 읽는다.
     *
     * @param activeBefore 계획 전 그 시장의 활성(삭제 아님) 행 수
     * @param planHash     계획 지문(SHA-256 hex)
     */
    public record MarketPlan(StockMarket market, int activeBefore, List<Decision> decisions,
                             List<StockMaster> deactivations, String planHash) {
        public int inserted() {
            return count(Kind.INSERT);
        }

        public int updated() {
            return count(Kind.UPDATE);
        }

        public int deactivated() {
            return deactivations.size();
        }

        /** 추가 · 수정 · 비활성이 하나라도 있는가. */
        public boolean hasChanges() {
            return inserted() > 0 || updated() > 0 || deactivated() > 0;
        }

        /** 판정에 필요한 숫자와 지문만 남긴 요약 — 결정 목록과 종목 마스터 행을 물지 않는다. */
        public MarketSummary summary() {
            // 상장마다 결정이 하나씩 나오므로 결정이 없으면 상장 목록이 빈 것이다.
            return new MarketSummary(market, activeBefore, inserted(), updated(), deactivated(), planHash,
                decisions.isEmpty());
        }

        List<Decision> of(Kind kind) {
            return decisions.stream().filter(d -> d.kind() == kind).toList();
        }

        private int count(Kind kind) {
            return (int) decisions.stream().filter(d -> d.kind() == kind).count();
        }
    }

    /**
     * 시장 계획의 요약 — 모든 시장의 판정이 끝날 때까지 들고 있어도 되는 크기다.
     *
     * @param activeBefore 계획 전 그 시장의 활성(삭제 아님) 행 수
     * @param planHash     계획 지문(SHA-256 hex)
     * @param emptyListing 상장 목록이 비었는가 — 그러면 계획은 활성 행 전부 비활성뿐이다
     */
    public record MarketSummary(StockMarket market, int activeBefore, int inserted, int updated, int deactivated,
                                String planHash, boolean emptyListing) {
    }

    /**
     * 승인 반영 결과.
     *
     * @param plan    트랜잭션 안에서 다시 계산한 계획
     * @param outcome 반영했으면 결과. 지문이 달라 쓰지 않았으면 비어 있다
     */
    public record ApprovalApply(MarketPlan plan, Optional<MarketOutcome> outcome) {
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
