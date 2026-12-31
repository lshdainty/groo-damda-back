package io.groo.damda.stock.service;

import io.groo.damda.stock.config.StockMasterAdminProperties;
import io.groo.damda.stock.domain.StockMasterAdminRequest;
import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.repository.StockMasterAdminRequestRepository;
import io.groo.damda.stock.repository.StockMasterSyncHoldRepository;
import io.groo.damda.stock.service.StockMasterDerivationWriter.ApprovalApply;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketOutcome;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketPlan;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterAdminRequestStatus;
import io.groo.damda.stock.type.StockMasterSyncHoldCloseReason;
import io.groo.damda.stock.type.StockMasterSyncHoldReason;
import io.groo.damda.stock.type.StockMasterSyncHoldStatus;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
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
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 관리자 요청 처리 — 거절 사유 각각 · 버리기 · 승인(지문 같음 · 다름) · 자리 바쁨 · 예외 · 멈춘 요청 정리.
 *
 * <p>트랜잭션은 가짜 매니저로 흉내 낸다(커밋 · 되돌림은 Spring 몫). 리포지토리는 메모리 맵으로 흉내 낸다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StockMasterAdminRequestProcessorTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 29, 3, 0);
    private static final Long ADMIN = 7L;
    private static final String HASH = "a".repeat(64);

    @Mock private StockMasterAdminRequestRepository requestRepository;
    @Mock private StockMasterSyncHoldRepository holdRepository;
    @Mock private StockMasterSyncRunRecorder runRecorder;
    @Mock private StockMasterDeriver deriver;
    @Mock private StockMasterDerivationWriter writer;
    @Mock private PlatformTransactionManager transactionManager;

    private final StockMasterAdminProperties properties = new StockMasterAdminProperties();
    private final Map<Long, StockMasterAdminRequest> requests = new HashMap<>();
    private final Map<Long, StockMasterSyncHold> holds = new HashMap<>();
    private StockMasterAdminRequestProcessor processor;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        properties.setSsoUserIds(List.of(ADMIN));
        processor = new StockMasterAdminRequestProcessor(requestRepository, holdRepository, properties, runRecorder,
            deriver, writer, clock, transactionManager);
        given(requestRepository.findById(any())).willAnswer(inv -> Optional.ofNullable(requests.get(inv.<Long>getArgument(0))));
        given(holdRepository.findById(any())).willAnswer(inv -> Optional.ofNullable(holds.get(inv.<Long>getArgument(0))));
        given(requestRepository.findPendingIds()).willAnswer(inv -> requests.values().stream()
            .filter(r -> r.getStatus() == StockMasterAdminRequestStatus.PENDING).map(StockMasterAdminRequest::getRowId)
            .sorted().toList());
        given(requestRepository.claim(any(), any())).willAnswer(inv -> move(inv.getArgument(0),
            StockMasterAdminRequestStatus.PENDING, StockMasterAdminRequestStatus.PROCESSING));
        given(requestRepository.release(any(), any())).willAnswer(inv -> move(inv.getArgument(0),
            StockMasterAdminRequestStatus.PROCESSING, StockMasterAdminRequestStatus.PENDING));
        given(requestRepository.findProcessingPickedBefore(any())).willReturn(List.of());
        given(deriver.snapshot()).willReturn(new StockMasterDeriver.Snapshot(1_234,
            new ListingPlanner.Plan(Map.of(), List.of())));
        given(runRecorder.acquireExclusive(StockMasterSyncTrigger.APPROVAL)).willReturn(Optional.of(55L));
    }

    private boolean move(Long rowId, StockMasterAdminRequestStatus from, StockMasterAdminRequestStatus to) {
        StockMasterAdminRequest r = requests.get(rowId);
        if (r == null || r.getStatus() != from) {
            return false;
        }
        ReflectionTestUtils.setField(r, "status", to);
        return true;
    }

    private StockMasterSyncHold hold(long rowId, StockMarket market) {
        StockMasterSyncHold hold = StockMasterSyncHold.open(11L, market, List.of(StockMasterSyncHoldReason.MARKET_DEACTIVATE),
            new StockMasterSyncHold.Figures(100, 0, 0, 40, 1, 50, 30, 40, 200), HASH, NOW.minusHours(2));
        ReflectionTestUtils.setField(hold, "rowId", rowId);
        holds.put(rowId, hold);
        return hold;
    }

    private StockMasterAdminRequest request(long rowId, String type, Long holdRowId, String market, Long requester,
                                            String memo) {
        StockMasterAdminRequest request = StockMasterAdminRequest.pending(type, holdRowId, market, requester, "관리자", memo);
        ReflectionTestUtils.setField(request, "rowId", rowId);
        requests.put(rowId, request);
        return request;
    }

    private StockMasterAdminRequest approve(long rowId) {
        return request(rowId, "APPROVE", 1L, "US", ADMIN, "확인함");
    }

    private static MarketPlan marketPlan() {
        return new MarketPlan(StockMarket.US, 100, List.of(), List.of(), HASH);
    }

    @Nested
    @DisplayName("거절 — 사람이 읽는 한 줄로 REJECTED")
    class Rejections {

        @Test
        @DisplayName("관리자 목록이 비어 있으면 모든 요청을 거절한다")
        void emptyAllowList() {
            properties.setSsoUserIds(List.of());
            hold(1L, StockMarket.US);
            StockMasterAdminRequest r = approve(10L);

            processor.processPending();

            assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.REJECTED);
            assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.NOT_ALLOWED);
            assertThat(r.getProcessedAt()).isEqualTo(NOW);
            verify(runRecorder, never()).acquireExclusive(any());
        }

        @Test
        @DisplayName("허용 목록에 없는 요청자")
        void notAllowed() {
            hold(1L, StockMarket.US);
            StockMasterAdminRequest r = request(10L, "APPROVE", 1L, "US", 99L, "확인함");

            processor.processPending();

            assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.NOT_ALLOWED);
        }

        @Test
        @DisplayName("모르는 요청 종류")
        void unknownType() {
            hold(1L, StockMarket.US);
            StockMasterAdminRequest r = request(10L, "RERUN", 1L, "US", ADMIN, "확인함");

            processor.processPending();

            assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.REJECTED);
            assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.UNKNOWN_TYPE);
        }

        @Test
        @DisplayName("보류 아이디가 없다")
        void noHoldId() {
            StockMasterAdminRequest r = request(10L, "DISCARD", null, "US", ADMIN, "확인함");

            processor.processPending();

            assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.NO_HOLD_ID);
        }

        @Test
        @DisplayName("메모가 공백뿐이다")
        void blankMemo() {
            hold(1L, StockMarket.US);
            StockMasterAdminRequest r = request(10L, "APPROVE", 1L, "US", ADMIN, "  \t ");

            processor.processPending();

            assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.BLANK_MEMO);
        }

        @Test
        @DisplayName("보류가 없거나 OPEN 이 아니다")
        void holdMissingOrClosed() {
            StockMasterAdminRequest missing = request(10L, "APPROVE", 404L, "US", ADMIN, "확인함");
            hold(1L, StockMarket.US).discard(3L, NOW);
            StockMasterAdminRequest closed = request(11L, "APPROVE", 1L, "US", ADMIN, "확인함");

            processor.processPending();

            assertThat(missing.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.HOLD_NOT_OPEN);
            assertThat(closed.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.HOLD_NOT_OPEN);
            verify(writer, never()).applyMarketIfPlan(any(), anyList(), any());
        }

        @Test
        @DisplayName("요청 시장이 보류의 시장과 다르다")
        void marketMismatch() {
            hold(1L, StockMarket.US);
            StockMasterAdminRequest r = request(10L, "DISCARD", 1L, "KOSPI", ADMIN, "확인함");

            processor.processPending();

            assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.MARKET_MISMATCH);
            assertThat(holds.get(1L).getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
        }
    }

    @Test
    @DisplayName("버리기 — 보류 DISCARDED · 요청 DONE, 종목 마스터는 건드리지 않는다")
    void discard() {
        StockMasterSyncHold hold = hold(1L, StockMarket.US);
        StockMasterAdminRequest r = request(10L, "DISCARD", 1L, "US", ADMIN, "원천 사고");

        processor.processPending();

        assertThat(hold.getStatus()).isEqualTo(StockMasterSyncHoldStatus.DISCARDED);
        assertThat(hold.getCloseReason()).isEqualTo(StockMasterSyncHoldCloseReason.DISCARDED);
        assertThat(hold.getCloseRequestRowId()).isEqualTo(10L);
        assertThat(hold.getClosedAt()).isEqualTo(NOW);
        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.DONE);
        assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.DISCARDED);
        verify(runRecorder, never()).acquireExclusive(any());
        verify(writer, never()).applyMarketIfPlan(any(), anyList(), any());
    }

    @Test
    @DisplayName("승인 · 지문 같음 — 반영하고 보류 APPROVED · 요청 DONE(회차 아이디), 회차는 시장 1행 APPLIED 로 끝낸다")
    void approveSamePlan() {
        StockMasterSyncHold hold = hold(1L, StockMarket.US);
        StockMasterAdminRequest r = approve(10L);
        given(writer.applyMarketIfPlan(eq(StockMarket.US), anyList(), eq(HASH))).willReturn(new ApprovalApply(marketPlan(),
            Optional.of(new MarketOutcome(100, 0, 0, 40, 60, 0, 40))));

        processor.processPending();

        assertThat(hold.getStatus()).isEqualTo(StockMasterSyncHoldStatus.APPROVED);
        assertThat(hold.getCloseReason()).isEqualTo(StockMasterSyncHoldCloseReason.APPROVED);
        assertThat(hold.getCloseRequestRowId()).isEqualTo(10L);
        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.DONE);
        assertThat(r.getRunRowId()).isEqualTo(55L);
        assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.APPROVED);

        ArgumentCaptor<StockMasterSyncReport> report = ArgumentCaptor.forClass(StockMasterSyncReport.class);
        verify(runRecorder).recordFinish(eq(55L), report.capture());
        assertThat(report.getValue().files()).isEmpty();
        assertThat(report.getValue().derive().sourceCount()).isEqualTo(1_234);
        assertThat(report.getValue().derive().deactivated()).isEqualTo(40);
        assertThat(report.getValue().derive().markets()).singleElement()
            .satisfies(m -> assertThat(m.status()).isEqualTo(StockMasterSyncMarketStatus.APPLIED));
        assertThat(StockMasterSyncRunRecorder.statusOf(report.getValue()))
            .isEqualTo(io.groo.damda.stock.type.StockMasterSyncRunStatus.SUCCEEDED);
    }

    @Test
    @DisplayName("승인 · 지문 다름 — 반영하지 않고 보류 EXPIRED(PLAN_CHANGED) · 요청 EXPIRED, 시장 결과는 UNCHANGED")
    void approveChangedPlan() {
        StockMasterSyncHold hold = hold(1L, StockMarket.US);
        StockMasterAdminRequest r = approve(10L);
        given(writer.applyMarketIfPlan(eq(StockMarket.US), anyList(), eq(HASH)))
            .willReturn(new ApprovalApply(marketPlan(), Optional.empty()));

        processor.processPending();

        assertThat(hold.getStatus()).isEqualTo(StockMasterSyncHoldStatus.EXPIRED);
        assertThat(hold.getCloseReason()).isEqualTo(StockMasterSyncHoldCloseReason.PLAN_CHANGED);
        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.EXPIRED);
        assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.EXPIRED);
        ArgumentCaptor<StockMasterSyncReport> report = ArgumentCaptor.forClass(StockMasterSyncReport.class);
        verify(runRecorder).recordFinish(eq(55L), report.capture());
        assertThat(report.getValue().derive().markets()).singleElement().satisfies(m -> {
            assertThat(m.status()).isEqualTo(StockMasterSyncMarketStatus.UNCHANGED);
            assertThat(m.activeBefore()).isEqualTo(100);
        });
    }

    @Test
    @DisplayName("승인 · 활성 원천이 통째로 없으면 지문을 비교하지 않는다 — 요청 FAILED, 보류는 열어 둔다")
    void approveWithoutAnySource() {
        StockMasterSyncHold hold = hold(1L, StockMarket.US);
        StockMasterAdminRequest r = approve(10L);
        given(deriver.snapshot()).willReturn(new StockMasterDeriver.Snapshot(0,
            new ListingPlanner.Plan(Map.of(), List.of())));

        processor.processPending();

        verify(writer, never()).applyMarketIfPlan(any(), anyList(), any());
        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.FAILED);
        assertThat(hold.getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
        verify(runRecorder).recordFailure(eq(55L), any());
    }

    @Test
    @DisplayName("승인 · 자리를 잡는 사이 보류가 닫혔다 — 반영하지 않고 거절")
    void holdClosedWhileAcquiring() {
        StockMasterSyncHold hold = hold(1L, StockMarket.US);
        StockMasterAdminRequest r = approve(10L);
        given(runRecorder.acquireExclusive(StockMasterSyncTrigger.APPROVAL)).willAnswer(inv -> {
            hold.expire(StockMasterSyncHoldCloseReason.AUTO_APPLIED, null, NOW);
            return Optional.of(55L);
        });

        processor.processPending();

        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.REJECTED);
        assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.HOLD_NOT_OPEN);
        verify(writer, never()).applyMarketIfPlan(any(), anyList(), any());
        verify(runRecorder).recordFinish(eq(55L), any());
    }

    @Test
    @DisplayName("동기화 중이라 자리를 못 잡으면 요청을 PENDING 으로 되돌리고 이번 주기를 끝낸다 — SKIPPED 회차는 없다")
    void busyReleasesAndStops() {
        hold(1L, StockMarket.US);
        hold(2L, StockMarket.KOSPI);
        StockMasterAdminRequest first = approve(10L);
        StockMasterAdminRequest second = request(11L, "DISCARD", 2L, "KOSPI", ADMIN, "버림");
        given(runRecorder.acquireExclusive(StockMasterSyncTrigger.APPROVAL)).willReturn(Optional.empty());

        processor.processPending();

        assertThat(first.getStatus()).isEqualTo(StockMasterAdminRequestStatus.PENDING);
        assertThat(first.getProcessedAt()).isNull();
        assertThat(second.getStatus()).isEqualTo(StockMasterAdminRequestStatus.PENDING);
        verify(requestRepository).release(eq(10L), any());
        verify(requestRepository, never()).claim(eq(11L), any());
        verify(runRecorder, never()).recordFinish(any(), any());
    }

    @Test
    @DisplayName("다른 서버가 먼저 가져간 요청은 건너뛴다")
    void claimLostIsSkipped() {
        hold(1L, StockMarket.US);
        StockMasterAdminRequest r = request(10L, "DISCARD", 1L, "US", ADMIN, "버림");
        given(requestRepository.claim(eq(10L), any())).willReturn(false);

        processor.processPending();

        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.PENDING);
        assertThat(holds.get(1L).getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
    }

    @Test
    @DisplayName("처리 중 예외 — 요청 FAILED, result_message 에는 정해진 한 줄만(예외 문구 · SQL 이 새지 않는다)")
    void exceptionDoesNotLeak() {
        hold(1L, StockMarket.US);
        StockMasterAdminRequest r = approve(10L);
        RuntimeException boom = new IllegalStateException("could not execute statement [update stock_master set ...] SQLSTATE 23000");
        willThrow(boom).given(writer).applyMarketIfPlan(any(), anyList(), any());

        processor.processPending();

        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.FAILED);
        assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.FAILED)
            .doesNotContain("SQL", "stock_master", "Exception");
        assertThat(holds.get(1L).getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
        verify(runRecorder).recordFailure(55L, boom);
    }

    @Test
    @DisplayName("자리 잡기 기록 오류도 FAILED 로 닫는다")
    void acquireErrorFails() {
        hold(1L, StockMarket.US);
        StockMasterAdminRequest r = approve(10L);
        willThrow(new IllegalStateException("DB 끊김")).given(runRecorder).acquireExclusive(any());

        processor.processPending();

        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.FAILED);
        assertThat(r.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.FAILED);
    }

    @Test
    @DisplayName("PROCESSING 으로 오래 남은 요청은 '처리 중 멈춤' 으로 FAILED — 기준은 설정(기본 10분)")
    void sweepsStuck() {
        StockMasterAdminRequest stuck = approve(10L);
        ReflectionTestUtils.setField(stuck, "status", StockMasterAdminRequestStatus.PROCESSING);
        given(requestRepository.findProcessingPickedBefore(NOW.minus(Duration.ofMinutes(10)))).willReturn(List.of(stuck));

        processor.processPending();

        assertThat(stuck.getStatus()).isEqualTo(StockMasterAdminRequestStatus.FAILED);
        assertThat(stuck.getResultMessage()).isEqualTo(StockMasterAdminRequestProcessor.STUCK);
        assertThat(stuck.getProcessedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("멈춘 요청 정리가 실패해도 이번 주기 처리는 계속한다")
    void sweepFailureDoesNotStop() {
        hold(1L, StockMarket.US);
        StockMasterAdminRequest r = request(10L, "DISCARD", 1L, "US", ADMIN, "버림");
        willThrow(new IllegalStateException("x")).given(requestRepository).findProcessingPickedBefore(any());

        processor.processPending();

        assertThat(r.getStatus()).isEqualTo(StockMasterAdminRequestStatus.DONE);
    }
}
