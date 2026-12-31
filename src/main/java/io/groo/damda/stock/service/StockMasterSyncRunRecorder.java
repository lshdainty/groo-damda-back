package io.groo.damda.stock.service;

import io.groo.core.exception.IntegrityViolations;
import io.groo.damda.stock.domain.StockMasterSyncFileResult;
import io.groo.damda.stock.domain.StockMasterSyncMarketResult;
import io.groo.damda.stock.domain.StockMasterSyncRun;
import io.groo.damda.stock.repository.StockMasterSyncRunRepository;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import io.groo.damda.stock.type.StockMasterSyncRunStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 종목 마스터 동기화를 회차로 감싸 기록한다 — 스케줄러와 기동 백필이 둘 다 이걸 거친다.
 *
 * <ol>
 *   <li>30분 넘게 RUNNING 으로 남은 회차를 ABANDONED 로 닫는다(도중에 프로세스가 죽은 흔적)</li>
 *   <li>RUNNING 행을 넣어 자리를 잡는다. {@code running_slot} 유니크 키에 걸리면 다른 회차가 도는 중이다 —
 *       SKIPPED 행만 남기고 동기화를 돌리지 않는다</li>
 *   <li>동기화를 돌린 뒤 결과(SUCCEEDED · HELD · PARTIAL · FAILED)와 합계, 파일 · 시장 결과를 적는다</li>
 * </ol>
 *
 * <p>관리자 승인 반영(APPROVAL)도 같은 자리를 {@link #acquireExclusive} 로 잡는다 — 정기 동기화와 겹치지 않게.
 * 그쪽은 자리를 못 잡으면 SKIPPED 행 없이 요청을 다음 주기로 미룬다.
 *
 * <p><b>기록은 동기화를 막지도 되돌리지도 않는다.</b> 기록 쓰기는 전부 짧은 새 트랜잭션(REQUIRES_NEW)이고,
 * 동기화 자체는 하위 컴포넌트가 파일 · 시장 단위로 트랜잭션을 잡는다 — 여기서 동기화 전체를 한 트랜잭션으로 묶지 않는다.
 * 기록이 실패하면 ERROR 로그만 남기고 동기화는 그대로 진행한다. 동기화가 예외로 끝나면 FAILED 로 적고 예외는 그대로 던진다.
 */
@Slf4j
@Component
public class StockMasterSyncRunRecorder {

    /** RUNNING 인 채로 이만큼 지나면 죽은 회차로 본다. 정상 회차는 몇 분이면 끝난다. */
    static final Duration ABANDON_AFTER = Duration.ofMinutes(30);

    static final String ABANDONED_MESSAGE = "30분 넘게 RUNNING 으로 남아 중단된 것으로 본다 — 도중에 프로세스가 죽어 끝을 적지 못했다";
    static final String SKIPPED_MESSAGE = "다른 회차가 도는 중이라 자리를 잡지 못했다";

    private final StockMasterSyncRunRepository repository;
    private final StockMasterSyncService syncService;
    private final Clock clock;
    /** 기록 쓰기마다 새 트랜잭션 — 동기화 쪽 트랜잭션과 섞이지 않고, 기록 실패가 동기화를 되돌리지 않게. */
    private final TransactionTemplate newTransaction;

    public StockMasterSyncRunRecorder(StockMasterSyncRunRepository repository,
                                      StockMasterSyncService syncService,
                                      Clock clock,
                                      PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.syncService = syncService;
        this.clock = clock;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 회차 하나를 돌린다.
     *
     * @return 동기화 결과. 다른 회차가 도는 중이라 돌지 않았으면 비어 있다
     */
    public Optional<StockMasterSyncReport> run(StockMasterSyncTrigger trigger) {
        sweepAbandoned();

        Slot slot = acquire(trigger);
        if (slot.busy()) {
            return Optional.empty();
        }

        StockMasterSyncReport report;
        try {
            report = syncService.syncAll(new StockMasterSyncContext(trigger, slot.runRowId()));
        } catch (RuntimeException e) {
            recordFailure(slot.runRowId(), e);
            throw e;
        }
        recordFinish(slot.runRowId(), report);
        return Optional.of(report);
    }

    /** 죽은 회차 정리. 실패해도 동기화는 돈다 — 남은 RUNNING 때문에 자리를 못 잡으면 그때 SKIPPED 로 남는다. */
    void sweepAbandoned() {
        try {
            LocalDateTime now = now();
            Integer closed = newTransaction.execute(status -> {
                List<StockMasterSyncRun> stale = repository.findRunningStartedBefore(now.minus(ABANDON_AFTER));
                stale.forEach(run -> run.abandon(now, ABANDONED_MESSAGE));
                return stale.size();
            });
            if (closed != null && closed > 0) {
                log.warn("종목 마스터 동기화 - 남은 RUNNING 회차 {}건을 ABANDONED 로 닫았다", closed);
            }
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 회차 기록 실패 - ABANDONED 정리", e);
        }
    }

    /**
     * RUNNING 행을 넣어 자리를 잡는다. 유니크 키에 걸리면 SKIPPED 를 남기고 바쁨을 돌려준다.
     * 그 밖의 기록 오류는 기록 없이 돌게 한다(기록이 동기화를 막지 않는다).
     *
     * <p>이 테이블의 유니크 키는 {@code running_slot} 하나뿐이라 UNIQUE 위반이면 자리 다툼이다. NOT NULL 같은 다른
     * 무결성 위반은 우리 쪽 기록 버그라 다른 기록 오류처럼 다룬다 — 그걸 "바쁨" 으로 읽으면 동기화가 영영 안 돈다.
     */
    Slot acquire(StockMasterSyncTrigger trigger) {
        try {
            StockMasterSyncRun run = newTransaction.execute(status ->
                repository.insert(StockMasterSyncRun.start(trigger, now())));
            return Slot.acquired(run == null ? null : run.getRowId());
        } catch (DataIntegrityViolationException e) {
            if (!IntegrityViolations.isUnique(e)) {
                log.error("종목 마스터 동기화 회차 기록 실패 - 시작(기록 없이 동기화는 돈다): trigger={}", trigger, e);
                return Slot.acquired(null);
            }
            log.warn("종목 마스터 동기화 건너뜀 - 다른 회차가 도는 중: trigger={}", trigger);
            try {
                newTransaction.executeWithoutResult(status ->
                    repository.insert(StockMasterSyncRun.skipped(trigger, now(), SKIPPED_MESSAGE)));
            } catch (RuntimeException recordError) {
                log.error("종목 마스터 동기화 회차 기록 실패 - SKIPPED: trigger={}", trigger, recordError);
            }
            return Slot.BUSY;
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 회차 기록 실패 - 시작(기록 없이 동기화는 돈다): trigger={}", trigger, e);
            return Slot.acquired(null);
        }
    }

    /**
     * 승인 반영처럼 자리를 꼭 잡아야 도는 회차 — 죽은 회차를 정리한 뒤 RUNNING 행을 넣는다.
     * 다른 회차가 도는 중이면 SKIPPED 행을 남기지 않고 비어 있는 값을 돌려준다(호출한 쪽이 다음에 다시 한다).
     * 그 밖의 기록 오류는 그대로 던진다 — 자리 없이 돌면 정기 동기화와 겹칠 수 있다.
     *
     * @return 잡은 회차 아이디. 다른 회차가 도는 중이면 비어 있다
     */
    public Optional<Long> acquireExclusive(StockMasterSyncTrigger trigger) {
        sweepAbandoned();
        try {
            StockMasterSyncRun run = newTransaction.execute(status ->
                repository.insert(StockMasterSyncRun.start(trigger, now())));
            if (run == null || run.getRowId() == null) {
                throw new IllegalStateException("회차 행 아이디가 없다");
            }
            return Optional.of(run.getRowId());
        } catch (DataIntegrityViolationException e) {
            if (!IntegrityViolations.isUnique(e)) {
                throw e;
            }
            log.info("종목 마스터 {} 미룸 - 다른 회차가 도는 중", trigger);
            return Optional.empty();
        }
    }

    /** 끝난 회차의 결과 · 합계를 적고, 파일 · 시장 결과를 따로 적는다(한쪽이 실패해도 다른 쪽은 남는다). */
    void recordFinish(Long runRowId, StockMasterSyncReport report) {
        if (runRowId == null) {
            return;
        }
        StockMasterSyncRunStatus status = statusOf(report);
        try {
            newTransaction.executeWithoutResult(tx -> repository.findById(runRowId).ifPresent(run ->
                run.finish(status, now(), totalsOf(report), errorMessageOf(report))));
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 회차 기록 실패 - 결과: run={}, status={}", runRowId, status, e);
        }
        try {
            newTransaction.executeWithoutResult(tx -> {
                repository.saveFileResults(fileRows(runRowId, report.files()));
                if (report.derive() != null) {
                    repository.saveMarketResults(marketRows(runRowId, report.derive().markets()));
                }
            });
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 회차 기록 실패 - 파일 · 시장 결과: run={}", runRowId, e);
        }
    }

    /** 동기화가 예외로 끝난 회차 — 합계 없이 FAILED 와 사유만. */
    void recordFailure(Long runRowId, RuntimeException cause) {
        if (runRowId == null) {
            return;
        }
        try {
            newTransaction.executeWithoutResult(tx -> repository.findById(runRowId).ifPresent(run ->
                run.finish(StockMasterSyncRunStatus.FAILED, now(), EMPTY_TOTALS, describe(cause))));
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 회차 기록 실패 - FAILED: run={}", runRowId, e);
        }
    }

    /**
     * 회차 결과.
     * <ul>
     *   <li>FAILED — 오늘 파일을 하나도 반영하지 못했다(파생은 어제까지의 원천으로 돌았을 수 있다)</li>
     *   <li>SUCCEEDED — 파일이 전부 성공했고 파생이 실패 시장 · 보류 시장 없이 돌았다</li>
     *   <li>HELD — 실패는 없는데 기준을 넘었거나 상장 목록이 비어 보류한 시장이 하나 이상 있다</li>
     *   <li>PARTIAL — 그 밖(파일 · 시장 일부 실패, 파생 실패 · 건너뜀)</li>
     * </ul>
     */
    static StockMasterSyncRunStatus statusOf(StockMasterSyncReport report) {
        long failedFiles = report.failedFileCount();
        if (!report.files().isEmpty() && failedFiles == report.files().size()) {
            return StockMasterSyncRunStatus.FAILED;
        }
        StockMasterDeriveResult derive = report.derive();
        boolean deriveOk = derive != null && !derive.skipped() && derive.failedMarkets() == 0;
        if (failedFiles != 0 || !deriveOk) {
            return StockMasterSyncRunStatus.PARTIAL;
        }
        return derive.heldMarkets() > 0 ? StockMasterSyncRunStatus.HELD : StockMasterSyncRunStatus.SUCCEEDED;
    }

    /** 파생 합계는 파생이 낸 값 그대로. 파생이 예외로 끝났으면 모르는 값이라 null. */
    static StockMasterSyncRun.Totals totalsOf(StockMasterSyncReport report) {
        int failedFiles = Math.toIntExact(report.failedFileCount());
        StockMasterDeriveResult d = report.derive();
        if (d == null) {
            return new StockMasterSyncRun.Totals(null, null, null, null, null, null, failedFiles, null, null);
        }
        return new StockMasterSyncRun.Totals(d.sourceCount(), d.inserted(), d.updated(), d.deactivated(),
            d.unchanged(), d.ignoredSources(), failedFiles, d.failedMarkets(), d.heldMarkets());
    }

    /** 무엇이 실패했는지 한 줄로 — 관리자 화면이 회차 목록에서 바로 보게. 다 성공이면 null. */
    static String errorMessageOf(StockMasterSyncReport report) {
        List<String> parts = new ArrayList<>();
        List<String> failedFiles = report.files().stream()
            .filter(StockMasterSyncResult::failed)
            .map(r -> r.file() + "(" + r.status() + ")")
            .toList();
        if (!failedFiles.isEmpty()) {
            parts.add("실패 파일: " + String.join(", ", failedFiles));
        }
        StockMasterDeriveResult d = report.derive();
        if (d == null) {
            parts.add("파생 실패: " + report.deriveError());
        } else if (d.skipped()) {
            parts.add("파생 건너뜀: 활성 원천 없음");
        } else {
            List<String> failedMarkets = d.markets().stream()
                .filter(m -> m.status() == StockMasterSyncMarketStatus.FAILED)
                .map(m -> m.market().name())
                .toList();
            if (!failedMarkets.isEmpty()) {
                parts.add("실패 시장: " + String.join(", ", failedMarkets));
            }
        }
        return parts.isEmpty() ? null : String.join(" / ", parts);
    }

    /** 파일 결과 행. 반영하지 못한 파일은 원천 변경 건수를 비운다(0 이 아니라 "모름"). */
    static List<StockMasterSyncFileResult> fileRows(Long runRowId, List<StockMasterSyncResult> files) {
        return files.stream().map(r -> {
            boolean applied = !r.failed();
            StockMasterSyncFileResult.Counts counts = new StockMasterSyncFileResult.Counts(
                r.recordCount(), r.brokenCount(), r.duplicateCount(),
                applied ? r.inserted() : null, applied ? r.updated() : null, applied ? r.deactivated() : null);
            return StockMasterSyncFileResult.of(runRowId, r.file(), r.status(), counts, r.fileBytes(), r.durationMs(),
                r.errorMessage());
        }).toList();
    }

    /** 시장 결과 행. 반영하지 않은 시장(빈 상장 목록 · 오류 · 보류)은 건수를 비운다. 보류는 보류 아이디를 단다. */
    static List<StockMasterSyncMarketResult> marketRows(Long runRowId, List<MarketResult> markets) {
        return markets.stream().map(m -> {
            boolean applied = m.status() == StockMasterSyncMarketStatus.APPLIED
                || m.status() == StockMasterSyncMarketStatus.UNCHANGED;
            StockMasterSyncMarketResult.Counts counts = applied
                ? new StockMasterSyncMarketResult.Counts(m.activeBefore(), m.inserted(), m.updated(), m.deactivated(),
                    m.rematched())
                : new StockMasterSyncMarketResult.Counts(null, null, null, null, null);
            return StockMasterSyncMarketResult.of(runRowId, m.market(), m.status(), m.holdRowId(), counts,
                m.errorMessage());
        }).toList();
    }

    private static final StockMasterSyncRun.Totals EMPTY_TOTALS =
        new StockMasterSyncRun.Totals(null, null, null, null, null, null, null, null, null);

    private static String describe(RuntimeException e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 자리 잡기 결과. {@code runRowId} 가 null 이면 자리는 잡았다고 보고 기록 없이 돈다(기록 실패). */
    record Slot(boolean busy, Long runRowId) {
        static final Slot BUSY = new Slot(true, null);

        static Slot acquired(Long runRowId) {
            return new Slot(false, runRowId);
        }
    }
}
