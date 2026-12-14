package io.groo.damda.asset.service;

import io.groo.core.exception.BusinessException;
import io.groo.core.exception.InvalidValueException;
import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTransferRepository;
import io.groo.damda.asset.service.dto.AssetServiceDto;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.card.repository.CardBillingRepository;
import io.groo.damda.card.repository.CardCatalogRepository;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.common.patch.Patch;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.securities.service.SecuritiesCredentialService;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.subscription.service.SubscriptionEntitlementService;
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
 * 외화 예수금(2-C) — 자산 생성 · 수정에서 {@code fxCash} 키가 HOLDING 앵커 · CASH 와 어떻게 맞물리는지.
 *
 * <p>핵심 규칙: 외화 평가는 HOLDING 앵커 안에 있고, 외화 줄을 만들든 지우든 원화 예수금(CASH)은 그대로다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FxCashServiceTest {

    @Mock private AssetRepository assetRepository;
    @Mock private AssetHoldingRepository assetHoldingRepository;
    @Mock private AssetTransferRepository assetTransferRepository;
    @Mock private UserRepository userRepository;
    @Mock private CardCatalogRepository cardCatalogRepository;
    @Mock private CardBillingRepository cardBillingRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private AssetBalanceHistoryService balanceHistoryService;
    @Mock private UserClock userClock;
    @Mock private SubscriptionEntitlementService entitlementService;
    @Mock private SecuritiesCredentialService securitiesCredentialService;
    @Mock private SecuritiesMarketService marketService;
    @Mock private io.groo.damda.stock.service.StockMasterResolver stockMasterResolver;
    private final io.groo.damda.asset.repository.AssetPaymentDayHistoryRepository paymentDayHistory =
        org.mockito.Mockito.mock(io.groo.damda.asset.repository.AssetPaymentDayHistoryRepository.class);
    @org.mockito.Spy private io.groo.damda.card.service.PaymentScheduleService paymentScheduleService =
        new io.groo.damda.card.service.PaymentScheduleService(paymentDayHistory);
    @org.mockito.Spy private io.groo.core.time.ServiceClock serviceClock =
        new io.groo.core.time.ServiceClock("Asia/Seoul");
    @InjectMocks private AssetServiceImpl sut;

    private static final long USER_ID = 1L;
    private static final long ASSET_ID = 11L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 12, 0);
    private static final BigDecimal RATE = new BigDecimal("1300");

    private User user;
    /** 저장소 대용 — 이 자산의 활성 보유(종목 + 외화 줄). */
    private final List<AssetHolding> holdings = new ArrayList<>();

    @BeforeEach
    void setUp() {
        user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        given(userClock.now(USER_ID)).willReturn(NOW);
        given(userClock.today(USER_ID)).willReturn(NOW.toLocalDate());
        given(userRepository.findById(USER_ID)).willReturn(Optional.of(user));
        given(assetHoldingRepository.findActiveByAsset(ASSET_ID)).willAnswer(inv -> holdings.stream()
            .filter(h -> h.getIsDeleted() == YNType.N).toList());
        willAnswer(inv -> {
            AssetHolding h = inv.getArgument(0);
            if (h.getRowId() == null) {
                ReflectionTestUtils.setField(h, "rowId", 100L + holdings.size());
            }
            if (!holdings.contains(h)) {
                holdings.add(h);
            }
            return h;
        }).given(assetHoldingRepository).save(any(AssetHolding.class));
        // 생성 경로 — 저장되면 자산 id 를 붙인다.
        willAnswer(inv -> {
            Asset a = inv.getArgument(0);
            ReflectionTestUtils.setField(a, "rowId", ASSET_ID);
            return a;
        }).given(assetRepository).save(any(Asset.class));
    }

    private Asset brokerage(String currency, AssetType type, long cash, long holding) {
        Asset a = Asset.createAsset(user, "증권", type, 0L, currency,
            "KRW".equals(currency) ? null : RATE, null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(a, "rowId", ASSET_ID);
        given(assetRepository.findById(ASSET_ID)).willReturn(Optional.of(a));
        given(balanceHistoryService.balanceAt(any(), any()))
            .willReturn(new AssetBalanceHistoryService.Split(cash, holding));
        return a;
    }

    private AssetHolding existingFx(Asset a, String amount, BigDecimal rate) {
        AssetHolding line = AssetHolding.createFxCash(a, "USD", new BigDecimal(amount), rate, 0);
        ReflectionTestUtils.setField(line, "rowId", 50L);
        holdings.add(line);
        return line;
    }

    private AssetHolding existingGold(Asset a, long value) {
        AssetHolding gold = AssetHolding.create(a, HoldingType.GOLD, YNType.N, null, null,
            new BigDecimal("10"), "금괴", value, 0L, 0);
        ReflectionTestUtils.setField(gold, "rowId", 40L);
        holdings.add(gold);
        return gold;
    }

    private static AssetServiceDto.FxCashCommand usd(String amount, BigDecimal rate) {
        return new AssetServiceDto.FxCashCommand(null, "usd", new BigDecimal(amount), rate, null);
    }

    private static AssetServiceDto.HoldingCommand gold(long value) {
        return new AssetServiceDto.HoldingCommand(40L, HoldingType.GOLD, false, null, null,
            new BigDecimal("10"), "금괴", value, null, null);
    }

    private static AssetServiceDto.CreateAssetCommand create(String currency, AssetType type,
                                                             List<AssetServiceDto.HoldingCommand> holdings,
                                                             List<AssetServiceDto.FxCashCommand> fx) {
        return new AssetServiceDto.CreateAssetCommand(USER_ID, "증권", type, null, null, currency,
            "KRW".equals(currency) ? null : RATE, null, null, null, 0, YNType.Y, YNType.N, null, null, null,
            null, holdings, null, 200_000L, fx);
    }

    private static AssetServiceDto.UpdateAssetCommand update(Patch<Long> balance,
                                                             List<AssetServiceDto.HoldingCommand> holdings,
                                                             List<AssetServiceDto.FxCashCommand> fx) {
        return new AssetServiceDto.UpdateAssetCommand(
            Patch.absent(), Patch.absent(), balance, Patch.absent(), Patch.absent(), Patch.absent(),
            Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(),
            Patch.absent(), Patch.absent(), Patch.absent(), holdings, Patch.absent(), Patch.absent(),
            Patch.absent(), fx);
    }

    private static void assertCode(Runnable call, DeskErrorCode code) {
        assertThatThrownBy(call::run)
            .isInstanceOf(InvalidValueException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(code));
    }

    @Nested
    @DisplayName("생성")
    class Create {

        @Test
        @DisplayName("HOLDING 앵커 = 주식(금) 평가 + 외화 원화 평가, 예수금은 cashBalance 그대로")
        void holdingIncludesFx() {
            given(balanceHistoryService.balanceAt(any(), any()))
                .willReturn(new AssetBalanceHistoryService.Split(200_000L, 1_130_000L));

            AssetServiceDto.AssetInfo info = sut.createAsset(create("KRW", AssetType.INVESTMENT,
                List.of(gold(1_000_000L)), List.of(usd("100.00", RATE))));

            verify(balanceHistoryService).recordValuation(any(), eq(1_130_000L), eq(NOW));
            assertThat(info.holdings()).hasSize(1);
            assertThat(info.fxCash()).hasSize(1);
            assertThat(info.fxCash().get(0).currency()).isEqualTo("USD");
            assertThat(info.fxCash().get(0).krwValue()).isEqualTo(130_000L);
            assertThat(info.fxCashBalance()).isEqualTo(130_000L);
            assertThat(holdings).filteredOn(AssetHolding::isFxCash).hasSize(1);
        }

        @Test
        @DisplayName("외화만 있으면 앵커는 외화 평가뿐")
        void fxOnly() {
            sut.createAsset(create("KRW", AssetType.INVESTMENT, null, List.of(usd("-10", RATE))));

            verify(balanceHistoryService).recordValuation(any(), eq(-13_000L), eq(NOW));
        }

        @Test
        @DisplayName("빈 외화 목록은 아무것도 만들지 않는다")
        void emptyFx() {
            AssetServiceDto.AssetInfo info = sut.createAsset(create("KRW", AssetType.BANK_ACCOUNT, null, List.of()));

            verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
            assertThat(info.fxCash()).isEmpty();
            assertThat(info.fxCashBalance()).isZero();
        }

        @Test
        @DisplayName("원화 투자 자산이 아니면 400 — 외화 계좌 · 통장")
        void notKrwInvestment() {
            assertCode(() -> sut.createAsset(create("USD", AssetType.INVESTMENT, null, List.of(usd("1", RATE)))),
                DeskErrorCode.ASSET_FX_CASH_NOT_ALLOWED);
            assertCode(() -> sut.createAsset(create("KRW", AssetType.BANK_ACCOUNT, null, List.of(usd("1", RATE)))),
                DeskErrorCode.ASSET_FX_CASH_NOT_ALLOWED);
        }
    }

    @Nested
    @DisplayName("수정")
    class Update {

        @Test
        @DisplayName("외화만 고치면 HOLDING 은 옛 외화 몫을 빼고 새 몫을 더한다 — CASH 는 그대로")
        void cashUnchanged() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 200_000L, 1_130_000L);
            existingGold(a, 1_000_000L);
            AssetHolding line = existingFx(a, "100", RATE);

            AssetServiceDto.AssetInfo info = sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(new AssetServiceDto.FxCashCommand(50L, "USD", new BigDecimal("150.50"),
                    new BigDecimal("1400"), null))));

            // 1,130,000 − 130,000 + round(150.50 × 1400 = 210,700)
            verify(balanceHistoryService).recordValuation(eq(a), eq(1_210_700L), eq(NOW));
            verify(balanceHistoryService, never()).recordManual(any(), anyLong(), any());
            assertThat(line.getQuantity()).isEqualByComparingTo("150.50");
            assertThat(line.getRowId()).isEqualTo(50L); // 제자리 수정
            assertThat(info.fxCash()).singleElement().satisfies(f -> assertThat(f.krwValue()).isEqualTo(210_700L));
            assertThat(info.holdings()).hasSize(1); // 종목 목록엔 외화 줄이 없다
        }

        @Test
        @DisplayName("rowId 없이 와도 같은 통화 줄을 고친다 — 새 줄을 만들지 않는다")
        void matchByCurrency() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 0L, 130_000L);
            AssetHolding line = existingFx(a, "100", RATE);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null, List.of(usd("5", RATE))));

            assertThat(holdings).filteredOn(h -> h.getIsDeleted() == YNType.N).containsExactly(line);
            assertThat(line.getQuantity()).isEqualByComparingTo("5");
        }

        @Test
        @DisplayName("빈 배열이면 외화 줄을 지운다 — CASH 는 그대로, HOLDING 에서 외화 몫만 빠진다")
        void deleteFxKeepsCash() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 200_000L, 1_130_000L);
            existingGold(a, 1_000_000L);
            AssetHolding line = existingFx(a, "100", RATE);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.set(1_330_000L), null, List.of()));

            assertThat(line.getIsDeleted()).isEqualTo(YNType.Y);
            verify(balanceHistoryService).recordValuation(eq(a), eq(1_000_000L), eq(NOW));
            // holdings 키가 없으면 종전대로 balance 가 예수금 앵커다 — 외화 삭제가 예수금을 늘리는 게 아니다.
            verify(balanceHistoryService).recordManual(eq(a), eq(1_330_000L), eq(NOW));
        }

        @Test
        @DisplayName("외화 줄 삭제만이면 예수금 앵커가 안 찍힌다")
        void deleteFxOnly() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 200_000L, 130_000L);
            existingFx(a, "100", RATE);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null, List.of()));

            verify(balanceHistoryService).recordValuation(eq(a), eq(0L), eq(NOW));
            verify(balanceHistoryService, never()).recordManual(any(), anyLong(), any());
        }

        @Test
        @DisplayName("R6 — 주식 · 금을 다 지우고 balance 를 보내면 예수금 앵커, 외화 줄과 그 평가는 남는다")
        void r6KeepsFx() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 200_000L, 1_130_000L);
            AssetHolding goldRow = existingGold(a, 1_000_000L);
            AssetHolding line = existingFx(a, "100", RATE);

            // 클라이언트 흡수 기준 = cashBalance + (holdingBalance − fxCashBalance) = 200,000 + 1,000,000
            AssetServiceDto.AssetInfo info =
                sut.updateAsset(ASSET_ID, USER_ID, update(Patch.set(1_200_000L), List.of(), null));

            verify(balanceHistoryService).recordManual(eq(a), eq(1_200_000L), eq(NOW));
            verify(balanceHistoryService).recordValuation(eq(a), eq(130_000L), eq(NOW));
            assertThat(goldRow.getIsDeleted()).isEqualTo(YNType.Y);
            assertThat(line.getIsDeleted()).isEqualTo(YNType.N);
            assertThat(info.fxCash()).hasSize(1);
        }

        @Test
        @DisplayName("fxCash 키가 없으면 외화 줄은 그대로 — holdings 만 보내도 외화 평가가 앵커에 남는다")
        void absentKeepsFx() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 0L, 1_130_000L);
            existingGold(a, 1_000_000L);
            AssetHolding line = existingFx(a, "100", RATE);

            AssetServiceDto.AssetInfo info =
                sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), List.of(gold(900_000L)), null));

            assertThat(line.getIsDeleted()).isEqualTo(YNType.N);
            assertThat(line.getQuantity()).isEqualByComparingTo("100");
            verify(balanceHistoryService).recordValuation(eq(a), eq(1_030_000L), eq(NOW));
            assertThat(info.fxCash()).hasSize(1);
            assertThat(info.fxCashBalance()).isEqualTo(130_000L);
        }

        @Test
        @DisplayName("시세 실패로 지금 평가를 유지할 때도 외화 몫은 새 값으로 갈아 끼운다")
        void priceFailureCorrection() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 0L, 5_130_000L);
            existingFx(a, "100", RATE);
            given(marketService.valuationBroker(USER_ID)).willThrow(new IllegalStateException("down"));
            AssetServiceDto.HoldingCommand aapl = new AssetServiceDto.HoldingCommand(null, HoldingType.STOCK,
                true, null, "AAPL", BigDecimal.ONE, null, null, null, null);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), List.of(aapl), List.of(usd("200", RATE))));

            // 5,130,000 − 130,000 + 260,000
            verify(balanceHistoryService).recordValuation(eq(a), eq(5_260_000L), eq(NOW));
        }

        @Test
        @DisplayName("holdings 안의 CASH_FX 는 400 — 옛 앱 경로와 섞지 않는다")
        void cashFxInHoldings() {
            brokerage("KRW", AssetType.INVESTMENT, 0L, 0L);
            AssetServiceDto.HoldingCommand fxRow = new AssetServiceDto.HoldingCommand(null, HoldingType.CASH_FX,
                false, null, null, BigDecimal.ONE, "USD", 1_300L, null, null);

            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), List.of(fxRow), null)),
                DeskErrorCode.ASSET_FX_CASH_IN_HOLDINGS);
            assertCode(() -> sut.createAsset(create("KRW", AssetType.INVESTMENT, List.of(fxRow), null)),
                DeskErrorCode.ASSET_FX_CASH_IN_HOLDINGS);
        }

        @Test
        @DisplayName("400 — 같은 통화 두 번(합치지 않는다) · 지원 안 하는 통화 · 환율 · 자릿수 · 금액 없음")
        void validation() {
            brokerage("KRW", AssetType.INVESTMENT, 0L, 0L);

            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(usd("1", RATE), usd("2", RATE)))), DeskErrorCode.ASSET_FX_CASH_DUPLICATE);
            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(new AssetServiceDto.FxCashCommand(null, "EUR", BigDecimal.ONE, RATE, null)))),
                DeskErrorCode.ASSET_FX_CURRENCY_UNSUPPORTED);
            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(new AssetServiceDto.FxCashCommand(null, null, BigDecimal.ONE, RATE, null)))),
                DeskErrorCode.ASSET_FX_CURRENCY_UNSUPPORTED);
            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(usd("1", BigDecimal.ZERO)))), DeskErrorCode.ASSET_FX_RATE_INVALID);
            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(usd("1", null)))), DeskErrorCode.ASSET_FX_RATE_INVALID);
            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(usd("1", new BigDecimal("1300.1234567"))))), DeskErrorCode.ASSET_FX_RATE_INVALID);
            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(usd("1.005", RATE)))), DeskErrorCode.ASSET_FX_AMOUNT_SCALE);
            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(new AssetServiceDto.FxCashCommand(null, "USD", null, RATE, null)))),
                DeskErrorCode.INVALID_INPUT);
            // 끝자리 0 은 자릿수로 세지 않는다
            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null, List.of(usd("1.2000", RATE))));
        }

        @Test
        @DisplayName("통장으로 바꾸며 외화를 보내면 400, 빈 배열은 통과")
        void notInvestmentOnUpdate() {
            brokerage("KRW", AssetType.BANK_ACCOUNT, 0L, 0L);

            assertCode(() -> sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null,
                List.of(usd("1", RATE)))), DeskErrorCode.ASSET_FX_CASH_NOT_ALLOWED);
            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), null, List.of()));
            verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
        }
    }

    @Nested
    @DisplayName("조회")
    class Read {

        @Test
        @DisplayName("상세 — 종목과 외화 줄을 나눠 싣는다")
        void detailSplits() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 0L, 1_130_000L);
            existingGold(a, 1_000_000L);
            existingFx(a, "100", RATE);

            AssetServiceDto.AssetInfo info = sut.getAsset(ASSET_ID, USER_ID);

            assertThat(info.holdings()).extracting(AssetServiceDto.HoldingInfo::holdingType)
                .containsExactly(HoldingType.GOLD);
            assertThat(info.fxCash()).extracting(AssetServiceDto.FxCashInfo::currency).containsExactly("USD");
            assertThat(info.fxCashBalance()).isEqualTo(130_000L);
        }

        @Test
        @DisplayName("목록 — 같은 일괄 조회 결과에서 나눈다")
        void listSplits() {
            Asset a = brokerage("KRW", AssetType.INVESTMENT, 0L, 1_130_000L);
            existingGold(a, 1_000_000L);
            existingFx(a, "100", RATE);
            given(assetRepository.findByUser(USER_ID)).willReturn(List.of(a));
            given(assetHoldingRepository.findActiveByAssets(List.of(ASSET_ID))).willReturn(List.copyOf(holdings));
            given(balanceHistoryService.balancesAt(any(), any())).willReturn(java.util.Map.of());

            List<AssetServiceDto.AssetInfo> infos = sut.getAssets(USER_ID);

            assertThat(infos).singleElement().satisfies(i -> {
                assertThat(i.holdings()).hasSize(1);
                assertThat(i.fxCash()).hasSize(1);
                assertThat(i.fxCashBalance()).isEqualTo(130_000L);
            });
        }
    }
}
