package io.groo.damda.stock.service;

import io.groo.core.time.ServiceClock;
import io.groo.core.type.YNType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.config.StockMasterSyncHoldProperties;
import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.repository.StockMasterQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterSourceQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.repository.StockMasterSyncHoldQueryDslRepository;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.support.time.UtcClockTestConfig;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 원천 동기화 · 파생 읽기를 덩어리로 나눈 경계 — H2 실제 SQL 로 본다.
 *
 * <p>덩어리(동기화 500 · 파생 읽기 2,000)를 나눌 때 흔한 사고는 경계에서 한 건을 빠뜨리거나 두 번 세는 것이다.
 * 경계 바로 위 · 아래 건수로 추가 · 수정 · 비활성 수와 DB 최종 상태를 본다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        StockMasterSourceQueryDslRepository.class, StockMasterQueryDslRepository.class,
        StockMasterDerivationWriter.class, StockMasterDeriver.class, StockMasterHoldJudge.class,
        StockMasterSyncHoldService.class, StockMasterSyncHoldQueryDslRepository.class,
        StockMasterSyncHoldProperties.class, UtcClockTestConfig.class})
@ActiveProfiles("test")
class StockMasterSourceChunkTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 15);
    private static final LocalDate DAY2 = DAY1.plusDays(1);

    @Autowired private TestEntityManager em;
    @Autowired private StockMasterSourceRepository sourceRepository;
    @Autowired private StockMasterDeriver deriver;

    private LocalDate today = DAY1;
    private StockMasterSourceSynchronizer synchronizer;

    @BeforeEach
    void setUp() {
        ServiceClock clock = new ServiceClock("Asia/Seoul") {
            @Override
            public LocalDate today() {
                return today;
            }
        };
        synchronizer = new StockMasterSourceSynchronizer(sourceRepository, clock);
    }

    private static SourceRecord record(String symbol, String name) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("Symbol", symbol);
        payload.put("English name", name);
        return new SourceRecord("NAS", symbol, null, null, name, "2", "USD", payload);
    }

    private static List<SourceRecord> records(String prefix, int count, String name) {
        return IntStream.range(0, count).mapToObj(i -> record(prefix + i, name)).toList();
    }

    private StockMasterSourceSyncResult sync(List<SourceRecord> records) {
        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS, records);
        // 덩어리마다 떼어냈으니 영속성 컨텍스트에 원천 엔티티가 남지 않아야 한다.
        assertThat(em.getEntityManager().unwrap(Session.class).getStatistics().getEntityCount()).isZero();
        em.clear();
        return result;
    }

    private Map<String, StockMasterSource> stored() {
        return em.getEntityManager()
            .createQuery("select s from StockMasterSource s where s.masterFile = :file", StockMasterSource.class)
            .setParameter("file", MasterFile.KIS_NAS)
            .getResultList().stream()
            .collect(Collectors.toMap(StockMasterSource::getSourceSymbol, Function.identity()));
    }

    @ParameterizedTest(name = "{0}건")
    @ValueSource(ints = {500, 501})
    @DisplayName("덩어리 경계 — 추가 · 수정 · 비활성 수와 DB 최종 상태, 안 바뀐 행은 감사 시각도 그대로")
    void chunkBoundary(int n) {
        List<SourceRecord> day1 = new ArrayList<>();
        day1.addAll(records("U", n, "OLD"));
        day1.addAll(records("D", n, "GONE"));
        day1.addAll(records("K", 3, "KEEP"));

        StockMasterSourceSyncResult first = sync(day1);
        assertThat(first.inserted()).isEqualTo(2 * n + 3);
        Map<String, LocalDateTime> keptModifyAt = stored().values().stream()
            .filter(s -> s.getSourceSymbol().startsWith("K"))
            .collect(Collectors.toMap(StockMasterSource::getSourceSymbol, StockMasterSource::getModifyAt));
        em.clear();

        today = DAY2;
        List<SourceRecord> day2 = new ArrayList<>();
        day2.addAll(records("U", n, "NEW"));
        day2.addAll(records("K", 3, "KEEP"));
        day2.addAll(records("N", n, "ADDED"));
        StockMasterSourceSyncResult second = sync(day2);

        assertThat(second.inserted()).isEqualTo(n);
        assertThat(second.updated()).isEqualTo(n);
        assertThat(second.deactivated()).isEqualTo(n);
        assertThat(second.unchanged()).isEqualTo(3);

        Map<String, StockMasterSource> rows = stored();
        assertThat(rows).hasSize(3 * n + 3);
        for (int i = 0; i < n; i++) {
            StockMasterSource u = rows.get("U" + i);
            assertThat(u.getNameEn()).isEqualTo("NEW");
            assertThat(u.getPayload()).contains("NEW");
            assertThat(u.getLastSeenDate()).isEqualTo(DAY2);
            StockMasterSource d = rows.get("D" + i);
            assertThat(d.isActive()).isFalse();
            assertThat(d.getLastSeenDate()).isEqualTo(DAY1);
            StockMasterSource added = rows.get("N" + i);
            assertThat(added.isActive()).isTrue();
            assertThat(added.getMatchStatus()).isEqualTo(SourceMatchStatus.UNMATCHED);
        }
        keptModifyAt.forEach((symbol, modifyAt) -> {
            StockMasterSource kept = rows.get(symbol);
            assertThat(kept.getModifyAt()).isEqualTo(modifyAt);
            assertThat(kept.getLastSeenDate()).isEqualTo(DAY2); // markSeen 이 한 문장으로 올린다
        });
    }

    @Test
    @DisplayName("지운 행은 되살리지 않고, 비활성 행이 다시 나타나면 되살린다")
    void deletedStaysAndInactiveRevives() {
        sync(List.of(record("DEL", "OLD"), record("BACK", "OLD"), record("STAY", "OLD")));
        Map<String, StockMasterSource> rows = stored();
        StockMasterSource deleted = rows.get("DEL");
        ReflectionTestUtils.setField(deleted, "isDeleted", YNType.Y);
        rows.get("BACK").deactivate();
        em.flush();
        em.clear();

        today = DAY2;
        StockMasterSourceSyncResult result = sync(List.of(record("DEL", "NEW"), record("BACK", "OLD"),
            record("STAY", "OLD")));

        assertThat(result.updated()).isEqualTo(1);
        assertThat(result.unchanged()).isEqualTo(2);
        assertThat(result.deactivated()).isZero();
        rows = stored();
        assertThat(rows.get("DEL").isDeleted()).isTrue();
        assertThat(rows.get("DEL").getNameEn()).isEqualTo("OLD");
        assertThat(rows.get("BACK").isActive()).isTrue();
        assertThat(rows.get("BACK").getLastSeenDate()).isEqualTo(DAY2);
    }

    @ParameterizedTest(name = "활성 {0}건")
    @ValueSource(ints = {2_000, 2_001})
    @DisplayName("파생 키셋 읽기 — 경계에서 빠뜨리거나 겹치지 않고 rowId 순서를 지킨다")
    void keysetReadBoundary(int n) {
        List<SourceRecord> all = new ArrayList<>(records("A", n, "ACTIVE"));
        all.addAll(records("Z", 5, "OFF"));
        sync(all);
        // 섞여 있는 비활성 행은 읽지 않는다.
        stored().values().stream().filter(s -> s.getSourceSymbol().startsWith("Z")).forEach(StockMasterSource::deactivate);
        em.flush();
        em.clear();

        List<SourceFact> facts = new ArrayList<>();
        deriver.readFacts(MasterFile.KIS_NAS, facts);

        List<Long> expected = stored().values().stream()
            .filter(StockMasterSource::isActive)
            .map(StockMasterSource::getRowId)
            .sorted()
            .toList();
        assertThat(expected).hasSize(n);
        assertThat(facts).extracting(SourceFact::rowId).containsExactlyElementsOf(expected);
    }
}
