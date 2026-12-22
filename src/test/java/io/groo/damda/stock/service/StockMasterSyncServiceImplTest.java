package io.groo.damda.stock.service;

import io.groo.damda.stock.client.MasterFileClient;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.exception.KisMasterFileException;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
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
 */
@ExtendWith(MockitoExtension.class)
class StockMasterSyncServiceImplTest {

    @Mock private MasterFileClient masterFileClient;
    @Mock private StockMasterSourceSynchronizer sourceSynchronizer;
    @Mock private StockMasterDeriver deriver;
    @InjectMocks private StockMasterSyncServiceImpl syncService;

    private final List<SourceRecord> sources = List.of(
        new SourceRecord("NAS", "AAPL", null, "애플", "APPLE INC", "2", "USD", Map.of()));

    @Test
    @DisplayName("원천만 맞추고 17개 파일이 다 끝난 뒤 파생을 한 번 돈다 — 요약은 그 뒤")
    void syncsSourcesThenDerivesOnce() {
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(sources);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 2, 1, 0, 3, Map.of()));
        given(deriver.derive()).willReturn(StockMasterDeriveResult.ofSkipped());

        List<StockMasterSyncResult> results = syncService.syncAll();

        assertThat(results).hasSize(MasterFile.values().length)
            .allSatisfy(r -> {
                assertThat(r.failed()).isFalse();
                assertThat(r.inserted()).isEqualTo(2);
                assertThat(r.updated()).isEqualTo(1);
                assertThat(r.unchanged()).isEqualTo(3);
            });
        var order = inOrder(sourceSynchronizer, deriver);
        for (MasterFile file : MasterFile.values()) {
            order.verify(sourceSynchronizer).sync(file, sources);
        }
        order.verify(deriver).derive();
        order.verify(sourceSynchronizer).logSummary();
    }

    @Test
    @DisplayName("받기 · 원천 동기화에 실패한 파일은 실패로 집계하고, 파생은 그래도 돈다(어제까지의 원천으로)")
    void failuresStillDerive() {
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(sources);
        willThrow(new KisMasterFileException("다운로드 실패")).given(masterFileClient).fetch(MasterFile.KIS_NAS);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 0, 0, 0, 1, Map.of()));
        willThrow(new IllegalStateException("DB 오류"))
            .given(sourceSynchronizer).sync(eq(MasterFile.NH_DOMESTIC), anyList());
        willThrow(new IllegalStateException("파생 오류")).given(deriver).derive();

        List<StockMasterSyncResult> results = syncService.syncAll();

        assertThat(results.stream().filter(StockMasterSyncResult::failed).map(StockMasterSyncResult::file))
            .containsExactlyInAnyOrder(MasterFile.KIS_NAS, MasterFile.NH_DOMESTIC);
        // 받지 못한 파일은 원천도 건드리지 않는다
        verify(sourceSynchronizer, never()).sync(eq(MasterFile.KIS_NAS), anyList());
        // 실패한 파일 뒤의 파일도 전부 동기화됐다.
        verify(sourceSynchronizer).sync(MasterFile.NH_OVERSEAS, sources);
        verify(deriver).derive();
        verify(sourceSynchronizer).logSummary();
    }

    @Test
    @DisplayName("요약 실패는 결과를 실패로 돌리지 않는다")
    void summaryFailureIsSwallowed() {
        given(masterFileClient.fetch(any(MasterFile.class))).willReturn(sources);
        given(sourceSynchronizer.sync(any(MasterFile.class), anyList()))
            .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 0, 0, 0, 1, Map.of()));
        willThrow(new IllegalStateException("집계 오류")).given(sourceSynchronizer).logSummary();

        assertThat(syncService.syncAll()).hasSize(MasterFile.values().length).noneMatch(StockMasterSyncResult::failed);
    }
}
