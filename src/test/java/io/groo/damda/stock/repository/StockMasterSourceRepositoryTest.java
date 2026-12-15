package io.groo.damda.stock.repository;

import io.groo.core.type.YNType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.repository.StockMasterRepository.MatchKey;
import io.groo.damda.stock.repository.StockMasterSourceRepository.StatusCount;
import io.groo.damda.stock.repository.StockMasterSourceRepository.SyncState;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * 원천 리포지토리 슬라이스 — H2 실제 SQL 로 대조 조회 · last_seen_date 일괄 갱신 · 요약 집계를 본다.
 * 원천 대사가 쓰는 종목 마스터 키 투영도 여기서 함께 본다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        StockMasterSourceQueryDslRepository.class, StockMasterQueryDslRepository.class})
@ActiveProfiles("test")
class StockMasterSourceRepositoryTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    @Autowired private TestEntityManager em;
    @Autowired private StockMasterSourceRepository repository;
    @Autowired private StockMasterRepository stockMasterRepository;

    private StockMasterSource persist(MasterFile file, String market, String symbol, SourceMatchStatus status,
                                      LocalDate lastSeen) {
        SourceRecord record = new SourceRecord(market, symbol, null, "이름", "NAME", "2", "USD", Map.of("Symbol", symbol));
        return repository.save(StockMasterSource.create(file, record, symbol.replace('.', '/'), "{\"Symbol\":\"" + symbol + "\"}",
            "h".repeat(64), null, status, lastSeen));
    }

    @Test
    @DisplayName("대조용 투영 — 그 파일의 행을 비활성 · 삭제분까지 payload 없이, 전체 수")
    void findsSyncStatesByFile() {
        StockMasterSource aapl = persist(MasterFile.KIS_NAS, "NAS", "AAPL", SourceMatchStatus.MATCHED, TODAY);
        StockMasterSource gone = persist(MasterFile.KIS_NAS, "NAS", "BRK.B", SourceMatchStatus.UNMATCHED, TODAY);
        gone.deactivate();
        StockMasterSource deleted = persist(MasterFile.KIS_NAS, "NAS", "DEL", SourceMatchStatus.UNMATCHED, TODAY);
        ReflectionTestUtils.setField(deleted, "isDeleted", YNType.Y);
        persist(MasterFile.NH_OVERSEAS, "NQQ", "AAPL", SourceMatchStatus.MATCHED, TODAY);
        em.flush();
        em.clear();

        assertThat(repository.findSyncStates(MasterFile.KIS_NAS))
            .extracting(SyncState::rowId, SyncState::key, SyncState::matchSymbol, SyncState::payloadHash,
                SyncState::matchStatus, SyncState::active, SyncState::deleted)
            .containsExactlyInAnyOrder(
                tuple(aapl.getRowId(), "NAS:AAPL", "AAPL", "h".repeat(64), SourceMatchStatus.MATCHED, true, false),
                tuple(gone.getRowId(), "NAS:BRK.B", "BRK/B", "h".repeat(64), SourceMatchStatus.UNMATCHED, false, false),
                tuple(deleted.getRowId(), "NAS:DEL", "DEL", "h".repeat(64), SourceMatchStatus.UNMATCHED, true, true));
        assertThat(repository.countAll()).isEqualTo(4);
    }

    @Test
    @DisplayName("id 로 엔티티 읽기 · 고친 엔티티만 내려 보내고 떼어내기")
    void findsByRowIdsAndDetaches() {
        StockMasterSource a = persist(MasterFile.KIS_NAS, "NAS", "A", SourceMatchStatus.MATCHED, TODAY);
        StockMasterSource b = persist(MasterFile.KIS_NAS, "NAS", "B", SourceMatchStatus.MATCHED, TODAY);
        StockMasterSource c = persist(MasterFile.KIS_NAS, "NAS", "C", SourceMatchStatus.MATCHED, TODAY);
        em.flush();
        em.clear();

        List<StockMasterSource> loaded = repository.findAllByRowIdIn(List.of(a.getRowId(), c.getRowId()));
        assertThat(loaded).extracting(StockMasterSource::getSourceSymbol).containsExactlyInAnyOrder("A", "C");
        assertThat(repository.findAllByRowIdIn(List.of())).isEmpty();

        StockMasterSource other = em.find(StockMasterSource.class, b.getRowId());
        loaded.forEach(StockMasterSource::deactivate);
        repository.flushAndDetach(loaded);

        assertThat(loaded).noneMatch(em.getEntityManager()::contains);
        assertThat(em.getEntityManager().contains(other)).isTrue(); // 다른 엔티티는 그대로 붙어 있다
        em.clear();
        assertThat(em.find(StockMasterSource.class, a.getRowId()).isActive()).isFalse();
        assertThat(em.find(StockMasterSource.class, b.getRowId()).isActive()).isTrue();
    }

    @Test
    @DisplayName("활성 원천 키셋 읽기 — rowId 다음부터 오름차순 limit 건, 비활성 · 삭제 · 다른 파일은 뺀다")
    void readsActiveRowsByKeyset() {
        StockMasterSource a = persist(MasterFile.KIS_NAS, "NAS", "A", SourceMatchStatus.MATCHED, TODAY);
        persist(MasterFile.KIS_NAS, "NAS", "OFF", SourceMatchStatus.MATCHED, TODAY).deactivate();
        StockMasterSource b = persist(MasterFile.KIS_NAS, "NAS", "B", SourceMatchStatus.MATCHED, TODAY);
        persist(MasterFile.KIS_NYS, "NYS", "X", SourceMatchStatus.MATCHED, TODAY);
        StockMasterSource c = persist(MasterFile.KIS_NAS, "NAS", "C", SourceMatchStatus.MATCHED, TODAY);
        em.flush();
        em.clear();

        assertThat(repository.findActiveRows(MasterFile.KIS_NAS, null, 2))
            .extracting(StockMasterSourceRepository.SourceRow::rowId).containsExactly(a.getRowId(), b.getRowId());
        assertThat(repository.findActiveRows(MasterFile.KIS_NAS, b.getRowId(), 2))
            .singleElement().satisfies(r -> {
                assertThat(r.rowId()).isEqualTo(c.getRowId());
                assertThat(r.payload()).isEqualTo("{\"Symbol\":\"C\"}");
            });
    }

    @Test
    @DisplayName("markSeen — 그 파일의 활성 행 중 오늘보다 앞선 것만 오늘로 올린다")
    void marksSeen() {
        StockMasterSource old = persist(MasterFile.KIS_NAS, "NAS", "OLD", SourceMatchStatus.MATCHED, TODAY.minusDays(3));
        StockMasterSource gone = persist(MasterFile.KIS_NAS, "NAS", "GONE", SourceMatchStatus.MATCHED, TODAY.minusDays(3));
        StockMasterSource other = persist(MasterFile.KIS_NYS, "NYS", "OTHER", SourceMatchStatus.MATCHED, TODAY.minusDays(3));
        em.flush();
        gone.deactivate(); // 엔티티 변경이 markSeen 의 flush 로 먼저 내려가야 한다

        long updated = repository.markSeen(MasterFile.KIS_NAS, TODAY);
        em.clear();

        assertThat(updated).isEqualTo(1);
        assertThat(em.find(StockMasterSource.class, old.getRowId()).getLastSeenDate()).isEqualTo(TODAY);
        StockMasterSource goneAfter = em.find(StockMasterSource.class, gone.getRowId());
        assertThat(goneAfter.isActive()).isFalse();
        assertThat(goneAfter.getLastSeenDate()).isEqualTo(TODAY.minusDays(3));
        assertThat(em.find(StockMasterSource.class, other.getRowId()).getLastSeenDate()).isEqualTo(TODAY.minusDays(3));
    }

    @Test
    @DisplayName("요약 집계 — (소스, 상태, 활성) 별 수, 활성 대사 심볼을 파일 · 시장으로 거른다")
    void summaries() {
        persist(MasterFile.KIS_NAS, "NAS", "AAPL", SourceMatchStatus.MATCHED, TODAY);
        persist(MasterFile.KIS_NAS, "NAS", "NEW", SourceMatchStatus.UNMATCHED, TODAY);
        persist(MasterFile.NH_OVERSEAS, "NYY", "BRK.B", SourceMatchStatus.MATCHED, TODAY);
        persist(MasterFile.NH_OVERSEAS, "HKG", "00700", SourceMatchStatus.MATCHED, TODAY);
        persist(MasterFile.NH_OVERSEAS, "ZZZ", "X", SourceMatchStatus.IGNORED, TODAY).deactivate();
        em.flush();
        em.clear();

        assertThat(repository.countByStatus())
            .extracting(StatusCount::source, StatusCount::status, StatusCount::active, StatusCount::count)
            .containsExactlyInAnyOrder(
                tuple(MasterSource.KIS, SourceMatchStatus.MATCHED, true, 1L),
                tuple(MasterSource.KIS, SourceMatchStatus.UNMATCHED, true, 1L),
                tuple(MasterSource.NH, SourceMatchStatus.MATCHED, true, 2L),
                tuple(MasterSource.NH, SourceMatchStatus.IGNORED, false, 1L));
        assertThat(repository.findActiveMatchSymbols(List.of(MasterFile.KIS_NAS), null))
            .containsExactlyInAnyOrder("AAPL", "NEW");
        assertThat(repository.findActiveMatchSymbols(List.of(MasterFile.NH_OVERSEAS), Set.of("NYY", "ZZZ")))
            .containsExactly("BRK/B");
    }

    @Test
    @DisplayName("종목 마스터 키 투영 — 국가로 거르고 비활성 · 삭제 행은 뺀다")
    void stockMasterMatchKeys() {
        StockMaster aapl = em.persist(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(StockMarket.NAS, "AAPL",
            null, "NASAAPL", "애플", "APPLE", StockSecurityType.STOCK, "USD")));
        StockMaster gone = em.persist(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(StockMarket.NYS, "GONE",
            null, null, "없음", null, StockSecurityType.STOCK, "USD")));
        gone.deactivate();
        em.persist(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(StockMarket.KOSPI, "005930",
            null, null, "삼성전자", null, StockSecurityType.STOCK, "KRW")));
        em.flush();
        em.clear();

        assertThat(stockMasterRepository.findAllActiveMatchKeysByCountryCodeIn(Set.of("US")))
            .containsExactly(new MatchKey(aapl.getRowId(), "US", StockMarket.NAS, "AAPL", StockSecurityType.STOCK, "KIS"));
        assertThat(stockMasterRepository.findAllActiveMatchKeysByCountryCodeIn(Set.of())).isEmpty();
    }
}
