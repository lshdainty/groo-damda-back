package io.groo.damda.asset.service;

import io.groo.damda.securities.support.TestQuotes;
import io.groo.damda.securities.type.SecuritiesBroker;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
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
import io.groo.damda.common.time.Sleeper;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.securities.config.SecuritiesProperties;
import io.groo.damda.securities.service.SecuritiesCredentialService;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.subscription.service.SubscriptionEntitlementService;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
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
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 16시 스냅샷의 시세 재시도 — 운영에서 매일 기록이 0건이던 원인(첫 조회에서 유량 제한으로 몇 종목이 빠지면
 * 그 자산을 통째로, 로그도 없이 건너뜀)을 고정한다.
 *
 * <ul>
 *   <li>빠진 종목만 몇 초 뒤 다시 묻는다(최대 2회)</li>
 *   <li>끝내 빠지면 기록하지 않고 WARN(자산 rowId · 빠진 종목 수)</li>
 *   <li>지난 값을 쓰지 않는다 — {@code getFreshPrices} 만 부른다</li>
 *   <li>대기는 트랜잭션 밖이다</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SnapshotPriceRetryTest {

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
        mock(io.groo.damda.asset.repository.AssetPaymentDayHistoryRepository.class);
    @Spy private io.groo.damda.card.service.PaymentScheduleService paymentScheduleService =
        new io.groo.damda.card.service.PaymentScheduleService(paymentDayHistory);
    @Spy private io.groo.core.time.ServiceClock serviceClock = new io.groo.core.time.ServiceClock("Asia/Seoul");
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private Sleeper sleeper;
    @Spy private SecuritiesProperties securitiesProperties = new SecuritiesProperties();
    @InjectMocks private AssetServiceImpl sut;

    private static final long USER_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 16, 0);

    private User user;
    private final List<Asset> assets = new ArrayList<>();
    private final List<AssetHolding> holdings = new ArrayList<>();
    /** 트랜잭션 시작 · 끝과 잠의 순서. */
    private final List<String> events = new ArrayList<>();
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() throws Exception {
        user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        given(userClock.now(USER_ID)).willReturn(NOW);
        given(assetRepository.findAllByType(AssetType.INVESTMENT)).willAnswer(inv -> List.copyOf(assets));
        given(assetHoldingRepository.findActiveByAssets(any())).willAnswer(inv -> List.copyOf(holdings));
        given(entitlementService.hasFeature(USER_ID, "SECURITIES")).willReturn(true);
        given(securitiesCredentialService.hasAnyConnection(USER_ID)).willReturn(true);
        given(marketService.valuationBroker(USER_ID)).willReturn(SecuritiesBroker.NAMU);

        given(transactionManager.getTransaction(any())).willAnswer(inv -> {
            TransactionDefinition def = inv.getArgument(0);
            events.add(def.isReadOnly() ? "begin-readonly" : "begin");
            return mock(TransactionStatus.class);
        });
        willAnswer(inv -> events.add("commit")).given(transactionManager).commit(any());
        willAnswer(inv -> events.add("sleep:" + inv.getArgument(0))).given(sleeper).sleep(anyLong());

        appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(AssetServiceImpl.class)).addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(AssetServiceImpl.class)).detachAppender(appender);
    }

    private Asset account(long rowId) {
        Asset a = Asset.createAsset(user, "증권" + rowId, AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(a, "rowId", rowId);
        assets.add(a);
        return a;
    }

    private void stock(Asset a, String symbol, String qty) {
        holdings.add(AssetHolding.create(a, HoldingType.STOCK, YNType.Y, "KOSPI", symbol,
            new BigDecimal(qty), null, null, 0L, 0));
    }

    private static PriceQuote krw(String symbol, String price) {
        return TestQuotes.quote(symbol, new BigDecimal(price), "KRW");
    }

    private List<String> warnings() {
        return appender.list.stream().filter(e -> e.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    @DisplayName("첫 조회에서 빠진 종목만 쉬었다 다시 물어 채우고 기록한다")
    void retriesMissingOnlyAndRecords() {
        Asset a = account(11L);
        stock(a, "005930", "10");
        stock(a, "000660", "2");
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any()))
            .willReturn(List.of(krw("005930", "70000")))          // 000660 은 유량 제한으로 빠짐
            .willReturn(List.of(krw("000660", "120000")));

        sut.snapshotSecuritiesValuations();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InstrumentRef>> asked = ArgumentCaptor.forClass(List.class);
        verify(marketService, times(2)).getFreshPrices(eq(USER_ID), asked.capture(), any());
        assertThat(asked.getAllValues().get(1)).extracting(InstrumentRef::symbol).containsExactly("000660");
        assertThat(events).filteredOn(e -> e.startsWith("sleep")).containsExactly("sleep:3000");
        // 70,000 × 10 + 120,000 × 2
        verify(balanceHistoryService).recordValuation(eq(a), eq(940_000L), eq(NOW));
        assertThat(warnings()).isEmpty();
    }

    @Test
    @DisplayName("재시도(2회) 뒤에도 빠지면 기록하지 않고 WARN — 자산 rowId · 빠진 종목 수, 금액은 적지 않는다")
    void givesUpAfterRetriesWithWarn() {
        Asset a = account(11L);
        stock(a, "005930", "10");
        stock(a, "000660", "2");
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any())).willReturn(List.of(krw("005930", "70000")));

        sut.snapshotSecuritiesValuations();

        verify(marketService, times(3)).getFreshPrices(eq(USER_ID), anyList(), any());
        assertThat(events).filteredOn(e -> e.startsWith("sleep")).hasSize(2);
        verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
        assertThat(warnings()).singleElement().satisfies(m -> assertThat(m)
            .contains("assetRowId=11").contains("빠진 종목 1개").contains("000660")
            .doesNotContain("70000").doesNotContain("700000"));
    }

    @Test
    @DisplayName("스냅샷은 지난 값을 내줄 수 있는 getPrices 를 부르지 않는다 — 종가 기록이라 신선한 값만")
    void neverUsesStalePath() {
        Asset a = account(11L);
        stock(a, "005930", "1");
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any())).willReturn(List.of(krw("005930", "70000")));
        given(marketService.getPrices(eq(USER_ID), anyList(), any())).willReturn(List.of(krw("005930", "1")));

        sut.snapshotSecuritiesValuations();

        verify(marketService, never()).getPrices(anyLong(), anyList(), any());
        verify(balanceHistoryService).recordValuation(eq(a), eq(70_000L), eq(NOW));
    }

    @Test
    @DisplayName("재시도 대기는 트랜잭션 밖이다 — 읽기(읽기 전용) 커밋 뒤 자고, 다 받은 뒤에 쓰기 트랜잭션을 연다")
    void sleepsOutsideTransactions() {
        Asset a = account(11L);
        stock(a, "005930", "1");
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any()))
            .willReturn(List.of())
            .willReturn(List.of())
            .willReturn(List.of(krw("005930", "70000")));
        willAnswer(inv -> {
            events.add("record");
            return null;
        }).given(balanceHistoryService).recordValuation(any(), anyLong(), any());

        sut.snapshotSecuritiesValuations();

        assertThat(events).containsExactly(
            "begin-readonly", "commit",
            "sleep:3000", "sleep:3000",
            "begin", "record", "commit");
    }

    @Test
    @DisplayName("한 번의 조회 예외로 접지 않는다 — 남은 재시도로 받아 기록")
    void toleratesExceptionOnAttempt() {
        Asset a = account(11L);
        stock(a, "005930", "1");
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any()))
            .willThrow(new IllegalStateException("429"))
            .willReturn(List.of(krw("005930", "70000")));

        sut.snapshotSecuritiesValuations();

        verify(balanceHistoryService).recordValuation(eq(a), eq(70_000L), eq(NOW));
    }

    @Test
    @DisplayName("재시도 횟수 · 간격은 설정을 따른다(0회면 첫 조회만)")
    void retriesFollowSettings() {
        securitiesProperties.setSnapshotPriceRetries(0);
        Asset a = account(11L);
        stock(a, "005930", "1");
        given(marketService.getFreshPrices(eq(USER_ID), anyList(), any())).willReturn(List.of());

        sut.snapshotSecuritiesValuations();

        verify(marketService, times(1)).getFreshPrices(eq(USER_ID), anyList(), any());
        assertThat(events).noneMatch(e -> e.startsWith("sleep"));
    }

    @Test
    @DisplayName("대상이 없으면 쓰기 트랜잭션을 열지 않는다")
    void noTargetsNoWriteTransaction() {
        sut.snapshotSecuritiesValuations();

        assertThat(events).containsExactly("begin-readonly", "commit");
    }
}
