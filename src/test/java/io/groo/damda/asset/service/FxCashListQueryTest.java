package io.groo.damda.asset.service;

import io.groo.core.time.ServiceClock;
import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetPaymentDayHistoryRepository;
import io.groo.damda.asset.repository.AssetQueryDslRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTransferRepository;
import io.groo.damda.asset.service.dto.AssetServiceDto;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.card.repository.CardBillingRepository;
import io.groo.damda.card.repository.CardCatalogRepository;
import io.groo.damda.card.service.PaymentScheduleService;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.securities.service.SecuritiesCredentialService;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.repository.StockMasterQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.subscription.service.SubscriptionEntitlementService;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 외화 예수금 줄(2-C) — 진짜 JPA(H2)로 <b>목록 · 상세 쿼리 수가 외화 줄 때문에 늘지 않는지</b> 본다.
 *
 * <p>외화 줄은 보유 일괄 조회(in-query 1회) 결과에서 갈라낸다. 종목 마스터 이름 조회에는 끼지 않는다 —
 * 외화 줄만 있는 계좌는 마스터를 읽지 않는다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        AssetQueryDslRepository.class, StockMasterQueryDslRepository.class})
@ActiveProfiles("test")
@DisplayName("외화 예수금 — 목록 · 상세 쿼리 수가 늘지 않는다")
class FxCashListQueryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 12, 0);

    @Autowired private TestEntityManager em;
    @Autowired private EntityManagerFactory emf;
    @Autowired private AssetRepository assetRepository;
    @Autowired private AssetHoldingRepository holdingRepository;
    @Autowired private StockMasterRepository stockMasterRepository;

    private AssetServiceImpl sut;
    private User user;

    @BeforeEach
    void setUp() {
        UserClock userClock = mock(UserClock.class);
        given(userClock.now(any())).willReturn(NOW);
        // 잔액 집계는 이 시험의 관심 밖 — 모의 객체는 빈 맵·null(=0)을 준다. 질의도 안 나간다.
        AssetBalanceHistoryService balances = mock(AssetBalanceHistoryService.class);
        sut = new AssetServiceImpl(
            assetRepository, holdingRepository,
            mock(AssetTransferRepository.class), mock(UserRepository.class),
            mock(CardCatalogRepository.class), mock(CardBillingRepository.class),
            mock(ExpenseRepository.class), balances, userClock,
            mock(SubscriptionEntitlementService.class), mock(SecuritiesCredentialService.class),
            mock(SecuritiesMarketService.class),
            new StockMasterResolver(stockMasterRepository),
            new PaymentScheduleService(mock(AssetPaymentDayHistoryRepository.class)),
            new ServiceClock("Asia/Seoul"),
            mock(io.groo.damda.asset.repository.AssetTradeRepository.class),
            mock(org.springframework.transaction.PlatformTransactionManager.class),
            new io.groo.damda.securities.config.SecuritiesProperties(), ms -> { },
            mock(io.groo.damda.expense.repository.RecurringTransactionRepository.class));
        user = em.persist(User.createUser(null, "fx-user", "테스터", "fx@hangroo.io"));
    }

    private StockMaster master(StockMarket market, String symbol, String nameKr, String nameEn) {
        return em.persist(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
            market, symbol, null, market.name() + symbol, nameKr, nameEn, StockSecurityType.STOCK, "KRW")));
    }

    private Asset account(String name) {
        return em.persist(Asset.createAsset(user, name, AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null));
    }

    private void linked(Asset asset, String market, String symbol, int order) {
        holdingRepository.save(AssetHolding.create(asset, HoldingType.STOCK, YNType.Y, market, symbol,
            BigDecimal.ONE, null, null, 0L, order));
    }

    /** 국내 6자리 종목 12개 — 마스터와 짝이 맞는 보유. */
    private static String krSymbol(int i) {
        return String.format("%06d", 100 + i);
    }

    private long statementsOf(Runnable call) {
        em.flush();
        em.clear();
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        call.run();
        long count = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);
        return count;
    }

    private void usd(Asset asset, String amount, int order) {
        holdingRepository.save(AssetHolding.createFxCash(asset, "USD", new BigDecimal(amount),
            new BigDecimal("1300"), order));
    }

    @Test
    @DisplayName("목록 · 상세 — 외화 줄이 있어도 없어도 쿼리 수가 같다(자산이 늘어도)")
    void queryCountDoesNotGrowWithFx() {
        master(StockMarket.KOSPI, krSymbol(0), "국내종목0", null);
        Asset plain = account("주식만");
        linked(plain, "KOSPI", krSymbol(0), 0);

        long listPlain = statementsOf(() -> sut.getAssets(user.getRowId()));
        long detailPlain = statementsOf(() -> sut.getAsset(plain.getRowId(), user.getRowId()));

        Asset mixed = account("주식 + 달러");
        linked(mixed, "KOSPI", krSymbol(0), 0);
        usd(mixed, "1234.56", 1);
        for (int i = 0; i < 5; i++) {
            usd(account("달러" + i), "10.00", 0);
        }
        long detailMixed = statementsOf(() -> sut.getAsset(mixed.getRowId(), user.getRowId()));
        long listMany = statementsOf(() -> sut.getAssets(user.getRowId()));

        assertThat(detailMixed).isEqualTo(detailPlain);
        assertThat(listMany).isEqualTo(listPlain);

        AssetServiceDto.AssetInfo info = sut.getAsset(mixed.getRowId(), user.getRowId());
        assertThat(info.holdings()).singleElement()
            .satisfies(h -> assertThat(h.nameKr()).isEqualTo("국내종목0"));
        assertThat(info.fxCash()).singleElement().satisfies(f -> {
            assertThat(f.currency()).isEqualTo("USD");
            assertThat(f.amount()).isEqualByComparingTo("1234.56");
            assertThat(f.krwValue()).isEqualTo(1_604_928L); // round(1234.56 × 1300)
        });
        assertThat(info.fxCashBalance()).isEqualTo(1_604_928L);
        assertThat(sut.getAssets(user.getRowId()))
            .filteredOn(a -> a.assetName().startsWith("달러"))
            .hasSize(5)
            .allSatisfy(a -> {
                assertThat(a.holdings()).isEmpty();
                assertThat(a.fxCash()).hasSize(1);
            });
    }

    @Test
    @DisplayName("외화 줄만 있는 계좌는 종목 마스터를 읽지 않는다")
    void fxOnlyNoMasterQuery() {
        Asset fx = account("달러만");
        usd(fx, "100", 0);
        Asset empty = account("빈 계좌");

        long withFx = statementsOf(() -> sut.getAsset(fx.getRowId(), user.getRowId()));
        long withNone = statementsOf(() -> sut.getAsset(empty.getRowId(), user.getRowId()));

        // 자산 1 + 보유 1 — 마스터 질의가 붙지 않는다.
        assertThat(withFx).isEqualTo(withNone).isLessThanOrEqualTo(2);
    }

    @Test
    @DisplayName("저장 후 다시 읽은 외화 줄 — 통화 · 금액 · 환율 · 평가가 그대로(컬럼 매핑)")
    void persistedColumns() {
        Asset fx = account("달러");
        usd(fx, "-0.01", 0);
        em.flush();
        em.clear();

        AssetHolding line = holdingRepository.findActiveByAsset(fx.getRowId()).get(0);
        assertThat(line.isFxCash()).isTrue();
        assertThat(line.getCurrency()).isEqualTo("USD");
        assertThat(line.getQuantity()).isEqualByComparingTo("-0.01");
        assertThat(line.getExchangeRate()).isEqualByComparingTo("1300");
        assertThat(line.getHoldingValue()).isEqualTo(-13L);
        assertThat(line.getTotalCost()).isZero();
    }
}
