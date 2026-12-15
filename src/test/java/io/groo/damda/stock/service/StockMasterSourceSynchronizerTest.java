package io.groo.damda.stock.service;

import io.groo.core.time.ServiceClock;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterRepository.MatchKey;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository.StatusCount;
import io.groo.damda.stock.repository.StockMasterSourceRepository.SyncState;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 원천 동기화 diff — 넣기 · 해시가 바뀐 행만 고치기 · 사라진 행 비활성 · 빈 파일 방어 · 그림자 대사 기록.
 *
 * <p>날마다 수만 행을 다루므로 "안 바뀐 행은 손대지 않는다" 가 핵심이다. 빈 파일 하나로 전 행이 비활성이 되면
 * 원천 기록이 통째로 망가진다.
 */
@ExtendWith(MockitoExtension.class)
class StockMasterSourceSynchronizerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);

    @Mock private StockMasterSourceRepository sourceRepository;
    @Mock private StockMasterRepository stockMasterRepository;
    @Spy private ServiceClock serviceClock = new ServiceClock("Asia/Seoul");
    @InjectMocks private StockMasterSourceSynchronizer synchronizer;

    private final MatchKey aapl = new MatchKey(100L, "US", StockMarket.NAS, "AAPL", StockSecurityType.STOCK, "KIS");

    @BeforeEach
    void setUp() {
        lenient().doReturn(TODAY).when(serviceClock).today();
    }

    private static SourceRecord record(String symbol, String name) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("Symbol", symbol);
        payload.put("English name", name);
        return new SourceRecord("NAS", symbol, null, null, name, "2", "USD", payload);
    }

    /** 어제 동기화로 들어간 행. */
    private static StockMasterSource stored(SourceRecord record, Long rowId, SourceMatchStatus status) {
        String json = "{\"Symbol\":\"" + record.sourceSymbol() + "\"}";
        StockMasterSource row = StockMasterSource.create(MasterFile.KIS_NAS, record, record.sourceSymbol(), json,
            StockMasterSourceSynchronizer.hash(record, payloadJson(record)), rowId, status, YESTERDAY);
        ReflectionTestUtils.setField(row, "rowId", rowId == null ? 9L : rowId + 1000);
        return row;
    }

    private static String payloadJson(SourceRecord record) {
        return "{\"Symbol\":\"" + record.sourceSymbol() + "\",\"English name\":\"" + record.nameEn() + "\"}";
    }

    /** 기존 행 — 대조는 투영으로, 고칠 행은 id 로 엔티티를 읽는다. */
    private void givenStored(StockMasterSource... rows) {
        List<SyncState> states = Arrays.stream(rows)
            .map(r -> new SyncState(r.getRowId(), r.getSourceMarket(), r.getSourceSymbol(), r.getMatchSymbol(),
                r.getPayloadHash(), r.getStockMasterRowId(), r.getMatchStatus(), r.isActive(), r.isDeleted()))
            .toList();
        given(sourceRepository.findSyncStates(MasterFile.KIS_NAS)).willReturn(states);
        lenient().when(sourceRepository.findAllByRowIdIn(anyCollection())).thenAnswer(inv -> {
            Collection<?> ids = inv.getArgument(0);
            return Arrays.stream(rows).filter(r -> ids.contains(r.getRowId())).toList();
        });
    }

    private void givenMaster(MatchKey... keys) {
        given(stockMasterRepository.findAllActiveMatchKeysByCountryCodeIn(anyCollection())).willReturn(List.of(keys));
    }

    @Test
    @DisplayName("처음 보는 레코드는 넣는다 — 대사 결과 · 정규화 심볼 · payload JSON · 오늘 날짜와 함께")
    void insertsNew() {
        givenMaster(aapl);
        givenStored();

        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS,
            List.of(record("AAPL", "APPLE INC"), record("ZZZZ", "NOBODY")), true);

        ArgumentCaptor<StockMasterSource> captor = ArgumentCaptor.forClass(StockMasterSource.class);
        verify(sourceRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        StockMasterSource saved = captor.getAllValues().get(0);
        assertThat(saved.getSource()).isEqualTo(MasterSource.KIS);
        assertThat(saved.getMasterFile()).isEqualTo(MasterFile.KIS_NAS);
        assertThat(saved.getMatchSymbol()).isEqualTo("AAPL");
        assertThat(saved.getStockMasterRowId()).isEqualTo(100L);
        assertThat(saved.getMatchStatus()).isEqualTo(SourceMatchStatus.MATCHED);
        assertThat(saved.getPayload()).isEqualTo("{\"Symbol\":\"AAPL\",\"English name\":\"APPLE INC\"}");
        assertThat(saved.getPayloadHash()).hasSize(64);
        assertThat(saved.getLastSeenDate()).isEqualTo(TODAY);
        assertThat(saved.isActive()).isTrue();
        assertThat(captor.getAllValues().get(1).getMatchStatus()).isEqualTo(SourceMatchStatus.UNMATCHED);

        assertThat(result.inserted()).isEqualTo(2);
        assertThat(result.statuses()).containsEntry(SourceMatchStatus.MATCHED, 1).containsEntry(SourceMatchStatus.UNMATCHED, 1);
        verify(sourceRepository).markSeen(MasterFile.KIS_NAS, TODAY);
    }

    @Test
    @DisplayName("해시 · 대사 결과가 그대로면 건드리지 않는다 — last_seen_date 는 리포지토리가 한 문장으로 올린다")
    void keepsUnchanged() {
        SourceRecord apple = record("AAPL", "APPLE INC");
        StockMasterSource row = stored(apple, 100L, SourceMatchStatus.MATCHED);
        givenMaster(aapl);
        givenStored(row);

        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS, List.of(apple), true);

        assertThat(result.unchanged()).isEqualTo(1);
        assertThat(result.hasChanges()).isFalse();
        assertThat(row.getLastSeenDate()).isEqualTo(YESTERDAY);
        verify(sourceRepository, never()).save(any());
        verify(sourceRepository).markSeen(MasterFile.KIS_NAS, TODAY);
    }

    @Test
    @DisplayName("새 경로(그림자 대사 끔) — 종목 마스터를 읽지 않고, 있던 행은 자기 대사 결과를 지키고, 새 행은 UNMATCHED 로 넣는다")
    void withoutShadowMatchKeepsStoredMatch() {
        SourceRecord apple = record("AAPL", "APPLE INC");
        StockMasterSource row = stored(apple, 100L, SourceMatchStatus.CREATED);
        givenStored(row);

        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS,
            List.of(apple, record("MSFT", "MICROSOFT")), false);

        verifyNoInteractions(stockMasterRepository);
        assertThat(result.unchanged()).isEqualTo(1);
        assertThat(result.inserted()).isEqualTo(1);
        assertThat(row.getStockMasterRowId()).isEqualTo(100L);
        assertThat(row.getMatchStatus()).isEqualTo(SourceMatchStatus.CREATED);
        ArgumentCaptor<StockMasterSource> captor = ArgumentCaptor.forClass(StockMasterSource.class);
        verify(sourceRepository).save(captor.capture());
        assertThat(captor.getValue().getMatchStatus()).isEqualTo(SourceMatchStatus.UNMATCHED);
        assertThat(captor.getValue().getStockMasterRowId()).isNull();
        assertThat(result.statuses()).containsEntry(SourceMatchStatus.CREATED, 1).containsEntry(SourceMatchStatus.UNMATCHED, 1);
    }

    @Test
    @DisplayName("필드 값이 바뀌면(해시가 다르면) 고친다")
    void updatesOnHashChange() {
        StockMasterSource row = stored(record("AAPL", "APPLE INC"), 100L, SourceMatchStatus.MATCHED);
        givenMaster(aapl);
        givenStored(row);

        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS, List.of(record("AAPL", "APPLE INC.")), true);

        assertThat(result.updated()).isEqualTo(1);
        assertThat(row.getNameEn()).isEqualTo("APPLE INC.");
        assertThat(row.getPayload()).contains("APPLE INC.");
        assertThat(row.getLastSeenDate()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("값은 그대로여도 대사 결과가 바뀌면 고친다 — 종목 마스터 쪽 행이 생겼다")
    void updatesOnMatchChange() {
        SourceRecord apple = record("AAPL", "APPLE INC");
        StockMasterSource row = stored(apple, null, SourceMatchStatus.UNMATCHED);
        givenMaster(aapl);
        givenStored(row);

        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS, List.of(apple), true);

        assertThat(result.updated()).isEqualTo(1);
        assertThat(row.getMatchStatus()).isEqualTo(SourceMatchStatus.MATCHED);
        assertThat(row.getStockMasterRowId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("오늘 파일에 없는 행은 비활성으로 돌리고, 다시 나타나면 되살린다 — 지우지 않는다")
    void deactivatesAndReactivates() {
        SourceRecord apple = record("AAPL", "APPLE INC");
        SourceRecord gone = record("GONE", "GONE CORP");
        StockMasterSource appleRow = stored(apple, 100L, SourceMatchStatus.MATCHED);
        StockMasterSource goneRow = stored(gone, null, SourceMatchStatus.UNMATCHED);
        givenMaster(aapl);
        givenStored(appleRow, goneRow);

        StockMasterSourceSyncResult first = synchronizer.sync(MasterFile.KIS_NAS, List.of(apple), true);

        assertThat(first.deactivated()).isEqualTo(1);
        assertThat(goneRow.isActive()).isFalse();
        assertThat(goneRow.getLastSeenDate()).isEqualTo(YESTERDAY);

        givenStored(appleRow, goneRow); // 다음 날 — 비활성으로 내려간 상태를 다시 읽는다
        StockMasterSourceSyncResult second = synchronizer.sync(MasterFile.KIS_NAS, List.of(apple, gone), true);

        assertThat(second.updated()).isEqualTo(1);
        assertThat(second.deactivated()).isZero();
        assertThat(goneRow.isActive()).isTrue();
        assertThat(goneRow.getLastSeenDate()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("지운 행은 되살리지도 비활성으로 돌리지도 않는다")
    void leavesDeletedRows() {
        SourceRecord apple = record("AAPL", "APPLE INC.");
        StockMasterSource deleted = stored(record("AAPL", "APPLE INC"), 100L, SourceMatchStatus.MATCHED);
        ReflectionTestUtils.setField(deleted, "isDeleted", io.groo.core.type.YNType.Y);
        givenMaster(aapl);
        givenStored(deleted);

        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS, List.of(apple), true);

        assertThat(result.unchanged()).isEqualTo(1);
        assertThat(deleted.getNameEn()).isEqualTo("APPLE INC");
        verify(sourceRepository, never()).save(any());
    }

    @Test
    @DisplayName("빈 파일이면 아무것도 하지 않는다 — 비정상 응답 하나로 전 행이 비활성이 되면 안 된다")
    void emptyFileKeepsData() {
        StockMasterSourceSyncResult result = synchronizer.sync(MasterFile.KIS_NAS, List.of(), true);

        assertThat(result.failed()).isTrue();
        verifyNoInteractions(sourceRepository, stockMasterRepository);
    }

    @Test
    @DisplayName("같은 값이면 같은 해시, 승격 칸 하나만 달라도 다른 해시")
    void hashIsStable() {
        SourceRecord a = record("AAPL", "APPLE INC");
        String json = payloadJson(a);

        assertThat(StockMasterSourceSynchronizer.hash(a, json)).isEqualTo(StockMasterSourceSynchronizer.hash(a, json));
        SourceRecord otherCurrency = new SourceRecord("NAS", "AAPL", null, null, "APPLE INC", "2", "KRW", a.payload());
        assertThat(StockMasterSourceSynchronizer.hash(otherCurrency, json))
            .isNotEqualTo(StockMasterSourceSynchronizer.hash(a, json));
    }

    @Test
    @DisplayName("요약 한 줄 — 소스 · 상태별 건수, 신규 후보, 미국 티커 중복 · 합집합")
    void summarize() {
        given(sourceRepository.countByStatus()).willReturn(List.of(
            new StatusCount(MasterSource.KIS, SourceMatchStatus.MATCHED, true, 10),
            new StatusCount(MasterSource.KIS, SourceMatchStatus.UNMATCHED, true, 2),
            new StatusCount(MasterSource.KIS, SourceMatchStatus.MATCHED, false, 3),
            new StatusCount(MasterSource.NH, SourceMatchStatus.IGNORED, true, 1)));
        given(sourceRepository.findActiveMatchSymbols(anyCollection(), isNull()))
            .willReturn(List.of("AAPL", "BRK/B", "SPY"));
        given(sourceRepository.findActiveMatchSymbols(eq(List.of(MasterFile.NH_OVERSEAS)), anyCollection()))
            .willReturn(new ArrayList<>(List.of("AAPL", "BRK/B", "XYZ", "XYZ")));

        String line = synchronizer.summarize();

        assertThat(line)
            .contains("KIS {MATCHED=10, UNMATCHED=2} 비활성=3")
            .contains("NH {IGNORED=1} 비활성=0")
            .contains("신규후보(활성 UNMATCHED) KIS=2 NH=0")
            .contains("미국 티커 KIS=3(중복 0) NH=3(중복 1) 합집합=4 교집합=2");
        synchronizer.logSummary();
    }
}
