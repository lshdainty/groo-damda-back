package io.groo.damda.asset.service;

import io.groo.damda.securities.support.TestQuotes;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTransferRepository;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.card.repository.CardBillingRepository;
import io.groo.damda.card.repository.CardCatalogRepository;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.securities.service.SecuritiesCredentialService;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.subscription.service.SubscriptionEntitlementService;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 16시 증권 평가 스냅샷 — 앵커 = 연동 시세 합 + 수동 줄 평가 + 외화 줄 평가, 자산 단위 전부 아니면 전무.
 *
 * <p>회귀: 종전엔 연동 줄 합만으로 앵커를 찍어서 같은 계좌의 수동 금 · 코인 평가가 16시마다 사라졌다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SnapshotFxAndManualTest {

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
    // 스냅샷은 시세 수집을 트랜잭션 밖에 두고 읽기 · 기록만 트랜잭션으로 연다 — 목이면 그냥 지나간다.
    @Mock private org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Mock private io.groo.damda.common.time.Sleeper sleeper;
    @org.mockito.Spy private io.groo.damda.securities.config.SecuritiesProperties securitiesProperties =
        new io.groo.damda.securities.config.SecuritiesProperties();
    @InjectMocks private AssetServiceImpl sut;

    private static final long USER_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 16, 0);

    private User user;
    private final List<Asset> assets = new ArrayList<>();
    private final List<AssetHolding> holdings = new ArrayList<>();

    @BeforeEach
    void setUp() {
        user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        given(userClock.now(USER_ID)).willReturn(NOW);
        given(assetRepository.findAllByType(AssetType.INVESTMENT)).willAnswer(inv -> List.copyOf(assets));
        given(assetHoldingRepository.findActiveByAssets(any())).willAnswer(inv -> List.copyOf(holdings));
        given(entitlementService.hasFeature(USER_ID, "SECURITIES")).willReturn(true);
        given(securitiesCredentialService.hasAnyConnection(USER_ID)).willReturn(true);
        given(marketService.valuationBroker(USER_ID)).willReturn(SecuritiesBroker.NAMU);
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any())).willReturn(List.of(
            TestQuotes.quote("AAPL", new BigDecimal("100.005"), "USD")));
        given(marketService.getExchangeRate(USER_ID, "USD", "KRW", SecuritiesBroker.NAMU)).willReturn(TestQuotes.krwRate("USD", new java.math.BigDecimal("1400")));
    }

    private Asset account(long rowId) {
        Asset a = Asset.createAsset(user, "증권" + rowId, AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(a, "rowId", rowId);
        assets.add(a);
        return a;
    }

    private AssetHolding aapl(Asset a, String qty) {
        AssetHolding h = AssetHolding.create(a, HoldingType.STOCK, YNType.Y, "NASDAQ", "AAPL",
            new BigDecimal(qty), null, null, 0L, 0);
        holdings.add(h);
        return h;
    }

    private AssetHolding gold(Asset a, Long value, long cost) {
        AssetHolding h = AssetHolding.create(a, HoldingType.GOLD, YNType.N, null, null,
            BigDecimal.TEN, "금괴", value, cost, 1);
        holdings.add(h);
        return h;
    }

    private AssetHolding usd(Asset a, String amount, String rate) {
        AssetHolding h = AssetHolding.createFxCash(a, "USD", new BigDecimal(amount), new BigDecimal(rate), 0);
        holdings.add(h);
        return h;
    }

    @Test
    @DisplayName("금현물 연동 줄 — 금은 증권사 미지정으로 따로 묻고 g 당 시세 × g 가 앵커에 들어간다(반올림은 마지막 1회)")
    void linkedGoldIncluded() {
        Asset a = account(11L);
        aapl(a, "3");
        holdings.add(AssetHolding.create(a, HoldingType.GOLD, YNType.Y, "KRX_GOLD", "M04020000",
            new BigDecimal("3.75"), null, null, 0L, 1));
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), org.mockito.ArgumentMatchers.isNull()))
            .willReturn(List.of(TestQuotes.quote("M04020000", new BigDecimal("152345.5"), "KRW")));

        sut.snapshotSecuritiesValuations();

        // 100.005 × 1400 × 3 = 420,021 + 152,345.5 × 3.75 = 571,295.625 → 991,316.625 → 991,317
        verify(balanceHistoryService).recordValuation(eq(a), eq(991_317L), eq(NOW));
        verify(marketService).getFreshPrices(USER_ID,
            List.of(io.groo.damda.securities.service.dto.InstrumentRef.of("KRX_GOLD", "M04020000")), null);
    }

    @Test
    @DisplayName("회귀 — 연동 시세 합 + 수동 금 평가 + 평가액 없는 수동 줄은 원가")
    void manualLinesIncluded() {
        Asset a = account(11L);
        aapl(a, "3");
        gold(a, 1_000_000L, 0L);
        gold(a, null, 500_000L);

        sut.snapshotSecuritiesValuations();

        // round(100.005 × 1400 × 3 = 420,021) + 1,000,000 + 500,000
        verify(balanceHistoryService).recordValuation(eq(a), eq(1_920_021L), eq(NOW));
    }

    @Test
    @DisplayName("구독자 — 외화 줄 환율을 증권사 환율로 갈아 끼우고 그 평가를 앵커에 넣는다")
    void subscriberRateRefresh() {
        Asset a = account(11L);
        AssetHolding line = usd(a, "-100.50", "1300");

        sut.snapshotSecuritiesValuations();

        assertThat(line.getExchangeRate()).isEqualByComparingTo("1400");
        assertThat(line.getHoldingValue()).isEqualTo(-140_700L);
        verify(balanceHistoryService).recordValuation(eq(a), eq(-140_700L), eq(NOW));
        verify(marketService, never()).getFreshPrices(anyLong(), anyList(), any()); // 연동 종목이 없으면 시세를 묻지 않는다
    }

    @Test
    @DisplayName("미구독자 — 외화 줄은 수동 환율 그대로, 앵커도 안 찍는다")
    void nonSubscriberUntouched() {
        Asset a = account(11L);
        AssetHolding line = usd(a, "100", "1300");
        given(entitlementService.hasFeature(USER_ID, "SECURITIES")).willReturn(false);

        sut.snapshotSecuritiesValuations();

        assertThat(line.getExchangeRate()).isEqualByComparingTo("1300");
        assertThat(line.getHoldingValue()).isEqualTo(130_000L);
        verify(marketService, never()).getExchangeRate(anyLong(), anyString(), anyString(), any());
        verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
    }

    @Test
    @DisplayName("환율 실패 — 그 자산은 환율도 앵커도 건드리지 않는다")
    void fxFailureSkips() {
        Asset a = account(11L);
        AssetHolding line = usd(a, "100", "1300");
        gold(a, 1_000_000L, 0L);
        given(marketService.getExchangeRate(USER_ID, "USD", "KRW", SecuritiesBroker.NAMU)).willThrow(new IllegalStateException("down"));

        sut.snapshotSecuritiesValuations();

        assertThat(line.getExchangeRate()).isEqualByComparingTo("1300");
        verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
    }

    @Test
    @DisplayName("시세 실패 — 외화 환율도 안 바꾼다(전부 아니면 전무)")
    void priceFailureSkipsFx() {
        Asset a = account(11L);
        aapl(a, "1");
        AssetHolding line = usd(a, "100", "1300");
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any())).willReturn(List.of());

        sut.snapshotSecuritiesValuations();

        assertThat(line.getExchangeRate()).isEqualByComparingTo("1300");
        verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
    }

    @Test
    @DisplayName("통화별 환율은 사용자당 1회 — 두 계좌 · 시세 환산 · 외화 줄이 같은 값을 쓴다")
    void fxFetchedOncePerUser() {
        Asset a = account(11L);
        Asset b = account(12L);
        aapl(a, "1");
        usd(a, "10", "1300");
        usd(b, "20", "1300");

        sut.snapshotSecuritiesValuations();

        verify(marketService, times(1)).getExchangeRate(USER_ID, "USD", "KRW", SecuritiesBroker.NAMU);
        verify(marketService, times(1)).getFreshPrices(eq(USER_ID), anyList(), any());
        // round(100.005 × 1400) = 140,007 + 14,000
        verify(balanceHistoryService).recordValuation(eq(a), eq(154_007L), eq(NOW));
        verify(balanceHistoryService).recordValuation(eq(b), eq(28_000L), eq(NOW));
    }

    @Test
    @DisplayName("연동 · 외화 줄이 없는 수동 계좌는 대상이 아니다")
    void manualOnlyNotTargeted() {
        Asset a = account(11L);
        gold(a, 1_000_000L, 0L);

        sut.snapshotSecuritiesValuations();

        verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
        verify(marketService, never()).valuationBroker(anyLong());
    }

    @Test
    @DisplayName("증권사 환율의 소수 7자리 이상은 컬럼(6자리)에 맞춰 반올림해 담는다")
    void rateScaledToColumn() {
        Asset a = account(11L);
        AssetHolding line = usd(a, "1000", "1300");
        given(marketService.getExchangeRate(USER_ID, "USD", "KRW", SecuritiesBroker.NAMU)).willReturn(TestQuotes.krwRate("USD", new java.math.BigDecimal("1400.1234565")));

        sut.snapshotSecuritiesValuations();

        assertThat(line.getExchangeRate()).isEqualByComparingTo("1400.123457");
        verify(balanceHistoryService).recordValuation(eq(a), eq(1_400_123L), eq(NOW));
    }
}
