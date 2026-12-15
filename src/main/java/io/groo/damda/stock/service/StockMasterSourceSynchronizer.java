package io.groo.damda.stock.service;

import io.groo.core.time.ServiceClock;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository.StatusCount;
import io.groo.damda.stock.repository.StockMasterSourceRepository.SyncState;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.HexFormat;
import java.util.stream.Collectors;

/**
 * 마스터파일 1개의 원천 레코드를 {@code stock_master_source} 와 맞춘다.
 *
 * <p><b>종목 마스터는 건드리지 않는다.</b> 옛 경로에서는 새 대사 규칙으로 그림자 대사해 원천 행의
 * {@code stock_master_row_id} · {@code match_status} 에만 남긴다. 새 경로에서는 대사를 하지 않고 원천만 맞춘다 —
 * 실제 대사 · 마스터 반영은 17개 파일이 다 끝난 뒤 {@link StockMasterDeriver} 가 한다.
 *
 * <p>맞추는 방식은 {@link MasterFileSynchronizer} 와 같다 — 파일 하나당 트랜잭션 하나, (원천 시장, 원천 심볼) 키로 대조해
 * <b>달라진 행만</b> 고치고(값은 {@code payload_hash} 로 비교), 파일에서 사라진 행은 지우지 않고 비활성으로 돌린다.
 * 빈 파일이면 아무것도 하지 않는다 — 비정상 응답 하나에 전 행이 비활성이 되면 안 된다.
 * 파일에 있는 행의 {@code last_seen_date} 는 한 문장으로 올린다.
 *
 * <p><b>메모리</b> — 파일 하나가 4만 행 · 본문 수 MB 다. 기존 행은 payload 없는 투영으로만 대조하고, 고칠 행만
 * {@link #CHUNK_SIZE} 건씩 엔티티로 읽어 고친 뒤 flush 하고 떼어낸다. 파일 하나의 엔티티 · payload 를 트랜잭션 끝까지
 * 쥐고 있다가 개발 컨테이너(1GB)가 OOM 으로 죽은 적이 있다. 감사 칸은 엔티티 리스너가 채우므로 벌크 UPDATE 로 바꾸지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockMasterSourceSynchronizer {

    /** 해시 · payload 직렬화 전용. 맵은 넣은 순서대로 쓴다(LinkedHashMap) — 같은 파일 값이면 같은 문자열이 나온다. */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /** 추가 · 수정 · 비활성을 이만큼씩 모아 flush 하고 떼어낸다. */
    static final int CHUNK_SIZE = 500;

    private static final List<MasterFile> KIS_US_FILES = Arrays.stream(MasterFile.values())
        .filter(f -> f.getSource() == MasterSource.KIS && SourceMatcher.isUs(f, null))
        .toList();

    private final StockMasterSourceRepository sourceRepository;
    private final StockMasterRepository stockMasterRepository;
    private final ServiceClock serviceClock;

    /**
     * @param shadowMatch true 면 옛 경로 — 지금의 종목 마스터와 새 대사 규칙으로 그림자 대사해 대사 결과 칸에 적는다.
     *                    false 면 새 경로 — 대사는 17개 파일이 다 끝난 뒤 {@link StockMasterDeriver} 가 실제 결과로
     *                    적는다. 여기서는 기존 행의 대사 결과를 그대로 두고 새 행은 {@code UNMATCHED} 로 넣는다
     *                    (두 번 적으면 매일 값이 왔다 갔다 해 수정 이력이 쌓인다)
     */
    @Transactional
    public StockMasterSourceSyncResult sync(MasterFile file, List<SourceRecord> records, boolean shadowMatch) {
        if (records.isEmpty()) {
            log.warn("종목 원천 동기화 - 파일에 데이터 없음, 기존 데이터 유지: file={}", file);
            return StockMasterSourceSyncResult.failed(file);
        }
        LocalDate today = serviceClock.today();
        SourceMatcher matcher = shadowMatch
            ? SourceMatcher.of(
                stockMasterRepository.findAllActiveMatchKeysByCountryCodeIn(SourceMatcher.countriesFor(file)))
            : null;

        // 기존 행은 payload 없이 투영으로만 들고 있는다. 엔티티는 고칠 행만 덩어리로 읽는다.
        List<SyncState> existing = sourceRepository.findSyncStates(file);
        Map<String, SyncState> byKey = new HashMap<>(existing.size() * 2);
        for (SyncState state : existing) {
            byKey.put(state.key(), state);
        }

        Batch batch = new Batch(today);
        Map<SourceMatchStatus, Integer> statuses = new EnumMap<>(SourceMatchStatus.class);
        Set<String> fileKeys = new HashSet<>(records.size() * 2);
        for (SourceRecord record : records) {
            fileKeys.add(record.key());
            String matchSymbol = SourceMatcher.matchSymbol(file, record);
            SyncState state = byKey.get(record.key());
            SourceMatcher.Result match = matcher != null
                ? matcher.match(file, record, matchSymbol)
                : state == null ? SourceMatcher.Result.UNMATCHED
                : new SourceMatcher.Result(state.stockMasterRowId(), state.matchStatus());
            statuses.merge(match.status(), 1, Integer::sum);

            String payloadJson = JSON.writeValueAsString(record.payload());
            String hash = hash(record, payloadJson);
            if (state == null) {
                batch.insert(StockMasterSource.create(file, record, matchSymbol, payloadJson, hash,
                    match.stockMasterRowId(), match.status(), today));
            } else if (state.deleted()) {
                // 운영자가 지운 행은 되살리지 않는다. 유니크 키 때문에 새로 넣을 수도 없다.
                batch.tally.unchanged++;
            } else if (needsRefresh(state, matchSymbol, hash, match)) {
                batch.update(new Pending(state.rowId(), record, matchSymbol, payloadJson, hash, match));
            } else {
                // 그대로인 행 — 만든 JSON 은 여기서 버린다.
                batch.tally.unchanged++;
            }
        }
        batch.flushInserts();
        batch.flushUpdates();

        for (SyncState state : existing) {
            if (state.deleted() || !state.active() || fileKeys.contains(state.key())) {
                continue;
            }
            batch.deactivate(state.rowId());
        }
        batch.flushDeactivations();
        sourceRepository.markSeen(file, today);

        Tally tally = batch.tally;
        StockMasterSourceSyncResult result = new StockMasterSourceSyncResult(file, false,
            tally.inserted, tally.updated, tally.deactivated, tally.unchanged, Map.copyOf(statuses));
        if (result.hasChanges()) {
            log.info("종목 원천 동기화 변경: file={}, 추가={}, 수정={}, 비활성={}, 대사={}",
                file, tally.inserted, tally.updated, tally.deactivated, statuses);
        } else {
            log.debug("종목 원천 동기화 변경 없음: file={}, 대상={}건, 대사={}", file, tally.unchanged, statuses);
        }
        return result;
    }

    /**
     * 투영만 보고 {@link StockMasterSource#refresh} 가 무언가를 바꿀지 가른다 — 판정 기준은 refresh 와 같다
     * (해시 · 대사 심볼 · 대사 결과 · 비활성에서 되살림). 실제 수정 여부는 엔티티의 refresh 반환값으로 센다.
     */
    static boolean needsRefresh(SyncState state, String matchSymbol, String hash, SourceMatcher.Result match) {
        return !Objects.equals(state.payloadHash(), hash)
            || !Objects.equals(state.matchSymbol(), matchSymbol)
            || state.matchStatus() != match.status()
            || !Objects.equals(state.stockMasterRowId(), match.stockMasterRowId())
            || !state.active();
    }

    /** 동기화 한 번이 끝난 뒤 전체 대사 요약을 INFO 한 줄로 남긴다. */
    @Transactional(readOnly = true)
    public void logSummary() {
        log.info(summarize());
    }

    /**
     * 요약 한 줄 — 소스 · 상태별 활성 건수와 비활성 수, 새 규칙이 만들 행 후보(활성 UNMATCHED), 미국 티커 중복 · 합집합.
     *
     * <p>미국 티커 중복은 소스 안에서 같은 대사 심볼이 둘 이상인 수다. 0 이 아니면 표기 정규화가 무언가를 합친 것이다.
     */
    String summarize() {
        Map<MasterSource, Map<SourceMatchStatus, Long>> active = new EnumMap<>(MasterSource.class);
        Map<MasterSource, Long> inactive = new EnumMap<>(MasterSource.class);
        for (StatusCount count : sourceRepository.countByStatus()) {
            if (count.active()) {
                active.computeIfAbsent(count.source(), s -> new EnumMap<>(SourceMatchStatus.class))
                    .merge(count.status(), count.count(), Long::sum);
            } else {
                inactive.merge(count.source(), count.count(), Long::sum);
            }
        }

        List<String> kisUs = sourceRepository.findActiveMatchSymbols(KIS_US_FILES, null);
        List<String> nhUs = sourceRepository.findActiveMatchSymbols(
            List.of(MasterFile.NH_OVERSEAS), SourceMatcher.NH_US_EXCHANGES);
        Set<String> kisSet = new HashSet<>(kisUs);
        Set<String> nhSet = new HashSet<>(nhUs);
        Set<String> union = new HashSet<>(kisSet);
        union.addAll(nhSet);
        long intersection = kisSet.stream().filter(nhSet::contains).count();

        String perSource = Arrays.stream(MasterSource.values())
            .map(s -> "%s %s 비활성=%d".formatted(s, active.getOrDefault(s, Map.of()), inactive.getOrDefault(s, 0L)))
            .collect(Collectors.joining(" | "));
        String wouldCreate = Arrays.stream(MasterSource.values())
            .map(s -> s + "=" + active.getOrDefault(s, Map.of()).getOrDefault(SourceMatchStatus.UNMATCHED, 0L))
            .collect(Collectors.joining(" "));
        return "종목 원천 대사 요약 — %s | 신규후보(활성 UNMATCHED) %s | 미국 티커 KIS=%d(중복 %d) NH=%d(중복 %d) 합집합=%d 교집합=%d"
            .formatted(perSource, wouldCreate,
                kisSet.size(), kisUs.size() - kisSet.size(), nhSet.size(), nhUs.size() - nhSet.size(),
                union.size(), intersection);
    }

    /** 승격 칸 + payload 의 SHA-256(hex). 승격 칸은 배열로 직렬화해 null 과 빈 값이 섞이지 않게 한다. */
    static String hash(SourceRecord record, String payloadJson) {
        String promoted = JSON.writeValueAsString(Arrays.asList(record.sourceMarket(), record.sourceSymbol(),
            record.standardCode(), record.nameKr(), record.nameEn(), record.sourceType(), record.currency()));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(promoted.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
            digest.update(payloadJson.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 은 모든 JVM 이 갖춰야 하는 알고리즘이라 여기 올 일이 없다.
            throw new IllegalStateException("SHA-256 을 쓸 수 없다", e);
        }
    }

    /** 고칠 행 하나 — 엔티티를 읽을 때까지 들고 있는 값. */
    private record Pending(Long rowId, SourceRecord record, String matchSymbol, String payloadJson, String hash,
                           SourceMatcher.Result match) {
    }

    /**
     * 추가 · 수정 · 비활성을 {@link #CHUNK_SIZE} 건씩 모아 처리한다. 덩어리마다 flush 하고 그 엔티티들만 떼어내
     * 영속성 컨텍스트에 파일 하나의 행이 다 쌓이지 않게 한다.
     */
    private final class Batch {
        private final LocalDate today;
        private final Tally tally = new Tally();
        private final List<StockMasterSource> inserts = new ArrayList<>(CHUNK_SIZE);
        private final List<Pending> updates = new ArrayList<>(CHUNK_SIZE);
        private final List<Long> deactivations = new ArrayList<>(CHUNK_SIZE);

        private Batch(LocalDate today) {
            this.today = today;
        }

        void insert(StockMasterSource row) {
            sourceRepository.save(row);
            tally.inserted++;
            inserts.add(row);
            if (inserts.size() >= CHUNK_SIZE) {
                flushInserts();
            }
        }

        void update(Pending pending) {
            updates.add(pending);
            if (updates.size() >= CHUNK_SIZE) {
                flushUpdates();
            }
        }

        void deactivate(Long rowId) {
            deactivations.add(rowId);
            if (deactivations.size() >= CHUNK_SIZE) {
                flushDeactivations();
            }
        }

        void flushInserts() {
            if (inserts.isEmpty()) {
                return;
            }
            sourceRepository.flushAndDetach(inserts);
            inserts.clear();
        }

        void flushUpdates() {
            if (updates.isEmpty()) {
                return;
            }
            Map<Long, StockMasterSource> rows = byRowId(updates.stream().map(Pending::rowId).toList());
            for (Pending p : updates) {
                StockMasterSource row = rows.get(p.rowId());
                if (row != null && row.refresh(p.record(), p.matchSymbol(), p.payloadJson(), p.hash(),
                    p.match().stockMasterRowId(), p.match().status(), today)) {
                    tally.updated++;
                } else {
                    tally.unchanged++;
                }
            }
            sourceRepository.flushAndDetach(rows.values());
            updates.clear();
        }

        void flushDeactivations() {
            if (deactivations.isEmpty()) {
                return;
            }
            Map<Long, StockMasterSource> rows = byRowId(deactivations);
            for (StockMasterSource row : rows.values()) {
                row.deactivate();
                tally.deactivated++;
            }
            sourceRepository.flushAndDetach(rows.values());
            deactivations.clear();
        }

        private Map<Long, StockMasterSource> byRowId(List<Long> rowIds) {
            Map<Long, StockMasterSource> rows = new HashMap<>(rowIds.size() * 2);
            for (StockMasterSource row : sourceRepository.findAllByRowIdIn(rowIds)) {
                rows.put(row.getRowId(), row);
            }
            return rows;
        }
    }

    private static final class Tally {
        private int inserted;
        private int updated;
        private int deactivated;
        private int unchanged;
    }
}
