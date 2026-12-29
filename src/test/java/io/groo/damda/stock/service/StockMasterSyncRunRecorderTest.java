package io.groo.damda.stock.service;

import io.groo.damda.stock.domain.StockMasterSyncFileResult;
import io.groo.damda.stock.domain.StockMasterSyncMarketResult;
import io.groo.damda.stock.domain.StockMasterSyncRun;
import io.groo.damda.stock.repository.StockMasterSyncRunRepository;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncFileStatus;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import io.groo.damda.stock.type.StockMasterSyncRunStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import io.groo.damda.support.exception.ConstraintViolations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 동기화 회차 기록 — 자리 잡기 · 결과 판정 · 죽은 회차 정리, 그리고 기록 실패가 동기화를 막지 않는지.
 *
 * <p>트랜잭션은 가짜 매니저로 흉내 낸다(REQUIRES_NEW 의 실제 동작은 Spring 몫). 유니크 키 충돌은 리포지토리가
 * 실물 모양의 UNIQUE 위반({@link ConstraintViolations#unique})을 던지는 것으로 흉내 낸다 — 실제 DB 제약은 {@code StockMasterSyncRunRepositoryTest}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StockMasterSyncRunRecorderTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 22, 0);

    @Mock private StockMasterSyncRunRepository repository;
    @Mock private StockMasterSyncService syncService;
    @Mock private PlatformTransactionManager transactionManager;

    private StockMasterSyncRunRecorder recorder;
    private final List<StockMasterSyncRun> inserted = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        recorder = new StockMasterSyncRunRecorder(repository, syncService, clock, transactionManager);
        given(repository.findRunningStartedBefore(any())).willReturn(List.of());
        given(repository.insert(any())).willAnswer(inv -> {
            StockMasterSyncRun run = inv.getArgument(0);
            ReflectionTestUtils.setField(run, "rowId", (long) inserted.size() + 1);
            inserted.add(run);
            return run;
        });
        given(repository.findById(any())).willAnswer(inv ->
            inserted.stream().filter(r -> r.getRowId().equals(inv.getArgument(0))).findFirst());
    }

    // ── 픽스처 ────────────────────────────────────────────────────────

    private static StockMasterSyncResult ok(MasterFile file) {
        return new StockMasterSyncResult(file, StockMasterSyncFileStatus.OK, 1, 2, 3, 4, 100, 1, 0, 2_000L, 30L, null);
    }

    private static StockMasterSyncResult failed(MasterFile file, StockMasterSyncFileStatus status) {
        return StockMasterSyncResult.failed(file, status, null, 5L, "오류");
    }

    private static List<StockMasterSyncResult> allOk() {
        return Arrays.stream(MasterFile.values()).map(StockMasterSyncRunRecorderTest::ok).toList();
    }

    private static List<StockMasterSyncResult> allOkExcept(MasterFile file, StockMasterSyncFileStatus status) {
        return Arrays.stream(MasterFile.values()).map(f -> f == file ? failed(f, status) : ok(f)).toList();
    }

    private static StockMasterDeriveResult derived(MarketResult... markets) {
        int failedMarkets = (int) Arrays.stream(markets).filter(m -> m.status() == StockMasterSyncMarketStatus.FAILED).count();
        return new StockMasterDeriveResult(false, 70_000, 5, 6, 7, 8, 9, failedMarkets, 0, List.of(markets));
    }

    private static MarketResult applied(StockMarket market) {
        return new MarketResult(market, StockMasterSyncMarketStatus.APPLIED, 100, 1, 2, 3, 4, null, null);
    }

    private static StockMasterSyncReport report(List<StockMasterSyncResult> files, StockMasterDeriveResult derive) {
        return new StockMasterSyncReport(files, derive, derive == null ? "파생 오류" : null);
    }

    @Nested
    @DisplayName("결과 판정")
    class Status {

        @Test
        @DisplayName("파일 전부 · 시장 전부 성공이면 SUCCEEDED")
        void succeeded() {
            assertThat(StockMasterSyncRunRecorder.statusOf(report(allOk(), derived(applied(StockMarket.US)))))
                .isEqualTo(StockMasterSyncRunStatus.SUCCEEDED);
        }

        @Test
        @DisplayName("파일 하나 실패 · 구조 개정이면 PARTIAL")
        void fileFailureIsPartial() {
            assertThat(StockMasterSyncRunRecorder.statusOf(report(
                allOkExcept(MasterFile.NH_OVERSEAS, StockMasterSyncFileStatus.LAYOUT_CHANGED), derived())))
                .isEqualTo(StockMasterSyncRunStatus.PARTIAL);
        }

        @Test
        @DisplayName("시장 하나 실패면 PARTIAL")
        void marketFailureIsPartial() {
            assertThat(StockMasterSyncRunRecorder.statusOf(report(allOk(),
                derived(applied(StockMarket.US), MarketResult.failed(StockMarket.KOSPI, "락")))))
                .isEqualTo(StockMasterSyncRunStatus.PARTIAL);
        }

        @Test
        @DisplayName("파생이 예외로 끝나거나 건너뛰었으면 PARTIAL — 원천은 반영됐다")
        void deriveFailureIsPartial() {
            assertThat(StockMasterSyncRunRecorder.statusOf(report(allOk(), null)))
                .isEqualTo(StockMasterSyncRunStatus.PARTIAL);
            assertThat(StockMasterSyncRunRecorder.statusOf(report(allOk(), StockMasterDeriveResult.ofSkipped())))
                .isEqualTo(StockMasterSyncRunStatus.PARTIAL);
        }

        @Test
        @DisplayName("오늘 파일을 하나도 반영 못했으면 FAILED — 파생이 돌았어도")
        void allFilesFailedIsFailed() {
            List<StockMasterSyncResult> files = Arrays.stream(MasterFile.values())
                .map(f -> failed(f, StockMasterSyncFileStatus.FAILED)).toList();

            assertThat(StockMasterSyncRunRecorder.statusOf(report(files, derived(applied(StockMarket.US)))))
                .isEqualTo(StockMasterSyncRunStatus.FAILED);
        }

        @Test
        @DisplayName("실패 사유 한 줄 — 실패 파일(상태) · 실패 시장 · 파생 실패. 다 성공이면 null")
        void errorMessage() {
            assertThat(StockMasterSyncRunRecorder.errorMessageOf(report(allOk(), derived(applied(StockMarket.US)))))
                .isNull();
            assertThat(StockMasterSyncRunRecorder.errorMessageOf(report(
                allOkExcept(MasterFile.NH_OVERSEAS, StockMasterSyncFileStatus.LAYOUT_CHANGED),
                derived(MarketResult.failed(StockMarket.KOSPI, "락")))))
                .isEqualTo("실패 파일: NH_OVERSEAS(LAYOUT_CHANGED) / 실패 시장: KOSPI");
            assertThat(StockMasterSyncRunRecorder.errorMessageOf(report(allOk(), null)))
                .isEqualTo("파생 실패: 파생 오류");
            assertThat(StockMasterSyncRunRecorder.errorMessageOf(report(allOk(), StockMasterDeriveResult.ofSkipped())))
                .isEqualTo("파생 건너뜀: 활성 원천 없음");
        }
    }

    @Nested
    @DisplayName("회차 하나")
    class Run {

        @Test
        @DisplayName("RUNNING 으로 자리를 잡고 돌린 뒤 결과 · 합계 · 파일 · 시장 결과를 적는다")
        void recordsRun() {
            StockMasterSyncReport report = report(allOk(), derived(applied(StockMarket.US),
                MarketResult.skippedEmpty(StockMarket.ASX)));
            given(syncService.syncAll(any())).willReturn(report);

            Optional<StockMasterSyncReport> result = recorder.run(StockMasterSyncTrigger.SCHEDULE);

            assertThat(result).containsSame(report);
            StockMasterSyncRun run = inserted.getFirst();
            assertThat(inserted).hasSize(1);
            assertThat(run.getTriggerType()).isEqualTo(StockMasterSyncTrigger.SCHEDULE);
            assertThat(run.getStatus()).isEqualTo(StockMasterSyncRunStatus.SUCCEEDED);
            assertThat(run.getStartedAt()).isEqualTo(NOW);
            assertThat(run.getFinishedAt()).isEqualTo(NOW);
            assertThat(run.getDurationMs()).isZero();
            assertThat(run.getSourceRowCount()).isEqualTo(70_000);
            assertThat(run.getInsertedCount()).isEqualTo(5);
            assertThat(run.getUpdatedCount()).isEqualTo(6);
            assertThat(run.getDeactivatedCount()).isEqualTo(7);
            assertThat(run.getUnchangedCount()).isEqualTo(8);
            assertThat(run.getUnmatchedSourceCount()).isEqualTo(9);
            assertThat(run.getFailedFileCount()).isZero();
            assertThat(run.getFailedMarketCount()).isZero();
            assertThat(run.getErrorMessage()).isNull();

            List<StockMasterSyncFileResult> files = captureFiles();
            assertThat(files).hasSize(MasterFile.values().length)
                .allSatisfy(f -> {
                    assertThat(f.getRunRowId()).isEqualTo(run.getRowId());
                    assertThat(f.getStatus()).isEqualTo(StockMasterSyncFileStatus.OK);
                    assertThat(f.getRecordCount()).isEqualTo(100);
                    assertThat(f.getBrokenCount()).isEqualTo(1);
                    assertThat(f.getInsertedCount()).isEqualTo(1);
                    assertThat(f.getDeactivatedCount()).isEqualTo(3);
                    assertThat(f.getFileBytes()).isEqualTo(2_000L);
                    assertThat(f.getDurationMs()).isEqualTo(30L);
                });
            List<StockMasterSyncMarketResult> markets = captureMarkets();
            assertThat(markets).extracting(StockMasterSyncMarketResult::getMarketCode)
                .containsExactly(StockMarket.US, StockMarket.ASX);
            assertThat(markets.get(0).getActiveBefore()).isEqualTo(100);
            assertThat(markets.get(0).getRematchedCount()).isEqualTo(4);
            // 반영하지 않은 시장은 건수를 비운다
            assertThat(markets.get(1).getStatus()).isEqualTo(StockMasterSyncMarketStatus.SKIPPED_EMPTY);
            assertThat(markets.get(1).getActiveBefore()).isNull();
            assertThat(markets.get(1).getInsertedCount()).isNull();
        }

        @Test
        @DisplayName("반영 못한 파일은 원천 변경 건수를 비우고 사유를 남긴다 · 파생이 실패하면 시장 결과 없이 합계도 비운다")
        void failedFileAndDerive() {
            given(syncService.syncAll(any())).willReturn(report(
                allOkExcept(MasterFile.KIS_NAS, StockMasterSyncFileStatus.FAILED), null));

            recorder.run(StockMasterSyncTrigger.BACKFILL);

            StockMasterSyncRun run = inserted.getFirst();
            assertThat(run.getStatus()).isEqualTo(StockMasterSyncRunStatus.PARTIAL);
            assertThat(run.getFailedFileCount()).isEqualTo(1);
            assertThat(run.getInsertedCount()).isNull();
            assertThat(run.getFailedMarketCount()).isNull();
            assertThat(run.getErrorMessage()).isEqualTo("실패 파일: KIS_NAS(FAILED) / 파생 실패: 파생 오류");
            StockMasterSyncFileResult nas = captureFiles().stream()
                .filter(f -> f.getMasterFile() == MasterFile.KIS_NAS).findFirst().orElseThrow();
            assertThat(nas.getStatus()).isEqualTo(StockMasterSyncFileStatus.FAILED);
            assertThat(nas.getInsertedCount()).isNull();
            assertThat(nas.getRecordCount()).isNull();
            assertThat(nas.getErrorMessage()).isEqualTo("오류");
            verify(repository, never()).saveMarketResults(any());
        }

        @Test
        @DisplayName("다른 회차가 자리를 쥐고 있으면 SKIPPED 만 남기고 돌지 않는다")
        void skipsWhenSlotTaken() {
            willAnswer(inv -> {
                StockMasterSyncRun run = inv.getArgument(0);
                if (run.getStatus() == StockMasterSyncRunStatus.RUNNING) {
                    throw ConstraintViolations.unique("UK_stock_master_sync_run_running_slot");
                }
                ReflectionTestUtils.setField(run, "rowId", 99L);
                inserted.add(run);
                return run;
            }).given(repository).insert(any());

            Optional<StockMasterSyncReport> result = recorder.run(StockMasterSyncTrigger.BACKFILL);

            assertThat(result).isEmpty();
            verify(syncService, never()).syncAll(any());
            assertThat(inserted).singleElement().satisfies(run -> {
                assertThat(run.getStatus()).isEqualTo(StockMasterSyncRunStatus.SKIPPED);
                assertThat(run.getTriggerType()).isEqualTo(StockMasterSyncTrigger.BACKFILL);
                assertThat(run.getFinishedAt()).isEqualTo(NOW);
                assertThat(run.getDurationMs()).isZero();
                assertThat(run.getErrorMessage()).isEqualTo(StockMasterSyncRunRecorder.SKIPPED_MESSAGE);
            });
        }

        @Test
        @DisplayName("SKIPPED 기록이 실패해도 돌지 않는다는 판단은 그대로다")
        void skipsEvenIfSkipRecordFails() {
            willThrow(ConstraintViolations.unique("UK_stock_master_sync_run_running_slot"),
                new IllegalStateException("DB 끊김"))
                .given(repository).insert(any());

            assertThat(recorder.run(StockMasterSyncTrigger.SCHEDULE)).isEmpty();
            verify(syncService, never()).syncAll(any());
        }

        @Test
        @DisplayName("30분 넘은 RUNNING 은 시작 전에 ABANDONED 로 닫는다")
        void abandonsStaleRunning() {
            StockMasterSyncRun stale = StockMasterSyncRun.start(StockMasterSyncTrigger.SCHEDULE, NOW.minusHours(1));
            given(repository.findRunningStartedBefore(NOW.minus(StockMasterSyncRunRecorder.ABANDON_AFTER)))
                .willReturn(List.of(stale));
            given(syncService.syncAll(any())).willReturn(report(allOk(), derived()));

            recorder.run(StockMasterSyncTrigger.SCHEDULE);

            assertThat(stale.getStatus()).isEqualTo(StockMasterSyncRunStatus.ABANDONED);
            assertThat(stale.getFinishedAt()).isEqualTo(NOW);
            assertThat(stale.getDurationMs()).isNull();
            assertThat(stale.getErrorMessage()).isEqualTo(StockMasterSyncRunRecorder.ABANDONED_MESSAGE);
            verify(syncService).syncAll(any());
        }

        @Test
        @DisplayName("동기화가 예외로 끝나면 FAILED 로 적고 예외는 그대로 던진다")
        void syncExceptionIsRecorded() {
            willThrow(new IllegalStateException("터짐")).given(syncService).syncAll(any());

            assertThatThrownBy(() -> recorder.run(StockMasterSyncTrigger.SCHEDULE))
                .isInstanceOf(IllegalStateException.class).hasMessage("터짐");

            StockMasterSyncRun run = inserted.getFirst();
            assertThat(run.getStatus()).isEqualTo(StockMasterSyncRunStatus.FAILED);
            assertThat(run.getFinishedAt()).isEqualTo(NOW);
            assertThat(run.getErrorMessage()).isEqualTo("터짐");
            assertThat(run.getInsertedCount()).isNull();
        }

        @Test
        @DisplayName("사유는 500자로 자른다")
        void truncatesErrorMessage() {
            willThrow(new IllegalStateException("가".repeat(600))).given(syncService).syncAll(any());

            assertThatThrownBy(() -> recorder.run(StockMasterSyncTrigger.SCHEDULE));

            assertThat(inserted.getFirst().getErrorMessage()).hasSize(StockMasterSyncRun.ERROR_MESSAGE_LENGTH);
        }
    }

    @Nested
    @DisplayName("기록이 실패해도 동기화는 그대로")
    class RecorderFailure {

        @Test
        @DisplayName("시작 기록이 (유니크 키 말고) 실패하면 기록 없이 돌린다")
        void startFailureStillSyncs() {
            willThrow(new IllegalStateException("테이블 없음")).given(repository).insert(any());
            StockMasterSyncReport report = report(allOk(), derived());
            given(syncService.syncAll(any())).willReturn(report);

            assertThat(recorder.run(StockMasterSyncTrigger.SCHEDULE)).containsSame(report);
            verify(repository, never()).findById(any());
            verify(repository, never()).saveFileResults(any());
        }

        @Test
        @DisplayName("유니크 말고 다른 무결성 위반(NOT NULL 등)은 자리 다툼이 아니다 — 기록 없이 돌린다")
        void otherIntegrityViolationIsNotBusy() {
            willThrow(ConstraintViolations.notNull("trigger_type")).given(repository).insert(any());
            StockMasterSyncReport report = report(allOk(), derived());
            given(syncService.syncAll(any())).willReturn(report);

            assertThat(recorder.run(StockMasterSyncTrigger.SCHEDULE)).containsSame(report);
        }

        @Test
        @DisplayName("정리 · 결과 · 파일 결과 기록이 다 실패해도 결과는 돌려준다")
        void everyRecordStepFails() {
            willThrow(new IllegalStateException("정리 실패")).given(repository).findRunningStartedBefore(any());
            willThrow(new IllegalStateException("조회 실패")).given(repository).findById(any());
            willThrow(new IllegalStateException("넣기 실패")).given(repository).saveFileResults(any());
            StockMasterSyncReport report = report(allOk(), derived());
            given(syncService.syncAll(any())).willReturn(report);

            assertThat(recorder.run(StockMasterSyncTrigger.SCHEDULE)).containsSame(report);
            verify(syncService).syncAll(any());
        }

        @Test
        @DisplayName("FAILED 기록이 실패해도 동기화 예외가 그대로 나간다")
        void failureRecordFails() {
            willThrow(new IllegalStateException("터짐")).given(syncService).syncAll(any());
            willThrow(new IllegalStateException("조회 실패")).given(repository).findById(any());

            assertThatThrownBy(() -> recorder.run(StockMasterSyncTrigger.SCHEDULE)).hasMessage("터짐");
        }
    }

    @Nested
    @DisplayName("보류 · 승인 자리")
    class Hold {

        private StockMasterDeriveResult heldDerive() {
            return new StockMasterDeriveResult(false, 70_000, 5, 6, 7, 8, 9, 0, 1,
                List.of(applied(StockMarket.US), MarketResult.held(StockMarket.KOSPI, 31L)));
        }

        @Test
        @DisplayName("실패 없이 보류 시장이 있으면 HELD, 실패가 있으면 기존 규칙(PARTIAL)")
        void heldStatus() {
            assertThat(StockMasterSyncRunRecorder.statusOf(report(allOk(), heldDerive())))
                .isEqualTo(StockMasterSyncRunStatus.HELD);
            assertThat(StockMasterSyncRunRecorder.statusOf(report(
                allOkExcept(MasterFile.KIS_NAS, StockMasterSyncFileStatus.FAILED), heldDerive())))
                .isEqualTo(StockMasterSyncRunStatus.PARTIAL);
            assertThat(StockMasterSyncRunRecorder.errorMessageOf(report(allOk(), heldDerive()))).isNull();
        }

        @Test
        @DisplayName("보류 시장 수를 회차에, 보류 아이디를 시장 결과에 적는다 — 보류 시장은 건수를 비운다")
        void recordsHeld() {
            given(syncService.syncAll(any())).willReturn(report(allOk(), heldDerive()));

            recorder.run(StockMasterSyncTrigger.SCHEDULE);

            StockMasterSyncRun run = inserted.getFirst();
            assertThat(run.getStatus()).isEqualTo(StockMasterSyncRunStatus.HELD);
            assertThat(run.getHeldMarketCount()).isEqualTo(1);
            StockMasterSyncMarketResult held = captureMarkets().stream()
                .filter(m -> m.getMarketCode() == StockMarket.KOSPI).findFirst().orElseThrow();
            assertThat(held.getStatus()).isEqualTo(StockMasterSyncMarketStatus.HELD);
            assertThat(held.getHoldRowId()).isEqualTo(31L);
            assertThat(held.getInsertedCount()).isNull();
            assertThat(held.getActiveBefore()).isNull();
        }

        @Test
        @DisplayName("동기화에 회차를 넘긴다 — 누가 띄웠는지와 회차 아이디(보류 행이 회차에 붙는다)")
        void passesContext() {
            given(syncService.syncAll(any())).willReturn(report(allOk(), derived()));

            recorder.run(StockMasterSyncTrigger.SCHEDULE);

            ArgumentCaptor<StockMasterSyncContext> context = ArgumentCaptor.forClass(StockMasterSyncContext.class);
            verify(syncService).syncAll(context.capture());
            assertThat(context.getValue().trigger()).isEqualTo(StockMasterSyncTrigger.SCHEDULE);
            assertThat(context.getValue().runRowId()).isEqualTo(inserted.getFirst().getRowId());
            assertThat(context.getValue().appliesHold()).isTrue();
        }

        @Test
        @DisplayName("승인 자리 — 잡으면 APPROVAL RUNNING 회차 아이디, 바쁘면 SKIPPED 행 없이 빈 값")
        void acquireExclusive() {
            Optional<Long> slot = recorder.acquireExclusive(StockMasterSyncTrigger.APPROVAL);

            assertThat(slot).contains(inserted.getFirst().getRowId());
            assertThat(inserted.getFirst().getTriggerType()).isEqualTo(StockMasterSyncTrigger.APPROVAL);
            assertThat(inserted.getFirst().getStatus()).isEqualTo(StockMasterSyncRunStatus.RUNNING);

            willThrow(ConstraintViolations.unique("UK_stock_master_sync_run_running_slot")).given(repository).insert(any());
            assertThat(recorder.acquireExclusive(StockMasterSyncTrigger.APPROVAL)).isEmpty();
            assertThat(inserted).hasSize(1);
        }

        @Test
        @DisplayName("승인 자리 — 유니크가 아닌 기록 오류는 던진다(자리 없이 돌지 않는다)")
        void acquireExclusiveOtherErrorThrows() {
            willThrow(ConstraintViolations.notNull("trigger_type")).given(repository).insert(any());

            assertThatThrownBy(() -> recorder.acquireExclusive(StockMasterSyncTrigger.APPROVAL))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
    }

    @SuppressWarnings("unchecked")
    private List<StockMasterSyncFileResult> captureFiles() {
        ArgumentCaptor<Collection<StockMasterSyncFileResult>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(repository).saveFileResults(captor.capture());
        return List.copyOf(captor.getValue());
    }

    @SuppressWarnings("unchecked")
    private List<StockMasterSyncMarketResult> captureMarkets() {
        ArgumentCaptor<Collection<StockMasterSyncMarketResult>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(repository).saveMarketResults(captor.capture());
        return List.copyOf(captor.getValue());
    }
}
