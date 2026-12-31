package io.groo.damda.stock.service;

import io.groo.core.type.YNType;
import io.groo.damda.stock.config.StockMasterAdminProperties;
import io.groo.damda.stock.domain.StockMasterAdminRequest;
import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.repository.StockMasterAdminRequestRepository;
import io.groo.damda.stock.repository.StockMasterSyncHoldRepository;
import io.groo.damda.stock.service.StockMasterDerivationWriter.ApprovalApply;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketOutcome;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterAdminRequestStatus;
import io.groo.damda.stock.type.StockMasterAdminRequestType;
import io.groo.damda.stock.type.StockMasterSyncHoldCloseReason;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 관리자 요청 처리 — 카드 수집기가 넣은 보류 승인 · 버리기를 오래된 순으로 하나씩 집어 처리한다.
 *
 * <ol>
 *   <li>PROCESSING 인 채로 오래 남은 요청을 FAILED 로 닫는다(처리 중 프로세스가 죽은 흔적)</li>
 *   <li>PENDING 을 {@code UPDATE … WHERE status = 'PENDING'} 으로 원자적으로 가져간다 — 서버가 여러 대여도 한 번만 처리된다</li>
 *   <li>검증에 실패하면 REJECTED — 허용 목록 · 보류 아이디 · 보류 상태 · 시장 · 메모 · 종류</li>
 *   <li>DISCARD — 보류를 DISCARDED 로 닫고 요청 DONE. 종목 마스터는 그대로</li>
 *   <li>APPROVE — 정기 동기화와 같은 자리({@code running_slot})를 APPROVAL 회차로 잡고, 원천 전체를 다시 읽어 그 시장만 계획해
 *       지문을 비교한다. 같으면 반영(보류 APPROVED · 요청 DONE — 상장 목록이 빈 시장도 같다), 다르면 반영하지 않는다
 *       (보류 EXPIRED · 요청 EXPIRED). 활성 원천이 통째로 없으면 비교하지 않고 요청만 FAILED 로 닫는다.
 *       자리를 못 잡으면(동기화 중) 요청을 PENDING 으로 되돌리고 이번 주기를 끝낸다</li>
 * </ol>
 *
 * <p><b>{@code result_message} 는 수집기 화면에 그대로 나간다.</b> 사람이 읽는 한 줄만 쓰고 예외 메시지 · 스택 · SQL 은 넣지 않는다 —
 * 상세는 {@code log.error} 로만 남긴다.
 */
@Slf4j
@Service
public class StockMasterAdminRequestProcessor {

    static final String NOT_ALLOWED = "허용된 관리자가 아니라 처리하지 않았습니다";
    static final String UNKNOWN_TYPE = "알 수 없는 요청 종류라 처리하지 않았습니다";
    static final String NO_HOLD_ID = "보류 아이디가 없어 처리하지 않았습니다";
    static final String HOLD_NOT_OPEN = "보류가 없거나 이미 닫혀 처리하지 않았습니다";
    static final String MARKET_MISMATCH = "요청 시장이 보류의 시장과 달라 처리하지 않았습니다";
    static final String BLANK_MEMO = "메모가 비어 있어 처리하지 않았습니다";
    static final String DISCARDED = "보류를 버렸습니다 — 종목 마스터는 그대로입니다";
    static final String APPROVED = "승인한 계획을 종목 마스터에 반영했습니다";
    static final String EXPIRED = "보류 뒤 원천이 바뀌어 승인이 만료됐습니다 — 다음 동기화의 새 보류를 확인해 주세요";
    static final String FAILED = "처리 중 오류가 났습니다 — 다시 요청해 주세요";
    static final String STUCK = "처리 중 멈췄습니다 — 다시 요청해 주세요";

    private final StockMasterAdminRequestRepository requestRepository;
    private final StockMasterSyncHoldRepository holdRepository;
    private final StockMasterAdminProperties properties;
    private final StockMasterSyncRunRecorder runRecorder;
    private final StockMasterDeriver deriver;
    private final StockMasterDerivationWriter writer;
    private final Clock clock;
    private final TransactionTemplate tx;

    public StockMasterAdminRequestProcessor(StockMasterAdminRequestRepository requestRepository,
                                            StockMasterSyncHoldRepository holdRepository,
                                            StockMasterAdminProperties properties,
                                            StockMasterSyncRunRecorder runRecorder,
                                            StockMasterDeriver deriver,
                                            StockMasterDerivationWriter writer,
                                            Clock clock,
                                            PlatformTransactionManager transactionManager) {
        this.requestRepository = requestRepository;
        this.holdRepository = holdRepository;
        this.properties = properties;
        this.runRecorder = runRecorder;
        this.deriver = deriver;
        this.writer = writer;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** 한 주기 — 멈춘 요청을 정리하고, PENDING 을 오래된 순으로 처리한다. 승인 자리를 못 잡으면 거기서 멈춘다. */
    public void processPending() {
        sweepStuck();
        List<Long> pending = tx.execute(status -> requestRepository.findPendingIds());
        if (pending == null) {
            return;
        }
        for (Long rowId : pending) {
            Boolean claimed = tx.execute(status -> requestRepository.claim(rowId, now()));
            if (!Boolean.TRUE.equals(claimed)) {
                continue;
            }
            if (process(rowId) == Result.BUSY) {
                return;
            }
        }
    }

    /** PROCESSING 인 채로 오래 남은 요청을 FAILED 로 닫는다. 실패해도 이번 주기 처리는 계속한다. */
    void sweepStuck() {
        try {
            LocalDateTime now = now();
            Integer closed = tx.execute(status -> {
                List<StockMasterAdminRequest> stuck =
                    requestRepository.findProcessingPickedBefore(now.minus(properties.getRequest().getStuckAfter()));
                stuck.forEach(r -> r.finish(StockMasterAdminRequestStatus.FAILED, STUCK, r.getRunRowId(), now));
                return stuck.size();
            });
            if (closed != null && closed > 0) {
                log.warn("종목 마스터 관리자 요청 - 처리 중 멈춘 요청 {}건을 FAILED 로 닫았다", closed);
            }
        } catch (RuntimeException e) {
            log.error("종목 마스터 관리자 요청 - 멈춘 요청 정리 실패", e);
        }
    }

    /** 집은 요청 하나. 어떤 예외도 요청 FAILED(사람이 읽는 한 줄)로 닫고 삼킨다 — 상세는 로그로만. */
    Result process(Long rowId) {
        try {
            Approval approval = tx.execute(status -> validateOrFinish(rowId));
            if (approval == null) {
                return Result.DONE;
            }
            return approve(approval);
        } catch (RuntimeException e) {
            log.error("종목 마스터 관리자 요청 처리 실패: request={}", rowId, e);
            failQuietly(rowId);
            return Result.DONE;
        }
    }

    /**
     * 검증하고, 버리기면 여기서 끝낸다(같은 트랜잭션). 승인이면 처리할 대상을 돌려준다.
     *
     * @return 승인할 대상. 검증 실패 · 버리기로 이미 끝냈으면 null
     */
    private Approval validateOrFinish(Long rowId) {
        LocalDateTime now = now();
        StockMasterAdminRequest request = requestRepository.findById(rowId).orElse(null);
        if (request == null || request.getStatus() != StockMasterAdminRequestStatus.PROCESSING) {
            return null;
        }
        String rejection = rejectionOf(request);
        if (rejection != null) {
            reject(request, rejection, now);
            return null;
        }
        StockMasterSyncHold hold = openHold(request.getHoldRowId());
        if (hold == null) {
            reject(request, HOLD_NOT_OPEN, now);
            return null;
        }
        if (!hold.getMarketCode().name().equals(request.getMarketCode())) {
            reject(request, MARKET_MISMATCH, now);
            return null;
        }
        StockMasterAdminRequestType type = request.type().orElseThrow();
        if (type == StockMasterAdminRequestType.DISCARD) {
            hold.discard(request.getRowId(), now);
            request.finish(StockMasterAdminRequestStatus.DONE, DISCARDED, null, now);
            log.info("종목 마스터 보류 버림: hold={}, market={}, request={}, 요청자={}", hold.getRowId(), hold.getMarketCode(),
                request.getRowId(), request.getRequesterSsoUserNo());
            return null;
        }
        return new Approval(request.getRowId(), hold.getRowId(), hold.getMarketCode(), request.getRequesterSsoUserNo());
    }

    /** 보류를 보지 않고 가를 수 있는 사유 — 허용 목록 · 종류 · 보류 아이디 · 메모. */
    private String rejectionOf(StockMasterAdminRequest request) {
        if (!properties.isAllowed(request.getRequesterSsoUserNo())) {
            return NOT_ALLOWED;
        }
        if (request.type().isEmpty()) {
            return UNKNOWN_TYPE;
        }
        if (request.getHoldRowId() == null) {
            return NO_HOLD_ID;
        }
        if (request.getMemo() == null || request.getMemo().isBlank()) {
            return BLANK_MEMO;
        }
        return null;
    }

    private StockMasterSyncHold openHold(Long holdRowId) {
        return holdRepository.findById(holdRowId)
            .filter(h -> h.getIsDeleted() == YNType.N && h.isOpen())
            .orElse(null);
    }

    private void reject(StockMasterAdminRequest request, String message, LocalDateTime now) {
        request.finish(StockMasterAdminRequestStatus.REJECTED, message, null, now);
        log.warn("종목 마스터 관리자 요청 거절: request={}, 요청자={}, 사유={}", request.getRowId(),
            request.getRequesterSsoUserNo(), message);
    }

    /** 승인 — APPROVAL 회차로 자리를 잡고, 그 시장 계획의 지문이 보류 때와 같을 때만 반영한다. */
    private Result approve(Approval approval) {
        Optional<Long> slot = runRecorder.acquireExclusive(StockMasterSyncTrigger.APPROVAL);
        if (slot.isEmpty()) {
            tx.executeWithoutResult(status -> requestRepository.release(approval.requestRowId(), now()));
            log.info("종목 마스터 보류 승인 미룸 - 동기화 중이라 다음 주기에 다시: request={}", approval.requestRowId());
            return Result.BUSY;
        }
        Long runRowId = slot.get();
        try {
            StockMasterDeriver.Snapshot snapshot = deriver.snapshot();
            if (snapshot.sourceCount() == 0) {
                // 정기 파생과 같은 가드 — 원천이 통째로 비면 빈 시장의 지문이 우연히 같아질 수 있다. 보류는 열어 둔다.
                throw new IllegalStateException("활성 원천이 없어 보류를 승인 반영할 수 없다");
            }
            List<ListingPlanner.Listing> listings = snapshot.plan().listingsOf(approval.market());
            ApprovalApply applied = tx.execute(status -> applyApproval(approval, listings, runRowId));
            runRecorder.recordFinish(runRowId, reportOf(snapshot, approval.market(), applied));
            return Result.DONE;
        } catch (RuntimeException e) {
            runRecorder.recordFailure(runRowId, e);
            throw e;
        }
    }

    /** 한 트랜잭션 — 지문 비교 · 반영과 보류 · 요청 닫기가 함께 커밋되거나 함께 되돌려진다. */
    private ApprovalApply applyApproval(Approval approval, List<ListingPlanner.Listing> listings, Long runRowId) {
        LocalDateTime now = now();
        StockMasterAdminRequest request = requestRepository.findById(approval.requestRowId()).orElseThrow();
        StockMasterSyncHold hold = openHold(approval.holdRowId());
        if (hold == null) {
            // 자리를 잡는 사이 정기 회차가 보류를 닫았다.
            reject(request, HOLD_NOT_OPEN, now);
            return null;
        }
        ApprovalApply applied = writer.applyMarketIfPlan(approval.market(), listings, hold.getPlanHash());
        if (applied.outcome().isPresent()) {
            hold.approve(request.getRowId(), now);
            request.finish(StockMasterAdminRequestStatus.DONE, APPROVED, runRowId, now);
            MarketOutcome o = applied.outcome().get();
            log.info("종목 마스터 보류 승인 반영: hold={}, market={}, request={}, 요청자={}, 추가={}, 수정={}, 비활성={}",
                hold.getRowId(), approval.market(), request.getRowId(), approval.requester(), o.inserted(), o.updated(),
                o.deactivated());
        } else {
            hold.expire(StockMasterSyncHoldCloseReason.PLAN_CHANGED, request.getRowId(), now);
            request.finish(StockMasterAdminRequestStatus.EXPIRED, EXPIRED, runRowId, now);
            log.warn("종목 마스터 보류 승인 만료 - 계획 지문이 달라 반영하지 않음: hold={}, market={}, request={}",
                hold.getRowId(), approval.market(), request.getRowId());
        }
        return applied;
    }

    /** 승인 회차의 기록 — 파일은 받지 않았고, 시장 하나의 결과만 있다. 반영하지 않았으면 UNCHANGED. */
    static StockMasterSyncReport reportOf(StockMasterDeriver.Snapshot snapshot, StockMarket market, ApprovalApply applied) {
        List<MarketResult> markets;
        int inserted = 0;
        int updated = 0;
        int deactivated = 0;
        int unchanged = 0;
        int ignored = 0;
        if (applied == null) {
            markets = List.of();
        } else if (applied.outcome().isPresent()) {
            MarketOutcome o = applied.outcome().get();
            inserted = o.inserted();
            updated = o.updated();
            deactivated = o.deactivated();
            unchanged = o.unchanged();
            ignored = o.ignoredSources();
            markets = List.of(MarketResult.applied(market, o.activeBefore(), o.inserted(), o.updated(), o.deactivated(),
                o.sourcesUpdated()));
        } else {
            markets = List.of(MarketResult.applied(market, applied.plan().activeBefore(), 0, 0, 0, 0));
        }
        StockMasterDeriveResult derive = new StockMasterDeriveResult(false, snapshot.sourceCount(), inserted, updated,
            deactivated, unchanged, ignored, 0, 0, markets);
        return new StockMasterSyncReport(List.of(), derive, null);
    }

    /** 예외로 끝난 요청을 FAILED 로 — 아직 PROCESSING 일 때만(이미 닫혔으면 그대로). 이것마저 실패하면 멈춘 요청 정리가 닫는다. */
    private void failQuietly(Long rowId) {
        try {
            tx.executeWithoutResult(status -> requestRepository.findById(rowId)
                .filter(r -> r.getStatus() == StockMasterAdminRequestStatus.PROCESSING)
                .ifPresent(r -> r.finish(StockMasterAdminRequestStatus.FAILED, FAILED, r.getRunRowId(), now())));
        } catch (RuntimeException e) {
            log.error("종목 마스터 관리자 요청 FAILED 기록 실패: request={}", rowId, e);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 요청 하나의 처리 결과 — BUSY 면 이번 주기를 끝낸다. */
    enum Result { DONE, BUSY }

    /** 검증을 통과한 승인 요청. */
    record Approval(Long requestRowId, Long holdRowId, StockMarket market, Long requester) {
    }
}
