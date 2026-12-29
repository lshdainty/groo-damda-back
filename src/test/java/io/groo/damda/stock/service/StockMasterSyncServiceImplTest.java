package io.groo.damda.stock.service;

import io.groo.damda.stock.client.MasterFileClient;
import io.groo.damda.stock.client.dto.FetchedMasterFile;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.exception.KisMasterFileException;
import io.groo.damda.stock.exception.MasterFileLayoutChangedException;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMasterSyncFileStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 전체 동기화 오케스트레이션 테스트.
 *
 * <p>파일마다 원천만 맞추고 17개 파일 뒤 파생을 한 번 돈다. 한 파일의 실패가 나머지 동기화 · 파생을 막으면 안 된다.
 * 결과는 회차 기록이 그대로 적으므로 파일별 상태 · 건수가 맞게 담기는지도 본다.
 */
@ExtendWith(MockitoExtension.class)
class StockMasterSyncServiceImplTest {

    private static final StockMasterSyncContext CONTEXT = new StockMasterSyncContext(StockMasterSyncTrigger.SCHEDULE, 1L);

    @Mock private MasterFileClient masterFileClient;
    @Mock private StockMasterSourceSynchronizer sourceSynchronizer;
    @Mock private StockMasterDeriver deriver;
    @InjectMocks private StockMasterSyncServiceImpl syncService;

    private final List<SourceRecord> sources = List.of(
        new SourceRecord("NAS", "AAPL", null, "애플", "APPLE INC", "2", "USD", Map.of()));
    private final FetchedMasterFile fetched = new FetchedMasterFile(sources, 1_234L, 2, 1);

    @Test
    @DisplayName("원천만 맞추고 17개 파일이 다 끝난 뒤 파생을 한 번 돈다 — 요약은 그 뒤 · 파일별 건수를 담는다")
    void syncsSourcesThenDerivesOnce() {
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(fetched);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 2, 1, 0, 3, Map.of()));
        StockMasterDeriveResult derived = StockMasterDeriveResult.ofSkipped();
        given(deriver.derive(CONTEXT)).willReturn(derived);

        StockMasterSyncReport report = syncService.syncAll(CONTEXT);

        assertThat(report.derive()).isSameAs(derived);
        assertThat(report.deriveError()).isNull();
        assertThat(report.files()).hasSize(MasterFile.values().length)
            .allSatisfy(r -> {
                assertThat(r.failed()).isFalse();
                assertThat(r.status()).isEqualTo(StockMasterSyncFileStatus.OK);
                assertThat(r.inserted()).isEqualTo(2);
                assertThat(r.updated()).isEqualTo(1);
                assertThat(r.unchanged()).isEqualTo(3);
                assertThat(r.recordCount()).isEqualTo(1);
                assertThat(r.brokenCount()).isEqualTo(2);
                assertThat(r.duplicateCount()).isEqualTo(1);
                assertThat(r.fileBytes()).isEqualTo(1_234L);
                assertThat(r.durationMs()).isNotNegative();
                assertThat(r.errorMessage()).isNull();
            });
        var order = inOrder(sourceSynchronizer, deriver);
        for (MasterFile file : MasterFile.values()) {
            order.verify(sourceSynchronizer).sync(file, sources);
        }
        order.verify(deriver).derive(CONTEXT);
        order.verify(sourceSynchronizer).logSummary();
    }

    @Test
    @DisplayName("받기 · 원천 동기화에 실패한 파일은 실패로 집계하고, 파생은 그래도 돈다(어제까지의 원천으로)")
    void failuresStillDerive() {
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(fetched);
        willThrow(new KisMasterFileException("다운로드 실패")).given(masterFileClient).fetch(MasterFile.KIS_NAS);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 0, 0, 0, 1, Map.of()));
        willThrow(new IllegalStateException("DB 오류"))
            .given(sourceSynchronizer).sync(eq(MasterFile.NH_DOMESTIC), anyList());
        willThrow(new IllegalStateException("파생 오류")).given(deriver).derive(CONTEXT);

        StockMasterSyncReport report = syncService.syncAll(CONTEXT);

        assertThat(report.files().stream().filter(StockMasterSyncResult::failed).map(StockMasterSyncResult::file))
            .containsExactlyInAnyOrder(MasterFile.KIS_NAS, MasterFile.NH_DOMESTIC);
        StockMasterSyncResult nas = result(report, MasterFile.KIS_NAS);
        assertThat(nas.status()).isEqualTo(StockMasterSyncFileStatus.FAILED);
        assertThat(nas.errorMessage()).isEqualTo("다운로드 실패");
        assertThat(nas.recordCount()).isNull();   // 받지도 못했다
        StockMasterSyncResult nhDomestic = result(report, MasterFile.NH_DOMESTIC);
        assertThat(nhDomestic.errorMessage()).isEqualTo("DB 오류");
        assertThat(nhDomestic.recordCount()).isEqualTo(1);   // 받기 · 파싱까지는 됐다
        assertThat(report.derive()).isNull();
        assertThat(report.deriveError()).isEqualTo("파생 오류");
        // 받지 못한 파일은 원천도 건드리지 않는다
        verify(sourceSynchronizer, never()).sync(eq(MasterFile.KIS_NAS), anyList());
        // 실패한 파일 뒤의 파일도 전부 동기화됐다.
        verify(sourceSynchronizer).sync(MasterFile.NH_OVERSEAS, sources);
        verify(deriver).derive(CONTEXT);
        verify(sourceSynchronizer).logSummary();
    }

    @Test
    @DisplayName("레코드 경계가 안 맞는 파일은 LAYOUT_CHANGED — 원천은 건드리지 않고 나머지는 계속")
    void layoutChangeIsRecordedSeparately() {
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(fetched);
        willThrow(new MasterFileLayoutChangedException("마스터파일 레코드 경계 불일치 — 구조 개정 확인 필요: file=NH_OVERSEAS"))
            .given(masterFileClient).fetch(MasterFile.NH_OVERSEAS);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 0, 0, 0, 1, Map.of()));
        given(deriver.derive(CONTEXT)).willReturn(StockMasterDeriveResult.ofSkipped());

        StockMasterSyncReport report = syncService.syncAll(CONTEXT);

        StockMasterSyncResult nh = result(report, MasterFile.NH_OVERSEAS);
        assertThat(nh.status()).isEqualTo(StockMasterSyncFileStatus.LAYOUT_CHANGED);
        assertThat(nh.errorMessage()).contains("구조 개정");
        assertThat(report.failedFileCount()).isEqualTo(1);
        verify(sourceSynchronizer, never()).sync(eq(MasterFile.NH_OVERSEAS), anyList());
    }

    @Test
    @DisplayName("빈 파일이라 원천 동기화가 손대지 않은 파일은 FAILED — 받은 건수는 남긴다")
    void emptyFileIsFailed() {
        FetchedMasterFile empty = new FetchedMasterFile(List.of(), 10L, 0, 0);
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(empty);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> StockMasterSourceSyncResult.failed(inv.getArgument(0)));
        given(deriver.derive(CONTEXT)).willReturn(StockMasterDeriveResult.ofSkipped());

        StockMasterSyncReport report = syncService.syncAll(CONTEXT);

        assertThat(report.files()).allSatisfy(r -> {
            assertThat(r.status()).isEqualTo(StockMasterSyncFileStatus.FAILED);
            assertThat(r.errorMessage()).isEqualTo(StockMasterSyncServiceImpl.EMPTY_FILE_MESSAGE);
            assertThat(r.recordCount()).isZero();
            assertThat(r.fileBytes()).isEqualTo(10L);
        });
    }

    @Test
    @DisplayName("요약 실패는 결과를 실패로 돌리지 않는다")
    void summaryFailureIsSwallowed() {
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(fetched);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 0, 0, 0, 1, Map.of()));
        willThrow(new IllegalStateException("집계 오류")).given(sourceSynchronizer).logSummary();

        assertThat(syncService.syncAll(CONTEXT).files()).hasSize(MasterFile.values().length)
            .noneMatch(StockMasterSyncResult::failed);
    }

    private static StockMasterSyncResult result(StockMasterSyncReport report, MasterFile file) {
        return report.files().stream().filter(r -> r.file() == file).findFirst().orElseThrow();
    }
}
