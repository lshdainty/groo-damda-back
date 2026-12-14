package io.groo.damda.asset.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.core.time.ServiceClock;
import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTransferRepository;
import io.groo.damda.asset.service.dto.AssetServiceDto;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.card.repository.CardCatalogRepository;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.support.TestQuotes;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 금현물 연동(4c) — 결정 D 를 금에 한해서만 푼다. GOLD 는 연동 줄만 KRX 금시장 종목을 갖고, 평가액은 g 당 시세 × g.
 * 금 시세는 평가 증권사(환율과 묶은 곳)와 따로 <b>증권사 미지정</b>으로 묻는다 — 평가 증권사가 토스(금 미지원)여도
 * 나무가 금을 주게.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GoldHoldingLinkTest {

    private static final long USER_ID = 1L;
    private static final String GOLD_1KG = "M04020000";

    @Mock private AssetRepository assetRepository;
    @Mock private AssetHoldingRepository assetHoldingRepository;
    @Mock private AssetTransferRepository assetTransferRepository;
    @Mock private UserRepository userRepository;
    @Mock private CardCatalogRepository cardCatalogRepository;
    @Mock private AssetBalanceHistoryService balanceHistoryService;
    @Mock private io.groo.damda.subscription.service.SubscriptionEntitlementService entitlementService;
    @Mock private io.groo.damda.securities.service.SecuritiesCredentialService securitiesCredentialService;
    @Mock private SecuritiesMarketService marketService;
    @Mock private StockMasterResolver stockMasterResolver;
    @Spy private UserClock userClock = new UserClock(rowId -> null, new ServiceClock("Asia/Seoul"));
    private final io.groo.damda.asset.repository.AssetPaymentDayHistoryRepository paymentDayHistory =
        org.mockito.Mockito.mock(io.groo.damda.asset.repository.AssetPaymentDayHistoryRepository.class);
    @Spy private io.groo.damda.card.service.PaymentScheduleService paymentScheduleService =
        new io.groo.damda.card.service.PaymentScheduleService(paymentDayHistory);
    @Spy private ServiceClock serviceClock = new ServiceClock("Asia/Seoul");

    @InjectMocks private AssetServiceImpl sut;

    private final StockMaster goldMaster = StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
        StockMarket.KRX_GOLD, GOLD_1KG, null, null, "금 99.99_1Kg", "Gold 99.99 1kg",
        StockSecurityType.COMMODITY, "KRW"));

    @BeforeEach
    void setUp() {
        User u = User.createUser(null, "tester", "테스터", "tester@porest.com");
        ReflectionTestUtils.setField(u, "rowId", USER_ID);
        given(userRepository.findById(USER_ID)).willReturn(Optional.of(u));
        lenient().when(balanceHistoryService.balanceAt(any(), any())).thenReturn(AssetBalanceHistoryService.Split.ZERO);
        lenient().when(balanceHistoryService.balancesAt(anyCollection(), any())).thenReturn(Map.of());
        // 시장 확정 — 금 코드는 KRX_GOLD, 삼성전자는 KOSPI. 보낸 시장이 있으면 그게 이긴다(실물 규칙과 같다).
        given(stockMasterResolver.confirmMarketCode(any(), any())).willAnswer(inv -> {
            String market = inv.getArgument(0);
            String symbol = inv.getArgument(1);
            if (market != null) {
                return market;
            }
            return GOLD_1KG.equals(symbol) ? "KRX_GOLD" : "005930".equals(symbol) ? "KOSPI" : null;
        });
        given(stockMasterResolver.resolveAll(anyCollection())).willReturn(Map.of(
            new StockMasterResolver.MarketSymbol("KRX_GOLD", GOLD_1KG), goldMaster));
        given(marketService.valuationBroker(USER_ID)).willReturn(SecuritiesBroker.TOSS);
    }

    private static AssetServiceDto.CreateAssetCommand create(List<AssetServiceDto.HoldingCommand> holdings) {
        return new AssetServiceDto.CreateAssetCommand(
            USER_ID, "나무증권", AssetType.INVESTMENT, 0L, null, "KRW",
            null, null, null, null, 0,
            YNType.Y, YNType.N, null, null, null, null, holdings);
    }

    private static AssetServiceDto.HoldingCommand line(HoldingType type, boolean linked, String market, String symbol,
                                                       String qty, String name, Long value) {
        return new AssetServiceDto.HoldingCommand(null, type, linked, market, symbol,
            qty == null ? null : new BigDecimal(qty), name, value, null, null);
    }

    private long capturedValuation() {
        ArgumentCaptor<Long> c = ArgumentCaptor.forClass(Long.class);
        then(balanceHistoryService).should().recordValuation(any(), c.capture(), any());
        return c.getValue();
    }

    @Test
    @DisplayName("금 연동 줄 — KRX_GOLD 로 저장되고 평가액 = g 당 시세 × g(금은 증권사 미지정, 주식은 평가 증권사)")
    void linkedGoldValued() {
        given(marketService.getPrices(eq(USER_ID), anyList(), eq(SecuritiesBroker.TOSS))).willReturn(List.of(
            TestQuotes.quote("005930", new BigDecimal("72000"), "KRW")));
        given(marketService.getPrices(eq(USER_ID), anyList(), isNull())).willReturn(List.of(
            TestQuotes.quote(GOLD_1KG, new BigDecimal("152345.5"), "KRW")));

        sut.createAsset(create(List.of(
            line(HoldingType.STOCK, true, null, "005930", "30", null, null),
            line(HoldingType.GOLD, true, null, GOLD_1KG, "3.75", null, null))));

        // 72,000 × 30 = 2,160,000 + 152,345.5 × 3.75 = 571,295.625 → 합 2,731,295.625 → 2,731,296 (반올림은 마지막 1회)
        assertThat(capturedValuation()).isEqualTo(2_731_296L);
        verify(marketService).getPrices(USER_ID, List.of(InstrumentRef.of("KRX_GOLD", GOLD_1KG)), null);
        verify(marketService).getPrices(USER_ID, List.of(InstrumentRef.of("005930")), SecuritiesBroker.TOSS);

        ArgumentCaptor<AssetHolding> saved = ArgumentCaptor.forClass(AssetHolding.class);
        verify(assetHoldingRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        AssetHolding gold = saved.getAllValues().get(1);
        assertThat(gold.getHoldingType()).isEqualTo(HoldingType.GOLD);
        assertThat(gold.isLinked()).isTrue();
        assertThat(gold.getMarketCode()).isEqualTo("KRX_GOLD");
        assertThat(gold.getSymbol()).isEqualTo(GOLD_1KG);
        assertThat(gold.getQuantity()).isEqualByComparingTo("3.75");
    }

    @Test
    @DisplayName("금 시세를 못 구하면(나무 연결 없음) 금만 빠지고 평가는 접는다 — 수동 합만, 주식 조회는 그대로")
    void goldPriceFailureFallsBack() {
        given(marketService.getPrices(eq(USER_ID), anyList(), isNull()))
            .willThrow(new IllegalStateException("no namu"));

        sut.createAsset(create(List.of(
            line(HoldingType.GOLD, true, "KRX_GOLD", GOLD_1KG, "10", null, null),
            line(HoldingType.GOLD, false, null, null, "5", "골드바", 1_000_000L))));

        assertThat(capturedValuation()).isEqualTo(1_000_000L);
    }

    @Test
    @DisplayName("금 연동 줄에 주식 코드 · 마스터에 없는 금 코드는 400")
    void goldNeedsKrxGoldInstrument() {
        assertThatThrownBy(() -> sut.createAsset(create(List.of(
            line(HoldingType.GOLD, true, null, "005930", "1", null, null)))))
            .isInstanceOf(InvalidValueException.class);
        // 시장코드는 KRX_GOLD 인데 마스터에 없는 종목 — 시세가 영영 안 붙는다.
        assertThatThrownBy(() -> sut.createAsset(create(List.of(
            line(HoldingType.GOLD, true, "KRX_GOLD", "M09999999", "1", null, null)))))
            .isInstanceOf(InvalidValueException.class);
        // 코드 없는 금 연동 줄
        assertThatThrownBy(() -> sut.createAsset(create(List.of(
            line(HoldingType.GOLD, true, null, null, "1", null, null)))))
            .isInstanceOf(InvalidValueException.class);
        verify(assetHoldingRepository, never()).save(any());
    }

    @Test
    @DisplayName("주식 줄에 금 종목(연동 · 수동 모두) · 수동 금 줄에 코드 · 코인 연동은 400")
    void mismatchedPairsRejected() {
        assertThatThrownBy(() -> sut.createAsset(create(List.of(
            line(HoldingType.STOCK, true, null, GOLD_1KG, "1", null, null)))))
            .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> sut.createAsset(create(List.of(
            line(HoldingType.STOCK, false, "KRX_GOLD", GOLD_1KG, "1", "금", 1_000L)))))
            .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> sut.createAsset(create(List.of(
            line(HoldingType.GOLD, false, "KRX_GOLD", GOLD_1KG, "1", "금", 1_000L)))))
            .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> sut.createAsset(create(List.of(
            line(HoldingType.CRYPTO, true, null, "BTC", "1", null, null)))))
            .isInstanceOf(InvalidValueException.class);
        verify(assetHoldingRepository, never()).save(any());
    }
}
