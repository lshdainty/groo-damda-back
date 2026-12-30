package io.groo.damda.asset.service;

import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.domain.AssetTrade;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTradeRepository;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto.CreateTradeCommand;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.expense.domain.Expense;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;

/**
 * 매매 뒤 평가(HOLDING) 앵커가 <b>지금</b> 평가에 보이는지 — 날짜가 아니라 시각으로 판정한다.
 *
 * <p>QA(2026-12-03, dev): 17:26 에 자산을 편집해 평가 앵커를 남긴 뒤 같은 날 10:00 · 11:00 · 12:00 로 매매 3건을
 * 적으면, 매매 앵커가 전부 17:26 앵커 앞에 떨어져 지금 평가가 편집 때 값으로 남았다. 소급 판정이
 * "지난 <b>날짜</b>" 라 오늘의 이른 시각이 빠졌기 때문이다.
 *
 * <p>평가는 실제 집계 규칙대로 흉내 낸다 — 기준시각 이하 앵커 중 (시각, 기록 순서)가 가장 늦은 것.
 * "실제 평가" 는 지금 보유 상태(평가액이 있으면 그것, 없으면 원가)의 합이다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("매매 뒤 평가 앵커 — 시각 판정")
class TradeValuationAnchorTimeTest {

    @Mock private AssetTradeRepository tradeRepository;
    @Mock private AssetHoldingRepository holdingRepository;
    @Mock private AssetRepository assetRepository;
    @Mock private UserRepository userRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private AssetBalanceHistoryService balanceHistoryService;
    @Mock private UserClock userClock;
    @Mock private AssetService assetService;
    @Mock private io.groo.damda.stock.service.StockMasterResolver stockMasterResolver;
    @InjectMocks private AssetTradeServiceImpl sut;

    private static final long USER_ID = 1L;
    private static final long ASSET_ID = 11L;
    private static final String SAMSUNG = "005930";
    private static final String AAPL = "AAPL";
    /** [userClock] 지금 — QA 가 매매를 적은 시각. */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 17, 30);
    /** [userClock] 자산 편집으로 남은 평가 앵커 시각. */
    private static final LocalDateTime EDITED_AT = LocalDateTime.of(2026, 12, 3, 17, 26);
    /** 편집 폼으로 담은 보유의 평가액. */
    private static final long FORM_VALUE = 1_000_000L;

    /** HOLDING 앵커 한 줄 — seq 는 row_id 처럼 기록 순서다(같은 시각이면 큰 쪽이 이긴다). */
    private record Anchor(LocalDateTime at, long value, int seq) {}

    private Asset account;
    private final List<AssetHolding> holdings = new ArrayList<>();
    private final List<AssetTrade> trades = new ArrayList<>();
    private final List<Expense> expenses = new ArrayList<>();
    private final List<Anchor> anchors = new ArrayList<>();

    @BeforeEach
    void setUp() {
        User user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        given(userRepository.findById(USER_ID)).willReturn(Optional.of(user));
        given(userClock.now(USER_ID)).willReturn(NOW);

        account = Asset.createAsset(user, "증권", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(account, "rowId", ASSET_ID);
        given(assetRepository.findById(ASSET_ID)).willReturn(Optional.of(account));

        given(holdingRepository.findActiveByAsset(ASSET_ID)).willAnswer(inv -> holdings.stream()
            .filter(h -> h.getIsDeleted() == YNType.N).toList());
        willAnswer(inv -> {
            AssetHolding h = inv.getArgument(0);
            if (h.getRowId() == null) {
                ReflectionTestUtils.setField(h, "rowId", 500L + holdings.size());
            }
            if (!holdings.contains(h)) {
                holdings.add(h);
            }
            return h;
        }).given(holdingRepository).save(any(AssetHolding.class));

        willAnswer(inv -> {
            AssetTrade t = inv.getArgument(0);
            ReflectionTestUtils.setField(t, "rowId", (long) (trades.size() + 1));
            trades.add(t);
            return t;
        }).given(tradeRepository).save(any(AssetTrade.class));
        given(tradeRepository.findById(any())).willAnswer(inv -> {
            Long id = inv.getArgument(0);
            return trades.stream().filter(t -> id.equals(t.getRowId())).findFirst();
        });
        given(tradeRepository.findForReplay(any(), any(), any())).willAnswer(inv -> {
            Long holdingRowId = inv.getArgument(1);
            String key = inv.getArgument(2);
            return trades.stream()
                .filter(t -> t.getIsDeleted() == YNType.N)
                .filter(t -> (holdingRowId != null && holdingRowId.equals(t.getHoldingRowId()))
                    || (t.getHoldingRowId() == null && key != null && key.equals(t.getHoldingKey())))
                .sorted(Comparator.comparing(AssetTrade::getTradeDate).thenComparing(AssetTrade::getRowId))
                .toList();
        });
        willAnswer(inv -> {
            Expense e = inv.getArgument(0);
            ReflectionTestUtils.setField(e, "rowId", 900L + expenses.size());
            expenses.add(e);
            return e;
        }).given(expenseRepository).save(any(Expense.class));
        given(expenseRepository.findById(any())).willAnswer(inv -> {
            Long id = inv.getArgument(0);
            return expenses.stream().filter(e -> id.equals(e.getRowId())).findFirst();
        });

        willAnswer(inv -> {
            anchors.add(new Anchor(inv.getArgument(2), inv.getArgument(1), anchors.size()));
            return null;
        }).given(balanceHistoryService).recordValuation(any(), anyLong(), any());
        given(balanceHistoryService.balanceAt(any(), any()))
            .willReturn(new AssetBalanceHistoryService.Split(0L, 0L));
        given(balanceHistoryService.valuationAnchorTimesAfter(any(), any())).willAnswer(inv -> {
            LocalDateTime after = inv.getArgument(1);
            return anchors.stream().map(Anchor::at).filter(t -> t.isAfter(after)).distinct().sorted().toList();
        });

        // QA 1단계 — 17:26 에 자산을 편집해 보유(평가액 1,000,000)를 담고 평가 앵커를 남겼다.
        holdings.add(AssetHolding.create(account, HoldingType.STOCK, YNType.N, null, null,
            BigDecimal.ONE, "적립식 펀드", FORM_VALUE, FORM_VALUE, 0));
        anchors.add(new Anchor(EDITED_AT, FORM_VALUE, anchors.size()));
    }

    // === 헬퍼 ==================================================================

    private static CreateTradeCommand buy(String qty, long amount, LocalDateTime at) {
        return new CreateTradeCommand(USER_ID, ASSET_ID, TradeType.BUY, HoldingType.STOCK,
            null, SAMSUNG, true, new BigDecimal(qty), amount, 0L, at, null, null);
    }

    private static CreateTradeCommand fxBuy(String qty, String usd, String rate, LocalDateTime at) {
        return new CreateTradeCommand(USER_ID, ASSET_ID, TradeType.BUY, HoldingType.STOCK, null, AAPL, true,
            new BigDecimal(qty), null, null, at, null, null,
            "USD", new BigDecimal(usd), BigDecimal.ZERO, new BigDecimal(rate));
    }

    private static LocalDateTime today(int hour) {
        return LocalDateTime.of(2026, 12, 3, hour, 0);
    }

    /** 집계 규칙 그대로 — 기준시각 이하 앵커 중 (시각, 기록 순서)가 가장 늦은 값. */
    private long holdingBalanceAt(LocalDateTime at) {
        return anchors.stream()
            .filter(a -> !a.at().isAfter(at))
            .max(Comparator.comparing(Anchor::at).thenComparingInt(Anchor::seq))
            .map(Anchor::value)
            .orElse(0L);
    }

    /** 실제 평가 — 지금 보유의 합(평가액이 있으면 그것, 없으면 원가). */
    private long actualValuation() {
        return holdings.stream().filter(h -> h.getIsDeleted() == YNType.N)
            .mapToLong(h -> h.getHoldingValue() != null ? h.getHoldingValue()
                : h.getTotalCost() != null ? h.getTotalCost() : 0L)
            .sum();
    }

    /**
     * 그 시각에 맞는 평가 — 편집 보유 + 그 시각 이전(같은 시각 포함)에 일어난 활성 원화 매매의 원가.
     * 지금보다 늦은 매매가 남아 있으면 지금 보유(실제 평가)와 다르다.
     */
    private long valuationAsOf(LocalDateTime at) {
        return FORM_VALUE + trades.stream()
            .filter(t -> t.getIsDeleted() == YNType.N && !t.getTradeDate().isAfter(at))
            .mapToLong(AssetTrade::getCostDelta)
            .sum();
    }

    /**
     * 규칙 전에 저장된 "지금보다 늦은 시각" 매매를 만든다 — 그때는 매매 시각에만 앵커를 찍었다.
     * 시계를 그 시각으로 잠깐 옮겨 적고(매매 시각 = 지금이라 앵커 한 번) 지금으로 되돌린다.
     */
    private void legacyLaterTrade(long amount, LocalDateTime at) {
        given(userClock.now(USER_ID)).willReturn(at);
        sut.createTrade(buy("1", amount, at));
        given(userClock.now(USER_ID)).willReturn(NOW);
    }

    private List<LocalDateTime> anchorTimesAfterSetup() {
        return anchors.stream().skip(1).map(Anchor::at).toList();
    }

    // === 생성 ==================================================================

    @Nested
    @DisplayName("매매 생성")
    class Create {

        @Test
        @DisplayName("QA 재현 — 편집 앵커(17:26) 뒤 같은 날 10 · 11 · 12시 매매 3건 → 지금 평가 = 실제 평가")
        void sameDayEarlierTradesAfterEdit() {
            sut.createTrade(buy("1", 100_000L, today(10)));
            sut.createTrade(buy("2", 200_000L, today(11)));
            sut.createTrade(buy("1", 110_000L, today(12)));

            // 편집 보유 1,000,000 + 삼성 원가 410,000
            assertThat(actualValuation()).isEqualTo(1_410_000L);
            assertThat(holdingBalanceAt(NOW)).isEqualTo(1_410_000L);
            // 매매 시각에도 찍는다 — 그 시각부터 보유가 바뀌었다
            assertThat(anchorTimesAfterSetup()).contains(today(10), today(11), today(12), NOW);
        }

        @Test
        @DisplayName("달러 결제 매매도 같다 — 같은 날 이른 시각 3건 → 지금 평가 = 실제 평가(외화 줄 포함)")
        void sameDayEarlierFxTradesAfterEdit() {
            sut.createTrade(fxBuy("1", "100", "1400", today(10)));
            sut.createTrade(fxBuy("2", "200", "1500", today(11)));
            sut.createTrade(fxBuy("1", "110", "1500", today(12)));

            // 편집 보유 1,000,000 + AAPL 원가(140,000 + 300,000 + 165,000) + 달러 줄 −410 × 1400(줄 환율) = −574,000
            assertThat(actualValuation()).isEqualTo(1_031_000L);
            assertThat(holdingBalanceAt(NOW)).isEqualTo(actualValuation());
            assertThat(anchorTimesAfterSetup()).contains(today(10), today(11), today(12), NOW);
        }

        @Test
        @DisplayName("지난 날짜 매매도 지금에 찍는다(기존 동작 유지)")
        void pastDateTrade() {
            sut.createTrade(buy("1", 100_000L, LocalDateTime.of(2026, 12, 1, 10, 0)));

            assertThat(holdingBalanceAt(NOW)).isEqualTo(1_100_000L);
            assertThat(anchorTimesAfterSetup()).containsExactly(LocalDateTime.of(2026, 12, 1, 10, 0), NOW);
        }

        @Test
        @DisplayName("규칙 전 나중 시각 매매(18시)가 남은 채 지금 매매를 적으면, 18시가 와도 지금 매매가 빠지지 않는다")
        void laterLegacyTradeKeepsNewTradeAfterItsTime() {
            LocalDateTime later = today(18);
            legacyLaterTrade(60_000L, later);

            sut.createTrade(buy("1", 20_100L, NOW));

            // 18시 앵커(규칙 전 매매가 찍은 1,060,000)를 지금 보유로 다시 찍는다
            assertThat(holdingBalanceAt(today(19))).isEqualTo(valuationAsOf(today(19))).isEqualTo(1_080_100L);
        }

        @Test
        @DisplayName("지금과 같은 시각의 매매 — 매매 시각 앵커가 곧 지금 앵커라 한 번만 찍는다")
        void tradeAtNow() {
            sut.createTrade(buy("1", 100_000L, NOW));

            assertThat(anchorTimesAfterSetup()).containsExactly(NOW);
            assertThat(holdingBalanceAt(NOW)).isEqualTo(1_100_000L);
        }
    }

    // === 취소 ==================================================================

    @Nested
    @DisplayName("매매 취소")
    class Cancel {

        @Test
        @DisplayName("QA 재현 뒤 11시 매매 취소 → 지금 평가 = 실제 평가")
        void cancelSameDayEarlierTrade() {
            sut.createTrade(buy("1", 100_000L, today(10)));
            sut.createTrade(buy("2", 200_000L, today(11)));
            sut.createTrade(buy("1", 110_000L, today(12)));

            sut.deleteTrade(2L, USER_ID);

            assertThat(actualValuation()).isEqualTo(1_210_000L);
            assertThat(holdingBalanceAt(NOW)).isEqualTo(1_210_000L);
            // 11시 앵커(취소한 매매가 든 값)는 같은 시각의 새 앵커가 덮는다
            assertThat(holdingBalanceAt(today(11))).isEqualTo(1_210_000L);
        }

        @Test
        @DisplayName("달러 결제 매매 취소 → 지금 평가 = 실제 평가")
        void cancelFxTrade() {
            sut.createTrade(fxBuy("1", "100", "1400", today(10)));
            sut.createTrade(fxBuy("2", "200", "1500", today(11)));

            sut.deleteTrade(1L, USER_ID);

            // 편집 보유 1,000,000 + AAPL 300,000 + 달러 줄 −200 × 1400 = −280,000
            assertThat(actualValuation()).isEqualTo(1_020_000L);
            assertThat(holdingBalanceAt(NOW)).isEqualTo(actualValuation());
        }

        @Test
        @DisplayName("규칙 전 나중 시각 매매(18시) 취소 — 지금에도 찍고, 18시가 와도 되살아나지 않는다")
        void cancelLegacyLaterTrade() {
            LocalDateTime later = today(18);
            legacyLaterTrade(100_000L, later);

            sut.deleteTrade(1L, USER_ID);

            assertThat(holdingBalanceAt(NOW)).isEqualTo(FORM_VALUE);
            assertThat(holdingBalanceAt(today(19))).isEqualTo(FORM_VALUE).isEqualTo(actualValuation());
            assertThat(anchorTimesAfterSetup()).containsExactly(later, later, NOW);
        }

        @Test
        @DisplayName("QA 재현 — 나중 시각 매매(18시)와 지금 매매를 함께 적고 지금 매매 · 나중 매매 순으로 취소 → 순자산이 원래대로")
        void cancelNowThenLegacyLater() {
            legacyLaterTrade(60_000L, today(18));
            sut.createTrade(buy("1", 20_100L, NOW));

            sut.deleteTrade(2L, USER_ID);
            sut.deleteTrade(1L, USER_ID);

            assertThat(holdingBalanceAt(NOW)).isEqualTo(FORM_VALUE);
            assertThat(holdingBalanceAt(today(19))).isEqualTo(FORM_VALUE);
        }

        @Test
        @DisplayName("QA 재현 — 같은 두 매매를 나중 매매 · 지금 매매 순으로 취소해도 원래대로")
        void cancelLegacyLaterThenNow() {
            legacyLaterTrade(60_000L, today(18));
            sut.createTrade(buy("1", 20_100L, NOW));

            sut.deleteTrade(1L, USER_ID);
            // 나중 매매만 지운 사이에도 지금 평가는 지금 매매만 품는다
            assertThat(holdingBalanceAt(NOW)).isEqualTo(valuationAsOf(NOW)).isEqualTo(1_020_100L);
            sut.deleteTrade(2L, USER_ID);

            assertThat(holdingBalanceAt(NOW)).isEqualTo(FORM_VALUE);
            assertThat(holdingBalanceAt(today(19))).isEqualTo(FORM_VALUE);
        }
    }
}
