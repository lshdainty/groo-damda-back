package io.groo.damda.asset.service;

import io.groo.core.exception.BusinessException;
import io.groo.core.exception.InvalidValueException;
import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.domain.AssetTrade;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTradeRepository;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto.CreateTradeCommand;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.common.exception.DeskErrorCode;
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
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 매수 · 매도 달러 결제(2-C) — 원화 예수금은 그대로, 달러 예수금 줄이 정확히 움직이고 취소로 정확히 돌아온다.
 *
 * <p>원화 금액은 서버가 정한다 — 매수 costKrw = round((금액+수수료)×환율), 매도 proceedsKrw = round((금액−수수료)×환율),
 * feeKrw = round(수수료×환율). 원가 · 실현손익은 원화 그대로(길 A).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TradeFxSettlementTest {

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
    private static final long USD_ASSET_ID = 12L;
    private static final String AAPL = "AAPL";
    /** [userClock] 지금 — 시험의 매매(12월 1 ~ 5일)가 모두 오늘 이전이 되게(매매는 오늘까지만, QA 12-25 결정 6). */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 12, 0);

    private User user;
    private Asset account;
    private final List<AssetHolding> holdings = new ArrayList<>();
    private final List<AssetTrade> trades = new ArrayList<>();
    private final List<Expense> expenses = new ArrayList<>();
    /** 마지막 HOLDING 앵커와 그 시각들. */
    private long holdingValuation;
    private final List<LocalDateTime> valuationTimes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        given(userRepository.findById(USER_ID)).willReturn(Optional.of(user));
        given(userClock.now(USER_ID)).willReturn(NOW);

        account = Asset.createAsset(user, "증권", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(account, "rowId", ASSET_ID);
        given(assetRepository.findById(ASSET_ID)).willReturn(Optional.of(account));
        Asset usdAccount = Asset.createAsset(user, "달러 증권", AssetType.INVESTMENT, 0L, "USD",
            new BigDecimal("1300"), null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(usdAccount, "rowId", USD_ASSET_ID);
        given(assetRepository.findById(USD_ASSET_ID)).willReturn(Optional.of(usdAccount));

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
                .sorted(java.util.Comparator.comparing(AssetTrade::getTradeDate)
                    .thenComparing(AssetTrade::getRowId))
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
            holdingValuation = inv.getArgument(1);
            valuationTimes.add(inv.getArgument(2));
            return null;
        }).given(balanceHistoryService).recordValuation(any(), anyLong(), any());
        given(balanceHistoryService.balanceAt(any(), any()))
            .willReturn(new AssetBalanceHistoryService.Split(5_000L, 0L));
    }

    // === 헬퍼 ==================================================================

    private static CreateTradeCommand fx(TradeType type, String qty, String amount, String fee, String rate,
                                         int day) {
        return new CreateTradeCommand(USER_ID, ASSET_ID, type, HoldingType.STOCK, null, AAPL, true,
            new BigDecimal(qty), null, null, LocalDateTime.of(2026, 12, day, 10, 0), null, null,
            "USD", amount == null ? null : new BigDecimal(amount), fee == null ? null : new BigDecimal(fee),
            rate == null ? null : new BigDecimal(rate));
    }

    private AssetHolding usdLine() {
        return holdings.stream().filter(h -> h.isFxCash() && h.getIsDeleted() == YNType.N)
            .findFirst().orElse(null);
    }

    private AssetHolding aapl() {
        return holdings.stream().filter(h -> !h.isFxCash() && AAPL.equals(h.holdingKey())
            && h.getIsDeleted() == YNType.N).findFirst().orElse(null);
    }

    private AssetHolding seedLine(String amount, String rate) {
        AssetHolding line = AssetHolding.createFxCash(account, "USD", new BigDecimal(amount), new BigDecimal(rate), 0);
        ReflectionTestUtils.setField(line, "rowId", 77L);
        holdings.add(line);
        return line;
    }

    private static void assertCode(Runnable call, DeskErrorCode code) {
        assertThatThrownBy(call::run)
            .isInstanceOf(InvalidValueException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(code));
    }

    // === 금액 ===================================================================

    @Nested
    @DisplayName("원화 금액 — 서버가 1회 반올림")
    class Amounts {

        @Test
        @DisplayName("매수 — cost = round((금액+수수료)×환율), fee = round(수수료×환율), amount = cost − fee")
        void buy() {
            AssetTradeServiceDto.TradeInfo info =
                sut.createTrade(fx(TradeType.BUY, "10", "1234.56", "1.23", "1385.5", 3));

            // (1234.56 + 1.23) × 1385.5 = 1,712,187.045 → 1,712,187 / 1.23 × 1385.5 = 1,704.165 → 1,704
            assertThat(info.amount()).isEqualTo(1_710_483L);
            assertThat(info.fee()).isEqualTo(1_704L);
            assertThat(aapl().getTotalCost()).isEqualTo(1_712_187L);
            assertThat(info.settlementCurrency()).isEqualTo("USD");
            assertThat(info.fxAmount()).isEqualByComparingTo("1234.56");
            assertThat(info.fxFee()).isEqualByComparingTo("1.23");
            assertThat(info.fxRate()).isEqualByComparingTo("1385.5");
            // 원화 예수금은 그대로 — 매매 flow 가 안 남는다
            verify(balanceHistoryService, never()).recordTrade(any(), any(), any(Long.class), any());
            // 달러 줄이 없어서 이 매매의 환율로 만들고 −(금액+수수료)
            assertThat(usdLine().getQuantity()).isEqualByComparingTo("-1235.79");
            assertThat(usdLine().getExchangeRate()).isEqualByComparingTo("1385.5");
            // HOLDING = 주식 원가 + 달러 줄 평가 round(−1235.79 × 1385.5 = −1,712,187.045) = −1,712,187
            assertThat(holdingValuation).isEqualTo(0L);
        }

        @Test
        @DisplayName("매도 — proceeds = round((금액−수수료)×환율), amount = proceeds + fee, 실현손익 원화")
        void sell() {
            seedLine("0", "1300");
            sut.createTrade(fx(TradeType.BUY, "10", "1000.00", "0", "1300", 3));      // 원가 1,300,000

            AssetTradeServiceDto.TradeInfo info =
                sut.createTrade(fx(TradeType.SELL, "4", "600.00", "0.60", "1400", 4));

            // proceeds = 599.40 × 1400 = 839,160 / fee = 840 / amount = 840,000
            assertThat(info.amount()).isEqualTo(840_000L);
            assertThat(info.fee()).isEqualTo(840L);
            // 판 원가 = 1,300,000 × 4/10 = 520,000 → 실현 839,160 − 520,000
            assertThat(info.realizedPl()).isEqualTo(319_160L);
            assertThat(usdLine().getQuantity()).isEqualByComparingTo("-400.60"); // −1000 + 599.40
            // 줄의 환율은 매매가 바꾸지 않는다(평가용 설정)
            assertThat(usdLine().getExchangeRate()).isEqualByComparingTo("1300");
        }

        @Test
        @DisplayName("환율을 안 보내면 달러 줄의 환율로 계산한다")
        void usesLineRate() {
            seedLine("500", "1350.25");

            AssetTradeServiceDto.TradeInfo info =
                sut.createTrade(fx(TradeType.BUY, "1", "100", null, null, 3));

            assertThat(info.amount()).isEqualTo(135_025L);
            assertThat(info.fee()).isZero();
            assertThat(info.fxRate()).isEqualByComparingTo("1350.25");
            assertThat(usdLine().getQuantity()).isEqualByComparingTo("400");
            assertThat(usdLine().getRowId()).isEqualTo(77L);
        }
    }

    // === 왕복 · 재계산 ===========================================================

    @Nested
    @DisplayName("취소 — 정확히 되돌린다")
    class Cancel {

        @Test
        @DisplayName("매수 → 취소 왕복 — 달러 줄은 0 으로 돌아오고 지워지지 않는다")
        void roundTrip() {
            seedLine("250.00", "1300");
            sut.createTrade(fx(TradeType.BUY, "10", "1234.56", "1.23", "1385.5", 3));

            sut.deleteTrade(1L, USER_ID);

            assertThat(usdLine().getQuantity()).isEqualByComparingTo("250.00");
            assertThat(usdLine().getHoldingValue()).isEqualTo(325_000L);
            assertThat(aapl()).isNull();
            assertThat(holdingValuation).isEqualTo(325_000L);
            verify(balanceHistoryService, never()).recordTrade(any(), any(), any(Long.class), any());
        }

        @Test
        @DisplayName("0 이 돼도 줄은 남는다")
        void zeroLineKept() {
            sut.createTrade(fx(TradeType.BUY, "1", "10", "0", "1300", 3));
            AssetHolding line = usdLine();

            sut.deleteTrade(1L, USER_ID);

            assertThat(line.getIsDeleted()).isEqualTo(YNType.N);
            assertThat(line.getQuantity()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("replay — 매수 · 매수 · 매도 뒤 가운데 매수를 취소해도 달러 줄은 나머지 두 건의 합 그대로")
        void replay() {
            seedLine("0", "1300");
            sut.createTrade(fx(TradeType.BUY, "10", "1000.00", "1.00", "1300", 3));
            sut.createTrade(fx(TradeType.BUY, "10", "1200.00", "2.00", "1310", 4));
            sut.createTrade(fx(TradeType.SELL, "5", "700.00", "0.70", "1320", 5));
            assertThat(usdLine().getQuantity()).isEqualByComparingTo("-1503.70"); // −1001 −1202 +699.30

            sut.deleteTrade(2L, USER_ID);

            assertThat(usdLine().getQuantity()).isEqualByComparingTo("-301.70"); // −1001 + 699.30
            // 재계산 — 남은 매수 원가 round(1001 × 1300) = 1,301,300, 5주 매도 원가 650,650
            // 매도 받은 돈 = round(699.30 × 1320) = 923,076 (원화 칸은 매매 때 정해져 재계산에도 그대로)
            AssetTrade sell = trades.get(2);
            assertThat(sell.getAmount() - sell.getFee()).isEqualTo(923_076L);
            assertThat(sell.getRealizedPl()).isEqualTo(923_076L - 650_650L);
            assertThat(aapl().getQuantity()).isEqualByComparingTo("5");
            assertThat(aapl().getTotalCost()).isEqualTo(650_650L);
        }

        @Test
        @DisplayName("달러 줄을 지운 뒤 취소하면 그 매매의 환율로 줄을 다시 만들어 되돌린다")
        void recreateLineOnCancel() {
            sut.createTrade(fx(TradeType.BUY, "1", "100", "0", "1390", 3));
            usdLine().deleteHolding(); // 편집 화면에서 지웠다

            sut.deleteTrade(1L, USER_ID);

            AssetHolding again = usdLine();
            assertThat(again).isNotNull();
            assertThat(again.getQuantity()).isEqualByComparingTo("100");
            assertThat(again.getExchangeRate()).isEqualByComparingTo("1390");
        }

        @Test
        @DisplayName("소급 매매는 지금 시각에도 평가 앵커를 찍는다")
        void backdatedAnchorsNow() {
            sut.createTrade(fx(TradeType.BUY, "1", "100", "0", "1300", 1));

            assertThat(valuationTimes).contains(LocalDateTime.of(2026, 12, 1, 10, 0), NOW);
        }
    }

    // === 검증 ===================================================================

    @Nested
    @DisplayName("400")
    class Validation {

        @Test
        @DisplayName("결제 계좌와 동시 · OPENING · CASH_FX 대상 · 외화 계좌 · 자릿수 · 금액 · 통화 · 환율")
        void rejects() {
            CreateTradeCommand base = fx(TradeType.BUY, "1", "100", "0", "1300", 3);

            assertCode(() -> sut.createTrade(new CreateTradeCommand(USER_ID, ASSET_ID, TradeType.BUY,
                HoldingType.STOCK, null, AAPL, true, BigDecimal.ONE, null, null, NOW, null, 10L,
                "USD", new BigDecimal("100"), null, new BigDecimal("1300"))),
                DeskErrorCode.ASSET_TRADE_FX_SETTLEMENT_INVALID);
            assertCode(() -> sut.createTrade(fx(TradeType.OPENING, "1", "100", "0", "1300", 3)),
                DeskErrorCode.ASSET_TRADE_FX_SETTLEMENT_INVALID);
            assertCode(() -> sut.createTrade(new CreateTradeCommand(USER_ID, ASSET_ID, TradeType.BUY,
                HoldingType.CASH_FX, null, "USD", false, BigDecimal.ONE, 1_000L, 0L, NOW, null, null)),
                DeskErrorCode.ASSET_TRADE_FX_LINE_NOT_TRADABLE);
            assertCode(() -> sut.createTrade(new CreateTradeCommand(USER_ID, USD_ASSET_ID, TradeType.BUY,
                HoldingType.STOCK, null, AAPL, true, BigDecimal.ONE, null, null, NOW, null, null,
                "USD", new BigDecimal("100"), null, new BigDecimal("1300"))),
                DeskErrorCode.ASSET_FX_CASH_NOT_ALLOWED);
            assertCode(() -> sut.createTrade(fx(TradeType.BUY, "1", "100.001", "0", "1300", 3)),
                DeskErrorCode.ASSET_FX_AMOUNT_SCALE);
            assertCode(() -> sut.createTrade(fx(TradeType.BUY, "1", "100", "0.001", "1300", 3)),
                DeskErrorCode.ASSET_FX_AMOUNT_SCALE);
            assertCode(() -> sut.createTrade(fx(TradeType.BUY, "1", null, "0", "1300", 3)),
                DeskErrorCode.ASSET_TRADE_INVALID_AMOUNT);
            assertCode(() -> sut.createTrade(fx(TradeType.BUY, "1", "0", "0", "1300", 3)),
                DeskErrorCode.ASSET_TRADE_INVALID_AMOUNT);
            assertCode(() -> sut.createTrade(fx(TradeType.BUY, "1", "100", "-1", "1300", 3)),
                DeskErrorCode.ASSET_TRADE_INVALID_AMOUNT);
            assertCode(() -> sut.createTrade(new CreateTradeCommand(USER_ID, ASSET_ID, TradeType.BUY,
                HoldingType.STOCK, null, AAPL, true, BigDecimal.ONE, null, null, NOW, null, null,
                "EUR", new BigDecimal("100"), null, new BigDecimal("1300"))),
                DeskErrorCode.ASSET_FX_CURRENCY_UNSUPPORTED);
            // 줄도 없고 환율도 없다
            assertCode(() -> sut.createTrade(fx(TradeType.BUY, "1", "100", "0", null, 3)),
                DeskErrorCode.ASSET_FX_RATE_INVALID);
            assertThat(base.fxSettled()).isTrue();
            assertThat(trades).isEmpty();
            assertThat(holdings).isEmpty();
        }

        @Test
        @DisplayName("종목 이름이 \"USD\" 인 매매는 달러 줄에 붙지 않는다 — 새 종목 줄이 생긴다")
        void usdKeySeparated() {
            AssetHolding line = seedLine("100", "1300");

            sut.createTrade(new CreateTradeCommand(USER_ID, ASSET_ID, TradeType.BUY, HoldingType.STOCK,
                77L, "USD", false, BigDecimal.ONE, 10_000L, 0L, NOW, null, null));

            assertThat(line.getQuantity()).isEqualByComparingTo("100");
            assertThat(holdings).filteredOn(h -> !h.isFxCash() && "USD".equals(h.holdingKey())).hasSize(1);
            // 다음 매매의 자리 계산도 달러 줄을 세지 않는다
            assertThat(holdings).filteredOn(h -> !h.isFxCash()).singleElement()
                .satisfies(h -> assertThat(h.getSortOrder()).isZero());
        }
    }

    // === 미리보기 ===================================================================

    @Nested
    @DisplayName("미리보기")
    class Preview {

        @Test
        @DisplayName("달러 줄 전 · 증감 · 후, 서버가 정할 원화 금액, 줄 생성 여부 — 원화 예수금은 그대로")
        void preview() {
            seedLine("50.00", "1300");

            AssetTradeServiceDto.TradePreview p = sut.previewTrade(
                fx(TradeType.BUY, "10", "1234.56", "1.23", "1385.5", 3));

            assertThat(p.fxCurrency()).isEqualTo("USD");
            assertThat(p.fxBefore()).isEqualByComparingTo("50.00");
            assertThat(p.fxDelta()).isEqualByComparingTo("-1235.79");
            assertThat(p.fxAfter()).isEqualByComparingTo("-1185.79");
            assertThat(p.amountKrw()).isEqualTo(1_710_483L);
            assertThat(p.feeKrw()).isEqualTo(1_704L);
            assertThat(p.fxLineCreated()).isFalse();
            assertThat(p.cashDelta()).isZero();
            assertThat(p.cashAfter()).isEqualTo(5_000L);
            assertThat(p.fundingCurrency()).isNull();
        }

        @Test
        @DisplayName("매도 미리보기 — 실현손익이 원화로")
        void previewSell() {
            seedLine("0", "1300");
            sut.createTrade(fx(TradeType.BUY, "10", "1000.00", "0", "1300", 3));

            AssetTradeServiceDto.TradePreview p = sut.previewTrade(
                fx(TradeType.SELL, "4", "600.00", "0.60", "1400", 4));

            assertThat(p.realizedPl()).isEqualTo(319_160L);
            assertThat(p.fxDelta()).isEqualByComparingTo("599.40");
        }

        @Test
        @DisplayName("덜 찬 폼 — 줄도 환율도 없으면 원화 칸은 비우고 400 을 내지 않는다")
        void incomplete() {
            AssetTradeServiceDto.TradePreview p = sut.previewTrade(
                fx(TradeType.BUY, "1", "100", null, null, 3));

            assertThat(p.fxLineCreated()).isTrue();
            assertThat(p.amountKrw()).isNull();
            assertThat(p.feeKrw()).isNull();
            assertThat(p.fxBefore()).isEqualByComparingTo("0");
            assertThat(p.fxDelta()).isEqualByComparingTo("-100");

            AssetTradeServiceDto.TradePreview noAmount = sut.previewTrade(
                fx(TradeType.BUY, "1", null, null, "1300", 3));
            assertThat(noAmount.fxDelta()).isNull();
            assertThat(noAmount.fxAfter()).isNull();
        }

        @Test
        @DisplayName("원화 결제 미리보기는 외화 칸이 비어 있다")
        void krwPreview() {
            AssetTradeServiceDto.TradePreview p = sut.previewTrade(new CreateTradeCommand(USER_ID, ASSET_ID,
                TradeType.BUY, HoldingType.STOCK, null, AAPL, true, BigDecimal.ONE, 1_000L, 0L, NOW, null, null));

            assertThat(p.fxCurrency()).isNull();
            assertThat(p.cashDelta()).isEqualTo(-1_000L);
        }
    }

    @Test
    @DisplayName("거래 목록 응답에 외화 칸이 실린다")
    void listCarriesFx() {
        given(tradeRepository.findActiveByAsset(eq(ASSET_ID), any())).willAnswer(inv -> List.copyOf(trades));
        sut.createTrade(fx(TradeType.BUY, "1", "100", "0", "1300", 3));

        List<AssetTradeServiceDto.TradeInfo> list = sut.getTrades(ASSET_ID, USER_ID);

        assertThat(list).singleElement().satisfies(t -> {
            assertThat(t.settlementCurrency()).isEqualTo("USD");
            assertThat(t.fxAmount()).isEqualByComparingTo("100");
            assertThat(t.amount()).isEqualTo(130_000L);
        });
    }
}
