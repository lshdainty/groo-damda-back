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
 * 보유 응답의 종목명(nameKr · nameEn) — 진짜 JPA(H2)로 <b>쿼리 수가 보유 수를 따라 늘지 않는지</b>와
 * (시장, 심볼) 짝짓기가 맞는지 본다(2026-12-03 사용자 결정 1-A).
 *
 * <p>보유마다 종목 마스터를 한 번씩 읽으면 종목 12개 계좌의 목록 한 번에 12번이 더 나간다.
 * 심볼을 모아 IN 1회로 읽어야 한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        AssetQueryDslRepository.class, StockMasterQueryDslRepository.class})
@ActiveProfiles("test")
@DisplayName("보유 종목명 — 마스터 IN 1회 · 고정 쿼리 수")
class HoldingMasterNamesQueryTest {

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
        user = em.persist(User.createUser(null, "names-user", "테스터", "names@hangroo.io"));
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

    @Test
    @DisplayName("목록 · 상세 — 보유 1개와 12개의 쿼리 수가 같다")
    void queryCountDoesNotGrowWithHoldings() {
        for (int i = 0; i < 12; i++) {
            master(StockMarket.KOSPI, krSymbol(i), "국내종목" + i, null);
        }
        Asset one = account("하나");
        linked(one, "KOSPI", krSymbol(0), 0);

        long listOne = statementsOf(() -> sut.getAssets(user.getRowId()));
        long detailOne = statementsOf(() -> sut.getAsset(one.getRowId(), user.getRowId()));

        Asset twelve = account("열둘");
        for (int i = 0; i < 12; i++) {
            linked(twelve, "KOSPI", krSymbol(i), i);
        }
        long detailTwelve = statementsOf(() -> sut.getAsset(twelve.getRowId(), user.getRowId()));
        // 목록은 자산 둘(보유 1 + 12) — 자산이 늘어도 보유 · 마스터는 한 번씩이다.
        long listThirteen = statementsOf(() -> sut.getAssets(user.getRowId()));

        assertThat(detailTwelve).isEqualTo(detailOne);
        assertThat(listThirteen).isEqualTo(listOne);
        // 자산 1 + 보유 1 + 마스터 1 (사용자 프록시는 아이디만 읽어 질의가 없다)
        assertThat(detailTwelve).isLessThanOrEqualTo(3);

        List<AssetServiceDto.HoldingInfo> holdings = sut.getAsset(twelve.getRowId(), user.getRowId()).holdings();
        assertThat(holdings).hasSize(12);
        assertThat(holdings).allSatisfy(h -> assertThat(h.nameKr()).startsWith("국내종목"));
        assertThat(holdings.get(11).nameKr()).isEqualTo("국내종목11");
        assertThat(holdings).allSatisfy(h -> assertThat(h.nameEn()).isNull());
    }

    @Test
    @DisplayName("이름 짝짓기 — 시장이 있으면 그 시장, 없으면 KIS · 미국 우선, 미연동 · 없는 종목은 null")
    void matchesByMarketThenPriority() {
        master(StockMarket.KOSPI, "005930", "삼성전자", null);
        // 미국 종목은 한글명 칸에 영문이 든 경우가 많다 — 가공 없이 그대로 내린다.
        master(StockMarket.AMS, "SPY", "SPDR S&P 500 ETF TRUST", "SPDR S&P 500 ETF TRUST");
        master(StockMarket.LSE, "SPY", "런던 SPY", "SPY LONDON");
        master(StockMarket.NAS, "AAPL", "애플", "APPLE INC");

        Asset acc = account("섞임");
        linked(acc, "KOSPI", "005930", 0);
        linked(acc, "LSE", "SPY", 1);            // 시장을 알면 그 시장의 이름
        linked(acc, null, "AAPL", 2);            // 시장 미확정 — 우선순위로 하나
        linked(acc, "NAS", "ZZZZ", 3);           // 마스터에 없음
        holdingRepository.save(AssetHolding.create(acc, HoldingType.GOLD, YNType.N, null, null,
            BigDecimal.TEN, "금괴", 1_000_000L, 0L, 4));

        Map<Integer, AssetServiceDto.HoldingInfo> bySort = statementsAnd(acc).stream()
            .collect(Collectors.toMap(AssetServiceDto.HoldingInfo::sortOrder, Function.identity()));

        assertThat(bySort.get(0).nameKr()).isEqualTo("삼성전자");
        assertThat(bySort.get(0).nameEn()).isNull();
        assertThat(bySort.get(1).nameKr()).isEqualTo("런던 SPY");
        assertThat(bySort.get(1).nameEn()).isEqualTo("SPY LONDON");
        assertThat(bySort.get(2).nameKr()).isEqualTo("애플");
        assertThat(bySort.get(2).nameEn()).isEqualTo("APPLE INC");
        assertThat(bySort.get(3).nameKr()).isNull();
        // 미연동은 심볼이 없다 — 이름 칸은 비고 holdingName 은 그대로다.
        assertThat(bySort.get(4).nameKr()).isNull();
        assertThat(bySort.get(4).holdingName()).isEqualTo("금괴");
    }

    @Test
    @DisplayName("미국 통합 시장 US — 보유가 US 로 연결되고 응답에 거래소(exchangeCode)가 marketCode 와 나란히 실린다")
    void usHoldingCarriesExchangeCode() {
        em.persist(StockMaster.derive(new io.groo.damda.stock.domain.StockMasterValues(StockMarket.US, "AAPL",
            "US0378331005", "애플", "NH", "APPLE INC", StockSecurityType.STOCK, "USD", "NASDAQ", 4, null, "KIS")));
        master(StockMarket.KOSPI, "005930", "삼성전자", null);
        Asset acc = account("미국");
        linked(acc, "US", "AAPL", 0);
        linked(acc, "KOSPI", "005930", 1);

        List<AssetServiceDto.HoldingInfo> holdings = statementsAnd(acc);

        assertThat(holdings.get(0).marketCode()).isEqualTo("US");
        assertThat(holdings.get(0).nameKr()).isEqualTo("애플");
        assertThat(holdings.get(0).exchangeCode()).isEqualTo("NASDAQ");
        // 옛 경로로 만든 행은 M2 가 채우기 전까지 거래소가 비어 있다
        assertThat(holdings.get(1).exchangeCode()).isNull();
        assertThat(io.groo.damda.asset.controller.dto.AssetApiDto.HoldingResponse.from(holdings.get(0)).exchangeCode())
            .isEqualTo("NASDAQ");
    }

    @Test
    @DisplayName("시장 미확정 심볼이 여러 시장에 걸리면 KIS 소유 · 미국 시장 쪽 이름")
    void ambiguousSymbolFollowsResolverPriority() {
        master(StockMarket.LSE, "SPY", "런던 SPY", "SPY LONDON");
        master(StockMarket.AMS, "SPY", "SPDR S&P 500 ETF TRUST", "SPDR S&P 500 ETF TRUST");
        Asset acc = account("모호");
        linked(acc, null, "SPY", 0);

        List<AssetServiceDto.HoldingInfo> holdings = statementsAnd(acc);

        assertThat(holdings.get(0).nameKr()).isEqualTo("SPDR S&P 500 ETF TRUST");
    }

    @Test
    @DisplayName("심볼 있는 보유가 없으면 종목 마스터를 읽지 않는다")
    void noSymbolNoMasterQuery() {
        Asset acc = account("현물");
        holdingRepository.save(AssetHolding.create(acc, HoldingType.GOLD, YNType.N, null, null,
            BigDecimal.TEN, "금괴", 1_000_000L, 0L, 0));
        Asset empty = account("빈 계좌");

        long withUnlinked = statementsOf(() -> sut.getAsset(acc.getRowId(), user.getRowId()));
        long withNone = statementsOf(() -> sut.getAsset(empty.getRowId(), user.getRowId()));

        // 자산 1 + 보유 1 — 마스터 질의가 붙지 않는다.
        assertThat(withUnlinked).isEqualTo(withNone).isLessThanOrEqualTo(2);
    }

    private List<AssetServiceDto.HoldingInfo> statementsAnd(Asset acc) {
        em.flush();
        em.clear();
        return new ArrayList<>(sut.getAsset(acc.getRowId(), user.getRowId()).holdings());
    }
}
