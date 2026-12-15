package io.groo.damda.stock.service;

import io.groo.damda.stock.client.MasterFileClient;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.client.dto.ParsedMasterFile;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.exception.KisMasterFileException;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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
 * <p>파일을 순회하며, 한 파일의 다운로드 실패가 나머지 동기화를 막으면 안 된다.
 * 옛 미국 시장코드 행이 남아 있으면 옛 경로(NH 는 KIS 가 만든 행을 보강하므로 KIS 뒤), 없으면 새 경로
 * (원천만 맞추고 17개 파일 뒤 파생 한 번)로 돈다.
 */
@ExtendWith(MockitoExtension.class)
class StockMasterSyncServiceImplTest {

    @Mock private MasterFileClient masterFileClient;
    @Mock private MasterFileSynchronizer fileSynchronizer;
    @Mock private StockMasterSourceSynchronizer sourceSynchronizer;
    @Mock private StockMasterDeriver deriver;
    @Mock private StockMasterRepository stockMasterRepository;
    @InjectMocks private StockMasterSyncServiceImpl syncService;

    private final List<SourceRecord> sources = List.of(
        new SourceRecord("NAS", "AAPL", null, "애플", "APPLE INC", "2", "USD", Map.of()));
    private final ParsedMasterFile records = new ParsedMasterFile(List.of(InstrumentRecord.kis(
        StockMarket.NAS, "AAPL", null, "NASAAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD")), sources);

    @Nested
    @DisplayName("옛 경로 — 옛 미국 시장코드 행이 남아 있을 때")
    class Legacy {

        @BeforeEach
        void legacyRowsExist() {
            given(stockMasterRepository.existsByMarketIn(StockMarket.LEGACY_US)).willReturn(true);
        }

        @Test
        @DisplayName("등록된 마스터파일 전체를 순회하며 동기화한다")
        void syncsAllFiles() {
            given(masterFileClient.fetch(any(MasterFile.class))).willReturn(records);
            given(fileSynchronizer.sync(any(MasterFile.class), anyList()))
                .willAnswer(inv -> new StockMasterSyncResult(inv.getArgument(0), false, 1, 0, 0, 0));

            List<StockMasterSyncResult> results = syncService.syncAll();

            assertThat(results).hasSize(MasterFile.values().length);
            assertThat(results).allMatch(r -> !r.failed());
            for (MasterFile file : MasterFile.values()) {
                verify(masterFileClient).fetch(file);
                // 원천도 파일마다 같은 파싱 결과로 적재한다
                verify(sourceSynchronizer).sync(file, sources, true);
            }
            verify(sourceSynchronizer).logSummary();
            verify(deriver, never()).derive();
            // NH 는 KIS 가 만든 행을 찾아 보강한다 — 먼저 돌면 붙일 행이 없다.
            assertThat(MasterFile.values()[MasterFile.values().length - 1].getSource())
                .isEqualTo(io.groo.damda.stock.type.MasterSource.NH);
        }

        @Test
        @DisplayName("한 파일의 다운로드 실패는 실패로 집계하고 나머지는 계속 진행한다")
        void isolatesFileFailure() {
            given(masterFileClient.fetch(any(MasterFile.class))).willReturn(records);
            willThrow(new KisMasterFileException("다운로드 실패"))
                .given(masterFileClient).fetch(MasterFile.KIS_NAS);
            given(fileSynchronizer.sync(any(MasterFile.class), anyList()))
                .willAnswer(inv -> new StockMasterSyncResult(inv.getArgument(0), false, 0, 0, 0, 1));

            List<StockMasterSyncResult> results = syncService.syncAll();

            assertThat(results).hasSize(MasterFile.values().length);
            assertThat(results.stream().filter(StockMasterSyncResult::failed))
                .singleElement()
                .extracting(StockMasterSyncResult::file)
                .isEqualTo(MasterFile.KIS_NAS);
            // 실패한 파일 뒤의 파일도 전부 동기화됐다.
            verify(masterFileClient).fetch(MasterFile.NH_OVERSEAS);
            verify(fileSynchronizer).sync(eq(MasterFile.NH_OVERSEAS), anyList());
            // 받지 못한 파일은 원천도 건드리지 않는다
            verify(sourceSynchronizer, never()).sync(eq(MasterFile.KIS_NAS), anyList(), anyBoolean());
        }

        @Test
        @DisplayName("원천 동기화 실패는 종목 마스터 결과를 실패로 돌리지 않는다 — 그림자 기록이다")
        void sourceFailureDoesNotFailMaster() {
            given(masterFileClient.fetch(any(MasterFile.class))).willReturn(records);
            given(fileSynchronizer.sync(any(MasterFile.class), anyList()))
                .willAnswer(inv -> new StockMasterSyncResult(inv.getArgument(0), false, 0, 0, 0, 1));
            willThrow(new IllegalStateException("테이블 없음")).given(sourceSynchronizer).sync(any(MasterFile.class), anyList(), anyBoolean());
            willThrow(new IllegalStateException("테이블 없음")).given(sourceSynchronizer).logSummary();

            List<StockMasterSyncResult> results = syncService.syncAll();

            assertThat(results).hasSize(MasterFile.values().length).noneMatch(StockMasterSyncResult::failed);
        }

        @Test
        @DisplayName("종목 마스터 적재가 실패해도 그 파일의 원천은 적재한다")
        void masterFailureStillSyncsSource() {
            given(masterFileClient.fetch(any(MasterFile.class))).willReturn(records);
            given(fileSynchronizer.sync(any(MasterFile.class), anyList()))
                .willAnswer(inv -> new StockMasterSyncResult(inv.getArgument(0), false, 0, 0, 0, 1));
            willThrow(new IllegalStateException("DB 오류")).given(fileSynchronizer).sync(eq(MasterFile.KIS_AMS), anyList());

            List<StockMasterSyncResult> results = syncService.syncAll();

            assertThat(results.stream().filter(StockMasterSyncResult::failed))
                .singleElement().extracting(StockMasterSyncResult::file).isEqualTo(MasterFile.KIS_AMS);
            verify(sourceSynchronizer).sync(MasterFile.KIS_AMS, sources, true);
        }
    }

    @Nested
    @DisplayName("새 경로 — 옛 미국 시장코드 행이 하나도 없을 때")
    class Derived {

        @BeforeEach
        void noLegacyRows() {
            given(stockMasterRepository.existsByMarketIn(StockMarket.LEGACY_US)).willReturn(false);
        }

        @Test
        @DisplayName("원천만 맞추고(그림자 대사 없이) 17개 파일이 다 끝난 뒤 파생을 한 번 돈다 — 종목 마스터 파일 동기화는 안 돈다")
        void syncsSourcesThenDerivesOnce() {
            given(masterFileClient.fetch(any(MasterFile.class))).willReturn(records);
            given(sourceSynchronizer.sync(any(MasterFile.class), anyList(), eq(false)))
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
            verify(fileSynchronizer, never()).sync(any(MasterFile.class), anyList());
            var order = inOrder(sourceSynchronizer, deriver);
            for (MasterFile file : MasterFile.values()) {
                order.verify(sourceSynchronizer).sync(file, sources, false);
            }
            order.verify(deriver).derive();
            order.verify(sourceSynchronizer).logSummary();
        }

        @Test
        @DisplayName("받기 · 원천 동기화에 실패한 파일은 실패로 집계하고, 파생은 그래도 돈다(어제까지의 원천으로)")
        void failuresStillDerive() {
            given(masterFileClient.fetch(any(MasterFile.class))).willReturn(records);
            willThrow(new KisMasterFileException("다운로드 실패")).given(masterFileClient).fetch(MasterFile.KIS_NAS);
            given(sourceSynchronizer.sync(any(MasterFile.class), anyList(), eq(false)))
                .willAnswer(inv -> new StockMasterSourceSyncResult(inv.getArgument(0), false, 0, 0, 0, 1, Map.of()));
            willThrow(new IllegalStateException("DB 오류"))
                .given(sourceSynchronizer).sync(eq(MasterFile.NH_DOMESTIC), anyList(), eq(false));
            willThrow(new IllegalStateException("파생 오류")).given(deriver).derive();

            List<StockMasterSyncResult> results = syncService.syncAll();

            assertThat(results.stream().filter(StockMasterSyncResult::failed).map(StockMasterSyncResult::file))
                .containsExactlyInAnyOrder(MasterFile.KIS_NAS, MasterFile.NH_DOMESTIC);
            verify(deriver).derive();
            verify(sourceSynchronizer).logSummary();
        }
    }
}
