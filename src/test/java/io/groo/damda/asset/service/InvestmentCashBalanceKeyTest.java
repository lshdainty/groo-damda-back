package io.groo.damda.asset.service;

import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTransferRepository;
import io.groo.damda.asset.service.dto.AssetServiceDto;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.card.repository.CardBillingRepository;
import io.groo.damda.card.repository.CardCatalogRepository;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 예수금 기준값 키 {@code cashBalance}(2026-12-03 사용자 결정 2-A).
 *
 * <p>종전엔 보유가 있는 투자 자산의 예수금을 고칠 길이 없었다 — {@code balance} 는 총액 뜻이라
 * 보유가 있으면 버려졌다(이중 계상 방지). 새 키는 예수금 그 자체라서 보유가 있어도 CASH 앵커로
 * 찍는다. 대신 같은 요청의 {@code balance} 는 보지 않는다 — 두 번 계산되면 안 된다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InvestmentCashBalanceKeyTest {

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
    private User user;

    @BeforeEach
    void setUp() {
        user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        given(userClock.now(USER_ID)).willReturn(NOW);
        given(userClock.today(USER_ID)).willReturn(NOW.toLocalDate());
        given(userRepository.findById(USER_ID)).willReturn(Optional.of(user));
        given(assetHoldingRepository.findActiveByAsset(ASSET_ID)).willReturn(List.of());
    }

    /** 예수금 20만 + 보유 평가 4,800만 인 주식계좌. */
    private Asset brokerage(AssetType type) {
        Asset a = Asset.createAsset(user, "주식계좌", type, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, type == AssetType.CREDIT_CARD ? 25 : null, null);
        ReflectionTestUtils.setField(a, "rowId", ASSET_ID);
        given(balanceHistoryService.balanceAt(any(), any()))
            .willReturn(new AssetBalanceHistoryService.Split(200_000L, 48_000_000L));
        given(assetRepository.findById(ASSET_ID)).willReturn(Optional.of(a));
        return a;
    }

    private static AssetServiceDto.HoldingCommand samsung() {
        return new AssetServiceDto.HoldingCommand(
            null, HoldingType.STOCK, false, null, null, new BigDecimal("100"), "삼성전자", 48_000_000L, null, null);
    }

    private static AssetServiceDto.UpdateAssetCommand update(Patch<Long> balance, Patch<Long> cash,
                                                             List<AssetServiceDto.HoldingCommand> holdings) {
        return new AssetServiceDto.UpdateAssetCommand(
            Patch.absent(), Patch.absent(), balance, Patch.absent(), Patch.absent(), Patch.absent(),
            Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(),
            Patch.absent(), Patch.absent(), Patch.absent(), holdings, Patch.absent(), Patch.absent(), cash);
    }

    @Nested
    @DisplayName("수정")
    class Update {

        @Test
        @DisplayName("보유가 있어도 cashBalance 면 예수금 기준값을 찍는다 — 평가금액은 그대로")
        void anchorsCashEvenWithHoldings() {
            Asset invest = brokerage(AssetType.INVESTMENT);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), Patch.set(1_500_000L), null));

            verify(balanceHistoryService).recordManual(eq(invest), eq(1_500_000L), eq(NOW));
            verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
        }

        @Test
        @DisplayName("보유 목록 · 총액 balance · cashBalance 가 한 요청에 와도 예수금은 한 번, cashBalance 값으로만")
        void balanceIgnoredWhenCashBalanceSent() {
            Asset invest = brokerage(AssetType.INVESTMENT);

            sut.updateAsset(ASSET_ID, USER_ID,
                update(Patch.set(49_500_000L), Patch.set(1_500_000L), List.of(samsung())));

            ArgumentCaptor<Long> cash = ArgumentCaptor.forClass(Long.class);
            verify(balanceHistoryService, times(1)).recordManual(eq(invest), cash.capture(), any());
            assertThat(cash.getAllValues()).containsExactly(1_500_000L);
        }

        @Test
        @DisplayName("보유가 없는 자산도 cashBalance 가 balance 를 이긴다")
        void cashBalanceWinsWithoutHoldings() {
            Asset bank = brokerage(AssetType.BANK_ACCOUNT);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.set(9_000_000L), Patch.set(300_000L), null));

            verify(balanceHistoryService, times(1)).recordManual(eq(bank), eq(300_000L), any());
        }

        @Test
        @DisplayName("지금 예수금과 같으면 기준값을 새로 찍지 않는다")
        void sameCashNoAnchor() {
            brokerage(AssetType.INVESTMENT);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), Patch.set(200_000L), null));

            verify(balanceHistoryService, never()).recordManual(any(), anyLong(), any());
        }

        @Test
        @DisplayName("음수 예수금(미수)도 그대로 찍는다 — 잔액 부족으로 막지 않는다")
        void negativeCashAllowed() {
            Asset invest = brokerage(AssetType.INVESTMENT);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), Patch.set(-300_000L), null));

            verify(balanceHistoryService).recordManual(eq(invest), eq(-300_000L), any());
        }

        @Test
        @DisplayName("cashBalance 가 null 이면 종전 balance 규칙 그대로 — 보유를 보냈으면 총액은 버린다")
        void nullCashFallsBackToLegacyRule() {
            brokerage(AssetType.INVESTMENT);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.set(49_500_000L), Patch.set(null), List.of(samsung())));

            verify(balanceHistoryService, never()).recordManual(any(), anyLong(), any());
        }

        @Test
        @DisplayName("신용카드는 cashBalance 를 보지 않는다(D4 — 잔액 앵커가 없다)")
        void creditCardIgnoresCashBalance() {
            brokerage(AssetType.CREDIT_CARD);

            sut.updateAsset(ASSET_ID, USER_ID, update(Patch.absent(), Patch.set(500_000L), null));

            verify(balanceHistoryService, never()).recordManual(any(), anyLong(), any());
        }
    }

    @Nested
    @DisplayName("생성")
    class Create {

        private AssetServiceDto.CreateAssetCommand create(AssetType type, Long balance, Long cash,
                                                          List<AssetServiceDto.HoldingCommand> holdings) {
            return new AssetServiceDto.CreateAssetCommand(
                USER_ID, "증권", type, balance, null, "KRW", null, null, null, null, 0, YNType.Y, YNType.N,
                null, null, type == AssetType.CREDIT_CARD ? 25 : null, null, holdings, null, cash);
        }

        private Asset saved() {
            ArgumentCaptor<Asset> asset = ArgumentCaptor.forClass(Asset.class);
            verify(assetRepository).save(asset.capture());
            return asset.getValue();
        }

        @Test
        @DisplayName("보유와 함께 cashBalance 를 주면 예수금이 0 이 아니라 그 값으로 시작한다 — 평가금액은 따로")
        void startsWithGivenCash() {
            sut.createAsset(create(AssetType.INVESTMENT, 50_000_000L, 2_000_000L, List.of(samsung())));

            Asset asset = saved();
            // 초기 예수금 = INIT 앵커의 재료. balance(총액)는 버렸다 — 둘을 다 쓰면 평가액이 두 번 든다.
            assertThat(asset.getInitialBalance()).isEqualTo(2_000_000L);
            verify(balanceHistoryService).recordInit(eq(asset), any());
            verify(balanceHistoryService).recordValuation(eq(asset), eq(48_000_000L), any());
            verify(balanceHistoryService, never()).recordManual(any(), anyLong(), any());
        }

        @Test
        @DisplayName("cashBalance 를 안 주면 종전대로 — 보유가 있으면 예수금 0 으로 시작")
        void legacyCreateUnchanged() {
            sut.createAsset(create(AssetType.INVESTMENT, 50_000_000L, null, List.of(samsung())));

            assertThat(saved().getInitialBalance()).isZero();
        }

        @Test
        @DisplayName("보유 없는 자산도 cashBalance 가 balance 를 이긴다")
        void cashBalanceWinsOnPlainAccount() {
            sut.createAsset(create(AssetType.BANK_ACCOUNT, 9_000_000L, 300_000L, null));

            assertThat(saved().getInitialBalance()).isEqualTo(300_000L);
        }

        @Test
        @DisplayName("신용카드는 cashBalance 를 무시하고 balance(사용액) 규칙 그대로")
        void creditCardKeepsBalanceRule() {
            sut.createAsset(create(AssetType.CREDIT_CARD, 70_000L, 999_000L, null));

            // 부채군이라 사용액은 음수로 저장된다 — cashBalance 999,000 은 쓰이지 않았다.
            assertThat(saved().getInitialBalance()).isEqualTo(-70_000L);
        }
    }

    @Test
    @DisplayName("종목명을 붙여도 수량 · 평단가 BigDecimal 정밀도가 그대로다")
    void withNamesKeepsDecimalPrecision() {
        var info = new AssetServiceDto.HoldingInfo(1L, HoldingType.CRYPTO, true, "NAS", "BTC",
            new BigDecimal("0.00012345"), null, null, 900_000L, new BigDecimal("7290000000.00000000"), 0,
            null, null, null, null);

        var named = info.withNames("비트코인", "BITCOIN", "NASDAQ");

        assertThat(named.quantity().toPlainString()).isEqualTo("0.00012345");
        assertThat(named.avgPrice().toPlainString()).isEqualTo("7290000000.00000000");
        assertThat(named.nameKr()).isEqualTo("비트코인");
        assertThat(named.nameEn()).isEqualTo("BITCOIN");
        assertThat(named.exchangeCode()).isEqualTo("NASDAQ");
    }
}
