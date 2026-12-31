package io.groo.damda.stock.service;

import io.groo.damda.stock.config.StockMasterSyncHoldProperties;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository.SourceRow;
import io.groo.damda.stock.service.StockMasterDerivationWriter.Decision;
import io.groo.damda.stock.service.StockMasterDerivationWriter.Kind;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketOutcome;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketPlan;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.support.stock.StockMasterFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 파생의 시장 격리 — 한 시장의 계획 · 재계산 실패가 다른 시장을 막지 않는다. 쓰기는 목이다.
 *
 * <p>원천은 코스피 한 종목 · 코스닥 한 종목. 코스피 계획이 비활성 31건(기준 30)이라 보류 대상이고 코스닥은 바뀐 것이 없다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StockMasterDeriverIsolationTest {

    private static final StockMasterSyncContext SCHEDULE = new StockMasterSyncContext(StockMasterSyncTrigger.SCHEDULE, 11L);

    /** 원천이 있는 시장. */
    private static final Set<StockMarket> LISTED = EnumSet.of(StockMarket.KOSPI, StockMarket.KOSDAQ);

    @Mock private StockMasterSourceRepository sourceRepository;
    @Mock private StockMasterDerivationWriter writer;
    @Mock private StockMasterSyncHoldService holdService;

    private StockMasterDeriver deriver;

    @BeforeEach
    void setUp() {
        deriver = new StockMasterDeriver(sourceRepository, writer,
            new StockMasterHoldJudge(new StockMasterSyncHoldProperties()), holdService);
        given(sourceRepository.findActiveRows(any(), any(), anyInt())).willReturn(List.of());
        given(sourceRepository.findActiveRows(eq(MasterFile.KIS_KOSPI), any(), anyInt()))
            .willReturn(List.of(row(1L, MasterFile.KIS_KOSPI, "005930")));
        given(sourceRepository.findActiveRows(eq(MasterFile.KIS_KOSDAQ), any(), anyInt()))
            .willReturn(List.of(row(2L, MasterFile.KIS_KOSDAQ, "035720")));
        // 나머지 시장은 상장 목록도 활성 행도 없다
        given(writer.planMarket(any(), anyList())).willAnswer(inv -> plan(inv.getArgument(0), 0, "empty"));
        given(writer.planMarket(eq(StockMarket.KOSDAQ), anyList())).willReturn(plan(StockMarket.KOSDAQ, 0, "kosdaq"));
        given(writer.applyMarket(any(), anyList())).willReturn(new MarketOutcome(1, 0, 0, 0, 1, 0, 0));
    }

    private static SourceRow row(Long rowId, MasterFile file, String symbol) {
        return new SourceRow(rowId, file, file.getSourceMarket(), symbol, null, "종목" + symbol, null, "ST", "KRW", null,
            null, SourceMatchStatus.UNMATCHED);
    }

    private static MarketPlan plan(StockMarket market, int deactivates, String hash) {
        List<StockMaster> deactivations = IntStream.range(0, deactivates)
            .mapToObj(i -> StockMasterFixtures.stock(market, "D" + i, null, "종목" + i, null, StockSecurityType.STOCK, "KRW"))
            .toList();
        // 상장이 있는 시장은 결정이 하나 이상이다(없으면 상장 목록이 빈 시장으로 본다)
        List<Decision> decisions = LISTED.contains(market) ? List.of(new Decision(Kind.UNCHANGED, null, null, List.of()))
            : List.of();
        return new MarketPlan(market, 100, decisions, deactivations, hash);
    }

    private static MarketResult market(StockMasterDeriveResult result, StockMarket market) {
        return result.markets().stream().filter(m -> m.market() == market).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("보류할 시장은 보류 직전에 다시 계산한 계획으로 적는다")
    void holdUsesRecomputedPlan() {
        MarketPlan recomputed = plan(StockMarket.KOSPI, 32, "second");
        given(writer.planMarket(eq(StockMarket.KOSPI), anyList()))
            .willReturn(plan(StockMarket.KOSPI, 31, "first"), recomputed);
        given(holdService.hold(any(), any(), any(), any())).willReturn(77L);

        StockMasterDeriveResult result = deriver.derive(SCHEDULE);

        ArgumentCaptor<MarketPlan> held = ArgumentCaptor.forClass(MarketPlan.class);
        verify(holdService).hold(eq(11L), held.capture(), any(), any());
        assertThat(held.getValue()).isSameAs(recomputed);
        assertThat(market(result, StockMarket.KOSPI).holdRowId()).isEqualTo(77L);
        verify(writer, never()).applyMarket(eq(StockMarket.KOSPI), anyList());
    }

    @Test
    @DisplayName("보류할 시장의 재계산이 실패하면 그 시장만 FAILED — 반영도 보류도 없고 다른 시장은 반영한다")
    void recomputeFailureIsIsolated() {
        given(writer.planMarket(eq(StockMarket.KOSPI), anyList()))
            .willReturn(plan(StockMarket.KOSPI, 31, "first"))
            .willThrow(new IllegalStateException("재계산 실패"));

        StockMasterDeriveResult result = deriver.derive(SCHEDULE);

        assertThat(market(result, StockMarket.KOSPI).status()).isEqualTo(StockMasterSyncMarketStatus.FAILED);
        assertThat(market(result, StockMarket.KOSPI).errorMessage()).isEqualTo("재계산 실패");
        assertThat(result.failedMarkets()).isEqualTo(1);
        assertThat(result.heldMarkets()).isZero();
        verify(holdService, never()).hold(any(), any(), any(), any());
        verify(writer, never()).applyMarket(eq(StockMarket.KOSPI), anyList());
        verify(writer).applyMarket(eq(StockMarket.KOSDAQ), anyList());
    }

    @Test
    @DisplayName("빈 시장의 계획 계산이 실패해도 그 시장만 FAILED — 다른 시장은 반영한다")
    void emptyMarketPlanFailureIsIsolated() {
        given(writer.planMarket(eq(StockMarket.KOSPI), anyList())).willReturn(plan(StockMarket.KOSPI, 0, "h"));
        given(writer.planMarket(eq(StockMarket.HNX), anyList())).willThrow(new IllegalStateException("읽기 실패"));

        StockMasterDeriveResult result = deriver.derive(SCHEDULE);

        assertThat(market(result, StockMarket.HNX).status()).isEqualTo(StockMasterSyncMarketStatus.FAILED);
        assertThat(market(result, StockMarket.JKT).status()).isEqualTo(StockMasterSyncMarketStatus.SKIPPED_EMPTY);
        verify(writer).applyMarket(eq(StockMarket.KOSDAQ), anyList());
    }
}
