package io.groo.damda.asset.service;

import io.groo.core.exception.BusinessException;
import io.groo.core.exception.EntityNotFoundException;
import io.groo.core.exception.InvalidValueException;
import io.groo.core.time.ServiceClock;
import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.domain.AssetTrade;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetPaymentDayHistoryRepository;
import io.groo.damda.asset.repository.AssetQueryDslRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTradeRepository;
import io.groo.damda.asset.repository.AssetTransferRepository;
import io.groo.damda.asset.service.dto.AssetServiceDto;
import io.groo.damda.asset.service.dto.AssetServiceDto.HoldingCommand;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto.CreateTradeCommand;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.card.repository.CardBillingRepository;
import io.groo.damda.card.repository.CardCatalogRepository;
import io.groo.damda.card.service.PaymentScheduleService;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.common.patch.Patch;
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
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 보유 종목코드 · 별칭(결정 D)과 자산 삭제 시 보유 정리(결정 E) — 진짜 JPA(H2)로 두 서비스를 함께 굴린다.
 *
 * <p>지키려는 것이 저장된 행에 있다 — "옛 클라이언트가 저장해도 코드가 남는가", "합친 뒤 재계산이 맞는가",
 * "지운 보유 행을 매매가 읽는가" 는 목 저장소로는 보이지 않는다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        AssetQueryDslRepository.class, StockMasterQueryDslRepository.class})
@ActiveProfiles("test")
@DisplayName("보유 종목코드 · 별칭(D) · 자산 삭제 정리(E)")
class HoldingSymbolAliasTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 12, 0);

    @Autowired private TestEntityManager em;
    @Autowired private EntityManagerFactory emf;
    @Autowired private AssetRepository assetRepository;
    @Autowired private AssetHoldingRepository holdingRepository;
    @Autowired private AssetTradeRepository tradeRepository;
    @Autowired private StockMasterRepository stockMasterRepository;

    private AssetServiceImpl assets;
    private AssetTradeServiceImpl trades;
    private User user;
    private Long userId;

    @BeforeEach
    void setUp() {
        user = em.persist(User.createUser(null, "alias-user", "테스터", "alias@hangroo.io"));
        userId = user.getRowId();
        UserRepository users = mock(UserRepository.class);
        given(users.findById(userId)).willReturn(Optional.of(user));
        UserClock userClock = mock(UserClock.class);
        given(userClock.now(any())).willReturn(NOW);
        given(userClock.today(any())).willReturn(NOW.toLocalDate());
        // 잔액 집계는 이 시험의 관심 밖이다 — 0 으로 둔다(질의도 안 나간다).
        AssetBalanceHistoryService balances = mock(AssetBalanceHistoryService.class);
        given(balances.balanceAt(any(), any())).willReturn(AssetBalanceHistoryService.Split.ZERO);
        StockMasterResolver resolver = new StockMasterResolver(stockMasterRepository);
        assets = new AssetServiceImpl(
            assetRepository, holdingRepository,
            mock(AssetTransferRepository.class), users,
            mock(CardCatalogRepository.class), mock(CardBillingRepository.class),
            mock(ExpenseRepository.class), balances, userClock,
            mock(SubscriptionEntitlementService.class), mock(SecuritiesCredentialService.class),
            mock(SecuritiesMarketService.class), resolver,
            new PaymentScheduleService(mock(AssetPaymentDayHistoryRepository.class)),
            new ServiceClock("Asia/Seoul"), tradeRepository,
            mock(org.springframework.transaction.PlatformTransactionManager.class),
            new io.groo.damda.securities.config.SecuritiesProperties(), ms -> { },
            mock(io.groo.damda.expense.repository.RecurringTransactionRepository.class));
        trades = new AssetTradeServiceImpl(tradeRepository, holdingRepository, assetRepository, users,
            mock(ExpenseRepository.class), balances, userClock, mock(AssetService.class), resolver,
            mock(io.groo.core.util.MessageResolver.class));

        master(StockMarket.US, "AAPL", "애플", "APPLE INC");
        master(StockMarket.KOSPI, "005930", "삼성전자", null);
    }

    // === 도우미 ================================================================

    private void master(StockMarket market, String symbol, String nameKr, String nameEn) {
        em.persist(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
            market, symbol, null, market.name() + symbol, nameKr, nameEn, StockSecurityType.STOCK, "KRW")));
    }

    private Asset account() {
        return em.persist(Asset.createAsset(user, "증권", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null));
    }

    /** 수동 줄 — 종목코드 · 별칭은 Patch(null=유지, ""=해제). */
    private static HoldingCommand manual(Long rowId, HoldingType type, String name, Long value, String qty,
                                         String marketCode, String symbol, String alias) {
        return new HoldingCommand(rowId, type, false, marketCode, symbol,
            qty == null ? null : new BigDecimal(qty), name, value, null, null, alias);
    }

    private static HoldingCommand linked(Long rowId, String symbol, String qty) {
        return new HoldingCommand(rowId, HoldingType.STOCK, true, null, symbol, new BigDecimal(qty),
            null, null, null, null, null);
    }

    private AssetServiceDto.AssetInfo create(List<HoldingCommand> holdings) {
        return assets.createAsset(new AssetServiceDto.CreateAssetCommand(
            userId, "증권", AssetType.INVESTMENT, 0L, null, "KRW", null, null, null, null, 0,
            YNType.Y, YNType.N, null, null, null, null, holdings));
    }

    private AssetServiceDto.AssetInfo update(Long assetId, List<HoldingCommand> holdings) {
        return assets.updateAsset(assetId, userId, new AssetServiceDto.UpdateAssetCommand(
            Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(),
            Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(),
            Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent(), holdings));
    }

    private AssetTradeServiceDto.TradeInfo trade(Long assetId, TradeType type, String key, boolean linked,
                                                 String qty, long amount) {
        return trades.createTrade(new CreateTradeCommand(userId, assetId, type, HoldingType.STOCK, null, key,
            linked, new BigDecimal(qty), amount, 0L, LocalDateTime.of(2026, 12, 1, 10, 0), null, null));
    }

    private List<AssetHolding> active(Long assetId) {
        em.flush();
        em.clear();
        return holdingRepository.findActiveByAsset(assetId);
    }

    private static void assertNotFound(Runnable call) {
        assertThatThrownBy(call::run)
            .isInstanceOf(EntityNotFoundException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(DeskErrorCode.ASSET_NOT_FOUND));
    }

    // === D: 종목코드 · 별칭 ======================================================

    @Nested
    @DisplayName("수동 줄의 종목코드 · 별칭 — Patch 의미")
    class Patches {

        @Test
        @DisplayName("구독 없이 검색으로 고른 수동 줄도 코드를 저장하고, 응답에 마스터 이름이 붙는다")
        void manualKeepsCodeAndGetsNames() {
            AssetServiceDto.AssetInfo info = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "1", "US", " aapl ", "내 애플")));

            AssetServiceDto.HoldingInfo h = info.holdings().get(0);
            assertThat(h.linked()).isFalse();
            assertThat(h.symbol()).isEqualTo("AAPL");
            assertThat(h.marketCode()).isEqualTo("US");
            assertThat(h.holdingName()).isEqualTo("APPLE INC");
            assertThat(h.holdingAlias()).isEqualTo("내 애플");
            assertThat(h.nameKr()).isEqualTo("애플");
            assertThat(h.nameEn()).isEqualTo("APPLE INC");
            // 연동이 아니니 시세 평가 대상이 아니다 — 평가액은 손으로 적은 값이 그대로다.
            assertThat(h.holdingValue()).isEqualTo(100_000L);
        }

        @Test
        @DisplayName("옛 클라이언트 저장(코드 · 별칭 null 또는 키 없음) — 코드 · 시장 · 별칭이 그대로 남는다")
        void oldClientSaveKeepsCodeAndAlias() {
            Long assetId = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "1", "US", "AAPL", "내 애플"))).rowId();
            Long rowId = active(assetId).get(0).getRowId();

            // 옛 웹: tossSymbol · marketCode 를 null 로 싣는다 / 옛 앱: 키를 안 싣는다 — 둘 다 명령에서 null 이다.
            update(assetId, List.of(manual(rowId, HoldingType.STOCK, "APPLE INC", 120_000L, "1", null, null, null)));

            AssetHolding saved = active(assetId).get(0);
            assertThat(saved.getRowId()).isEqualTo(rowId);
            assertThat(saved.getSymbol()).isEqualTo("AAPL");
            assertThat(saved.getMarketCode()).isEqualTo("US");
            assertThat(saved.getHoldingAlias()).isEqualTo("내 애플");
            assertThat(saved.getHoldingValue()).isEqualTo(120_000L);
        }

        @Test
        @DisplayName("rowId 없이 와도 같은 이름 줄에 붙어 코드가 유지된다")
        void keyMatchedLineKeepsCode() {
            Long assetId = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "1", "US", "AAPL", null))).rowId();

            update(assetId, List.of(manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "1", null, null, null)));

            assertThat(active(assetId)).singleElement()
                .satisfies(h -> assertThat(h.getSymbol()).isEqualTo("AAPL"));
        }

        @Test
        @DisplayName("명시적 해제 — tossSymbol \"\" 은 코드 · 시장을, holdingAlias \"\" 는 별칭을 뗀다")
        void explicitClear() {
            Long assetId = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "1", "US", "AAPL", "내 애플"))).rowId();
            Long rowId = active(assetId).get(0).getRowId();

            update(assetId, List.of(manual(rowId, HoldingType.STOCK, "APPLE INC", 100_000L, "1", null, "", "")));

            AssetHolding saved = active(assetId).get(0);
            assertThat(saved.getSymbol()).isNull();
            assertThat(saved.getMarketCode()).isNull();
            assertThat(saved.getHoldingAlias()).isNull();
            assertThat(saved.getHoldingName()).isEqualTo("APPLE INC");
        }

        @Test
        @DisplayName("수동 줄 코드는 STOCK 만 — 수동 GOLD · CRYPTO 에 종목코드 · 시장코드가 오면 400, 해제(\"\")는 받는다")
        void codeOnlyOnStock() {
            assertThatThrownBy(() -> create(List.of(
                manual(null, HoldingType.GOLD, "금괴", 1_000L, "1", null, "AAPL", null))))
                .isInstanceOf(InvalidValueException.class);
            assertThatThrownBy(() -> create(List.of(
                manual(null, HoldingType.CRYPTO, "비트코인", 1_000L, "1", "US", null, null))))
                .isInstanceOf(InvalidValueException.class);

            Long assetId = create(List.of(manual(null, HoldingType.GOLD, "금괴", 1_000L, "1", null, "", null))).rowId();
            assertThatThrownBy(() -> update(assetId, List.of(
                manual(null, HoldingType.GOLD, "금괴", 1_000L, "1", null, "AAPL", null))))
                .isInstanceOf(InvalidValueException.class);
            assertThat(active(assetId)).singleElement().satisfies(h -> assertThat(h.getSymbol()).isNull());
        }

        @Test
        @DisplayName("STOCK 줄을 GOLD 로 바꾸면 코드가 떨어진다(키 없음이어도)")
        void typeChangeDropsCode() {
            Long assetId = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "1", "US", "AAPL", null))).rowId();
            Long rowId = active(assetId).get(0).getRowId();

            update(assetId, List.of(manual(rowId, HoldingType.GOLD, "APPLE INC", 100_000L, "1", null, null, null)));

            AssetHolding saved = active(assetId).get(0);
            assertThat(saved.getHoldingType()).isEqualTo(HoldingType.GOLD);
            assertThat(saved.getSymbol()).isNull();
            assertThat(saved.getMarketCode()).isNull();
        }

        @Test
        @DisplayName("별칭 100자 초과는 400")
        void aliasTooLong() {
            assertThatThrownBy(() -> create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 1L, "1", null, null, "가".repeat(101)))))
                .isInstanceOf(InvalidValueException.class);
        }
    }

    @Test
    @DisplayName("별칭을 붙여도 holding_name 은 그대로 — 이름 키로 보낸 매매가 같은 줄에 붙는다")
    void aliasKeepsTradePairing() {
        Long assetId = create(List.of(
            manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "1", "US", "AAPL", null))).rowId();
        Long rowId = active(assetId).get(0).getRowId();
        update(assetId, List.of(manual(rowId, HoldingType.STOCK, "APPLE INC", 100_000L, "1", null, null, "내 애플")));

        // 클라이언트는 holdingRowId 없이 이름(holding_name)으로 매매를 보낸다.
        AssetTradeServiceDto.TradeInfo t = trade(assetId, TradeType.BUY, "APPLE INC", false, "2", 200_000L);

        List<AssetHolding> rows = active(assetId);
        assertThat(rows).singleElement().satisfies(h -> {
            assertThat(h.getRowId()).isEqualTo(rowId);
            assertThat(h.getHoldingName()).isEqualTo("APPLE INC");
            assertThat(h.getHoldingAlias()).isEqualTo("내 애플");
            assertThat(h.getQuantity()).isEqualByComparingTo("3");
        });
        // 매매 응답도 같은 규칙으로 고를 재료를 싣는다 — 별칭 · 코드 · 마스터 이름.
        assertThat(t.holdingKey()).isEqualTo("APPLE INC");
        assertThat(t.holdingAlias()).isEqualTo("내 애플");
        assertThat(t.symbol()).isEqualTo("AAPL");
        assertThat(t.marketCode()).isEqualTo("US");
        assertThat(t.nameKr()).isEqualTo("애플");
    }

    @Test
    @DisplayName("전량 매도 취소로 되살린 줄은 지워진 원래 행의 코드 · 시장 · 별칭 · 자리를 잇는다")
    void reviveKeepsCodeAndAlias() {
        Long assetId = create(List.of(
            manual(null, HoldingType.GOLD, "금괴", 1_000L, "1", null, null, null),
            manual(null, HoldingType.STOCK, "APPLE INC", 300_000L, "3", "US", "AAPL", "내 애플"))).rowId();
        AssetHolding before = active(assetId).stream().filter(h -> "APPLE INC".equals(h.getHoldingName()))
            .findFirst().orElseThrow();
        int sort = before.getSortOrder();

        AssetTradeServiceDto.TradeInfo sell = trade(assetId, TradeType.SELL, "APPLE INC", false, "3", 330_000L);
        assertThat(active(assetId)).noneMatch(h -> "APPLE INC".equals(h.getHoldingName()));

        trades.deleteTrade(sell.rowId(), userId);

        AssetHolding revived = active(assetId).stream().filter(h -> "APPLE INC".equals(h.getHoldingName()))
            .findFirst().orElseThrow();
        assertThat(revived.isLinked()).isFalse();
        assertThat(revived.getSymbol()).isEqualTo("AAPL");
        assertThat(revived.getMarketCode()).isEqualTo("US");
        assertThat(revived.getHoldingAlias()).isEqualTo("내 애플");
        assertThat(revived.getSortOrder()).isEqualTo(sort);
        assertThat(revived.getQuantity()).isEqualByComparingTo("3");
    }

    // === 매매 응답 이름 ==========================================================

    @Test
    @DisplayName("매매 응답 — 수동 · 코드 있음, 지워진 보유, 연동, 코드 없음을 보유 1회 · 마스터 1회로 채운다")
    void tradeNamesWithFixedQueries() {
        Asset acc = account();
        // 다 팔아 지워진 수동(코드 있음) 보유 — 매매가 이 행을 읽어야 이름이 언어를 따른다.
        AssetHolding goneManual = holdingRepository.save(AssetHolding.create(acc, HoldingType.STOCK, YNType.N,
            "US", "AAPL", BigDecimal.ZERO, "APPLE INC", null, 0L, 0));
        goneManual.changeAlias("내 애플");
        goneManual.deleteHolding();
        AssetHolding samsung = holdingRepository.save(AssetHolding.create(acc, HoldingType.STOCK, YNType.Y,
            "KOSPI", "005930", BigDecimal.ONE, null, null, 0L, 1));
        AssetHolding gold = holdingRepository.save(AssetHolding.create(acc, HoldingType.GOLD, YNType.N,
            null, null, BigDecimal.ONE, "금괴", 1_000L, 0L, 2));

        persistTrade(acc, "APPLE INC", false, goneManual.getRowId());
        long one = statementsOf(() -> trades.getTrades(acc.getRowId(), userId));

        for (int i = 0; i < 4; i++) {
            persistTrade(acc, "APPLE INC", false, goneManual.getRowId());
            persistTrade(acc, "005930", true, samsung.getRowId());
            persistTrade(acc, "금괴", false, gold.getRowId());
        }
        persistTrade(acc, "005930", true, null); // 보유 아이디 없는 옛 연동 매매 — 활성 행의 시장으로
        long many = statementsOf(() -> trades.getTrades(acc.getRowId(), userId));

        // 자산 1 + 매매 1 + 보유(지운 행 포함) 1 + 마스터 1 — 매매 수와 무관하다.
        assertThat(many).isEqualTo(one);
        assertThat(many).isLessThanOrEqualTo(4);

        List<AssetTradeServiceDto.TradeInfo> infos = trades.getTrades(acc.getRowId(), userId);
        assertThat(infos).hasSize(14);
        assertThat(infos).filteredOn(t -> "APPLE INC".equals(t.holdingKey())).allSatisfy(t -> {
            assertThat(t.linked()).isFalse();
            assertThat(t.symbol()).isEqualTo("AAPL");
            assertThat(t.marketCode()).isEqualTo("US");
            assertThat(t.holdingAlias()).isEqualTo("내 애플");
            assertThat(t.nameKr()).isEqualTo("애플");
            assertThat(t.nameEn()).isEqualTo("APPLE INC");
        });
        assertThat(infos).filteredOn(t -> "005930".equals(t.holdingKey())).allSatisfy(t -> {
            assertThat(t.symbol()).isEqualTo("005930");
            assertThat(t.marketCode()).isEqualTo("KOSPI");
            assertThat(t.nameKr()).isEqualTo("삼성전자");
        });
        assertThat(infos).filteredOn(t -> "금괴".equals(t.holdingKey())).allSatisfy(t -> {
            assertThat(t.symbol()).isNull();
            assertThat(t.nameKr()).isNull();
            assertThat(t.holdingAlias()).isNull();
        });
    }

    private AssetTrade persistTrade(Asset acc, String key, boolean linked, Long holdingRowId) {
        AssetTrade t = AssetTrade.create(user, acc, null, TradeType.BUY, HoldingType.STOCK, key,
            linked ? YNType.Y : YNType.N, BigDecimal.ONE, 1_000L, 0L, BigDecimal.ONE, 1_000L,
            LocalDateTime.of(2026, 12, 1, 10, 0), null);
        if (holdingRowId != null) {
            t.linkHolding(holdingRowId);
        }
        return tradeRepository.save(t);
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

    // === 승격 합치기 =============================================================

    @Nested
    @DisplayName("승격 합치기 — 같은 종목의 연동 줄과 수동(코드 있음) 줄이 한 요청에 오면")
    class Promotion {

        @Test
        @DisplayName("수동 행을 승격해 한 줄로 — 수량 · 원가 합산, row_id · 별칭 유지, 이름 키 매매도 이 행을 가리킨다")
        void promotesManualRow() {
            Long assetId = account().getRowId();
            // 수동 매매로 생긴 줄(코드 없음) → 편집으로 코드를 붙인다.
            trade(assetId, TradeType.BUY, "APPLE INC", false, "3", 300_000L);
            Long rowId = active(assetId).get(0).getRowId();
            update(assetId, List.of(manual(rowId, HoldingType.STOCK, "APPLE INC", 300_000L, "3", "US", "AAPL", "내 애플")));
            // 이름으로만 묶인 옛 매매도 하나 둔다(보유 아이디 없음).
            Long legacyId = persistTrade(assetRepository.findById(assetId).orElseThrow(), "APPLE INC", false, null)
                .getRowId();

            // 구독 뒤 편집 폼에서 같은 종목을 검색해 연동 줄로 더했다.
            AssetServiceDto.AssetInfo info = update(assetId, List.of(
                manual(rowId, HoldingType.STOCK, "APPLE INC", 300_000L, "3", null, null, null),
                linked(null, "AAPL", "1")));

            assertThat(info.holdings()).singleElement().satisfies(h -> {
                assertThat(h.rowId()).isEqualTo(rowId);
                assertThat(h.linked()).isTrue();
                assertThat(h.symbol()).isEqualTo("AAPL");
                assertThat(h.quantity()).isEqualByComparingTo("4");
                assertThat(h.holdingAlias()).isEqualTo("내 애플");
            });
            AssetHolding merged = active(assetId).get(0);
            assertThat(merged.getRowId()).isEqualTo(rowId);
            // 원가 = 수동 행 원가(매수 300,000) + 연동 줄(새 줄 · 원가 없음 0).
            assertThat(merged.getTotalCost()).isEqualTo(300_000L);
            // 이름으로만 묶였던 옛 매매도 승격된 행 아이디를 단다 — 키가 이름에서 종목코드로 바뀌어도 짝이 남는다.
            assertThat(tradeRepository.findById(legacyId)).get()
                .satisfies(t -> assertThat(t.getHoldingRowId()).isEqualTo(rowId));
        }

        @Test
        @DisplayName("연동 행 · 수동 행이 둘 다 있으면 연동 행이 남고, 수동 행은 지워지며 그 매매가 옮겨 간다 — 재계산도 맞다")
        void mergesIntoLinkedRowAndReplays() {
            Asset acc = account();
            Long assetId = acc.getRowId();
            AssetHolding manualRow = holdingRepository.save(AssetHolding.create(acc, HoldingType.STOCK, YNType.N,
                "US", "AAPL", new BigDecimal("3"), "APPLE INC", null, 300_000L, 0));
            manualRow.changeAlias("내 애플");
            AssetHolding linkedRow = holdingRepository.save(AssetHolding.create(acc, HoldingType.STOCK, YNType.Y,
                "US", "AAPL", new BigDecimal("2"), null, null, 200_000L, 1));
            // 수동 행의 매매(기초 0 + 매수 3) — 보유 = 기초 + 변동분 합.
            AssetTrade manualBuy = AssetTrade.create(user, acc, null, TradeType.BUY, HoldingType.STOCK, "APPLE INC",
                YNType.N, new BigDecimal("3"), 300_000L, 0L, new BigDecimal("3"), 300_000L,
                LocalDateTime.of(2026, 11, 1, 10, 0), null);
            manualBuy.linkHolding(manualRow.getRowId());
            tradeRepository.save(manualBuy);
            Long manualId = manualRow.getRowId();
            Long linkedId = linkedRow.getRowId();
            Long buyId = manualBuy.getRowId();

            update(assetId, List.of(
                linked(linkedId, "AAPL", "2"),
                manual(manualId, HoldingType.STOCK, "APPLE INC", 300_000L, "3", null, null, null)));

            List<AssetHolding> rows = active(assetId);
            assertThat(rows).singleElement().satisfies(h -> {
                assertThat(h.getRowId()).isEqualTo(linkedId);
                assertThat(h.isLinked()).isTrue();
                assertThat(h.getQuantity()).isEqualByComparingTo("5");
                assertThat(h.getTotalCost()).isEqualTo(500_000L);
                assertThat(h.getHoldingAlias()).isEqualTo("내 애플");
            });
            assertThat(holdingRepository.findById(manualId)).get()
                .satisfies(h -> assertThat(h.getIsDeleted()).isEqualTo(YNType.Y));
            assertThat(tradeRepository.findById(buyId)).get()
                .satisfies(t -> assertThat(t.getHoldingRowId()).isEqualTo(linkedId));

            // 연동 매도 1주 → 취소. 취소가 부르는 재계산이 합친 줄 전체(기초 2 + 수동 매수 3)를 다시 쌓는다.
            AssetTradeServiceDto.TradeInfo sell = trade(assetId, TradeType.SELL, "AAPL", true, "1", 120_000L);
            assertThat(active(assetId).get(0).getQuantity()).isEqualByComparingTo("4");
            trades.deleteTrade(sell.rowId(), userId);

            AssetHolding after = active(assetId).get(0);
            assertThat(after.getRowId()).isEqualTo(linkedId);
            assertThat(after.getQuantity()).isEqualByComparingTo("5");
            assertThat(after.getTotalCost()).isEqualTo(500_000L);
            // 옮겨 간 수동 매매의 이름도 남은 행에서 읽는다.
            assertThat(trades.getTrades(assetId, userId)).filteredOn(t -> t.rowId().equals(buyId))
                .singleElement().satisfies(t -> {
                    assertThat(t.symbol()).isEqualTo("AAPL");
                    assertThat(t.holdingAlias()).isEqualTo("내 애플");
                    assertThat(t.nameKr()).isEqualTo("애플");
                });
        }

        @Test
        @DisplayName("수동 줄이 목록에서 빠졌으면 합치지 않는다 — 지운 것으로 본다(종전대로)")
        void removedManualIsNotMerged() {
            Long assetId = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 300_000L, "3", "US", "AAPL", null))).rowId();

            update(assetId, List.of(linked(null, "AAPL", "1")));

            assertThat(active(assetId)).singleElement().satisfies(h -> {
                assertThat(h.isLinked()).isTrue();
                assertThat(h.getQuantity()).isEqualByComparingTo("1");
            });
        }

        @Test
        @DisplayName("생성 요청에 둘 다 있어도 연동 한 줄로 만든다")
        void mergesOnCreate() {
            AssetServiceDto.AssetInfo info = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 300_000L, "3", "US", "AAPL", "내 애플"),
                linked(null, "AAPL", "1")));

            assertThat(info.holdings()).singleElement().satisfies(h -> {
                assertThat(h.linked()).isTrue();
                assertThat(h.quantity()).isEqualByComparingTo("4");
                assertThat(h.holdingAlias()).isEqualTo("내 애플");
            });
        }
    }

    // === E: 자산 삭제 ============================================================

    @Test
    @DisplayName("결제 계좌가 지운 자산이면 매수 저장 · 미리보기 모두 ASSET_NOT_FOUND(404)")
    void deletedSettlementAssetIsNotFound() {
        Long investId = account().getRowId();
        Asset bank = em.persist(Asset.createAsset(user, "통장", AssetType.BANK_ACCOUNT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null));
        assets.deleteAsset(bank.getRowId(), userId, false);
        CreateTradeCommand buy = new CreateTradeCommand(userId, investId, TradeType.BUY, HoldingType.STOCK,
            null, "APPLE INC", false, BigDecimal.ONE, 1_000L, 0L, NOW, null, bank.getRowId());

        assertNotFound(() -> trades.createTrade(buy));
        assertNotFound(() -> trades.previewTrade(buy));
        assertThat(active(investId)).isEmpty();
    }

    @Nested
    @DisplayName("자산 삭제 — 보유 · 외화 줄은 함께 지우고 매매는 남긴다, 지운 자산은 404")
    class DeleteAsset {

        private Long assetId;
        private Long tradeId;

        @BeforeEach
        void prepare() {
            assetId = create(List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 100_000L, "2", "US", "AAPL", null))).rowId();
            holdingRepository.save(AssetHolding.createFxCash(assetRepository.findById(assetId).orElseThrow(),
                "USD", new BigDecimal("10"), new BigDecimal("1400"), 0));
            tradeId = trade(assetId, TradeType.SELL, "APPLE INC", false, "1", 110_000L).rowId();
            trade(assetId, TradeType.BUY, "APPLE INC", false, "1", 100_000L);
            assertThat(active(assetId)).hasSize(2);

            assets.deleteAsset(assetId, userId, false);
        }

        @Test
        @DisplayName("보유(종목 · CASH_FX)는 삭제 표시, 매매는 남는다")
        void cascadesHoldingsKeepsTrades() {
            assertThat(active(assetId)).isEmpty();
            assertThat(holdingRepository.findAllByAssetIncludingDeleted(assetId))
                .hasSize(2).allSatisfy(h -> assertThat(h.getIsDeleted()).isEqualTo(YNType.Y));
            assertThat(tradeRepository.findActiveByAsset(assetId, YNType.N)).hasSize(2);
        }

        @Test
        @DisplayName("지운 자산의 매매 생성 · 미리보기 · 조회 · 취소, 자산 상세는 ASSET_NOT_FOUND(404)")
        void deletedAssetIsNotFound() {
            CreateTradeCommand buy = new CreateTradeCommand(userId, assetId, TradeType.BUY, HoldingType.STOCK,
                null, "APPLE INC", false, BigDecimal.ONE, 1_000L, 0L, NOW, null, null);
            assertNotFound(() -> trades.createTrade(buy));
            assertNotFound(() -> trades.previewTrade(buy));
            assertNotFound(() -> trades.getTrades(assetId, userId));
            assertNotFound(() -> trades.deleteTrade(tradeId, userId));
            assertNotFound(() -> assets.getAsset(assetId, userId));

            assertNotFound(() -> update(assetId, List.of(
                manual(null, HoldingType.STOCK, "APPLE INC", 1L, "1", null, null, null))));

            // 취소 · 수정이 막혔으니 보유가 되살아나지 않는다.
            assertThat(active(assetId)).isEmpty();
            assertThat(DeskErrorCode.ASSET_NOT_FOUND.getHttpStatus().value()).isEqualTo(404);
        }
    }
}
