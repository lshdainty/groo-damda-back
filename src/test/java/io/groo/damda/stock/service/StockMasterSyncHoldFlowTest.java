package io.groo.damda.stock.service;

import io.groo.core.time.ServiceClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.support.time.UtcClockTestConfig;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.config.StockMasterSyncHoldProperties;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.domain.StockMasterSyncHoldItem;
import io.groo.damda.stock.repository.StockMasterQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.repository.StockMasterSyncHoldQueryDslRepository;
import io.groo.damda.stock.service.StockMasterDerivationWriter.ApprovalApply;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketPlan;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncHoldCloseReason;
import io.groo.damda.stock.type.StockMasterSyncHoldItemAction;
import io.groo.damda.stock.type.StockMasterSyncHoldReason;
import io.groo.damda.stock.type.StockMasterSyncHoldStatus;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import io.groo.damda.user.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 보류 흐름 통합 — 원천 → 계획 → 판정 → 반영 · 보류를 H2 실제 SQL 로 본다.
 *
 * <p>미국(KIS 나스닥 파일) 종목 100개를 백필로 넣어 두고, 원천에서 40개를 빼 정기 회차를 돌리면 비활성 40 &gt; 기준 30 이라
 * 보류된다. {@code open_slot} 은 매핑하지 않는 DB 생성 칸이라 운영 DDL 과 같은 칸 · 유니크 키를 테스트 트랜잭션 밖에서
 * 붙였다 뗀다(H2 에 IF 가 없어 CASE 로 쓴다).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class, UtcClockTestConfig.class,
        StockMasterSourceQueryDslRepository.class, StockMasterQueryDslRepository.class,
        StockMasterSyncHoldQueryDslRepository.class, StockMasterSyncHoldProperties.class,
        StockMasterDerivationWriter.class, StockMasterDeriver.class, StockMasterHoldJudge.class,
        StockMasterSyncHoldService.class})
@ActiveProfiles("test")
class StockMasterSyncHoldFlowTest {

    private static final int LISTED = 100;

    @Autowired private TestEntityManager em;
    @Autowired private DataSource dataSource;
    @Autowired private StockMasterSourceRepository sourceRepository;
    @Autowired private StockMasterRepository stockMasterRepository;
    @Autowired private StockMasterDeriver deriver;
    @Autowired private StockMasterDerivationWriter writer;

    private StockMasterSourceSynchronizer synchronizer;

    @BeforeTransaction
    void addOpenSlot() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("ALTER TABLE stock_master_sync_hold ADD COLUMN IF NOT EXISTS open_slot varchar(10) "
            + "GENERATED ALWAYS AS (CASE WHEN status = 'OPEN' THEN market_code END)");
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS UK_stock_master_sync_hold_open_slot "
            + "ON stock_master_sync_hold (open_slot)");
    }

    @AfterTransaction
    void dropOpenSlot() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP INDEX IF EXISTS UK_stock_master_sync_hold_open_slot");
        jdbc.execute("ALTER TABLE stock_master_sync_hold DROP COLUMN IF EXISTS open_slot");
    }

    @BeforeEach
    void setUp() {
        synchronizer = new StockMasterSourceSynchronizer(sourceRepository, new ServiceClock("Asia/Seoul"));
        sync(LISTED);
        StockMasterDeriveResult backfill = derive(StockMasterSyncTrigger.BACKFILL, null);
        assertThat(backfill.inserted()).isEqualTo(LISTED);
    }

    /** KIS 나스닥 파일에 A000 … 의 앞 {@code count} 개 종목을 싣는다(나머지는 원천에서 비활성). */
    private void sync(int count) {
        List<SourceRecord> records = IntStream.range(0, count)
            .mapToObj(i -> new SourceRecord("NAS", symbol(i), null, null, "NAME " + i, "2", "USD", Map.of("i", "" + i)))
            .toList();
        synchronizer.sync(MasterFile.KIS_NAS, records);
        em.flush();
        em.clear();
    }

    private static String symbol(int i) {
        return "A%03d".formatted(i);
    }

    private StockMasterDeriveResult derive(StockMasterSyncTrigger trigger, Long runRowId) {
        StockMasterDeriveResult result = deriver.derive(new StockMasterSyncContext(trigger, runRowId));
        em.flush();
        em.clear();
        return result;
    }

    private static MarketResult us(StockMasterDeriveResult result) {
        return result.markets().stream().filter(m -> m.market() == StockMarket.US).findFirst().orElseThrow();
    }

    private List<StockMasterSyncHold> holds() {
        return em.getEntityManager()
            .createQuery("select h from StockMasterSyncHold h order by h.rowId", StockMasterSyncHold.class)
            .getResultList();
    }

    private List<StockMasterSyncHoldItem> items(Long holdRowId) {
        return em.getEntityManager()
            .createQuery("select i from StockMasterSyncHoldItem i where i.holdRowId = :id order by i.symbol",
                StockMasterSyncHoldItem.class)
            .setParameter("id", holdRowId)
            .getResultList();
    }

    private long activeUs() {
        return stockMasterRepository.findAllByMarketIncludingInactive(StockMarket.US).stream()
            .filter(StockMaster::isActive).count();
    }

    private void persistHolding(String symbol, boolean deleted) {
        User user = em.persist(User.createUser(null, "hold-" + symbol + deleted, "테스터", symbol + deleted + "@porest.com"));
        Asset asset = em.persist(Asset.createAsset(user, "증권계좌", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null));
        AssetHolding holding = em.persist(AssetHolding.create(asset, HoldingType.STOCK, YNType.Y, "US", symbol,
            BigDecimal.ONE, null, null, 0L, 0));
        if (deleted) {
            holding.deleteHolding();
        }
        em.flush();
    }

    @Test
    @DisplayName("비활성이 기준을 넘으면 반영하지 않고 보류 — 미리보기 · 보유 수 · 숫자 · 기준을 남긴다")
    void overLimitIsHeld() {
        persistHolding(symbol(99), false);
        persistHolding(symbol(99), true);
        sync(60);

        StockMasterDeriveResult result = derive(StockMasterSyncTrigger.SCHEDULE, 11L);

        assertThat(us(result).status()).isEqualTo(StockMasterSyncMarketStatus.HELD);
        assertThat(us(result).holdRowId()).isNotNull();
        assertThat(result.heldMarkets()).isEqualTo(1);
        assertThat(result.deactivated()).isZero();
        assertThat(activeUs()).isEqualTo(LISTED);

        StockMasterSyncHold hold = holds().getFirst();
        assertThat(hold.getRowId()).isEqualTo(us(result).holdRowId());
        assertThat(hold.getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
        assertThat(hold.getReasons()).isEqualTo(StockMasterSyncHoldReason.MARKET_DEACTIVATE.name());
        assertThat(hold.getRunRowId()).isEqualTo(11L);
        assertThat(hold.getLastRunRowId()).isEqualTo(11L);
        assertThat(hold.getActiveBefore()).isEqualTo(LISTED);
        assertThat(hold.getDeactivatedCount()).isEqualTo(40);
        assertThat(hold.getInsertedCount()).isZero();
        assertThat(hold.getDeactivateLimit()).isEqualTo(30);
        assertThat(hold.getInsertLimit()).isEqualTo(50);
        assertThat(hold.getRunDeactivatedTotal()).isEqualTo(40);
        assertThat(hold.getRunDeactivateLimit()).isEqualTo(200);
        assertThat(hold.getHoldingCount()).isEqualTo(1);
        assertThat(hold.getPlanHash()).hasSize(64);
        assertThat(hold.getCreateBy()).isEqualTo("system");

        List<StockMasterSyncHoldItem> items = items(hold.getRowId());
        assertThat(items).hasSize(40).allSatisfy(i -> {
            assertThat(i.getAction()).isEqualTo(StockMasterSyncHoldItemAction.DEACTIVATE);
            assertThat(i.getStockMasterRowId()).isNotNull();
            assertThat(i.getChangedFields()).isNull();
        });
        assertThat(items.getLast().getSymbol()).isEqualTo(symbol(99));
        assertThat(items.getLast().getHoldingCount()).isEqualTo(1);
        assertThat(items.getLast().getNameKr()).isEqualTo("NAME 99");
        assertThat(items.getFirst().getHoldingCount()).isZero();
    }

    @Test
    @DisplayName("같은 계획이면 보류를 그대로 두고 마지막 회차만 고친다")
    void samePlanKeepsHold() {
        sync(60);
        derive(StockMasterSyncTrigger.SCHEDULE, 11L);

        StockMasterDeriveResult again = derive(StockMasterSyncTrigger.SCHEDULE, 12L);

        assertThat(holds()).hasSize(1);
        StockMasterSyncHold hold = holds().getFirst();
        assertThat(hold.getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
        assertThat(hold.getRunRowId()).isEqualTo(11L);
        assertThat(hold.getLastRunRowId()).isEqualTo(12L);
        assertThat(us(again).holdRowId()).isEqualTo(hold.getRowId());
        assertThat(items(hold.getRowId())).hasSize(40);
    }

    @Test
    @DisplayName("계획이 달라지면 옛 보류를 PLAN_CHANGED 로 닫고 새 보류를 연다")
    void changedPlanReopens() {
        sync(60);
        derive(StockMasterSyncTrigger.SCHEDULE, 11L);
        sync(59);

        StockMasterDeriveResult changed = derive(StockMasterSyncTrigger.SCHEDULE, 12L);

        List<StockMasterSyncHold> holds = holds();
        assertThat(holds).hasSize(2);
        assertThat(holds.get(0).getStatus()).isEqualTo(StockMasterSyncHoldStatus.EXPIRED);
        assertThat(holds.get(0).getCloseReason()).isEqualTo(StockMasterSyncHoldCloseReason.PLAN_CHANGED);
        assertThat(holds.get(0).getClosedAt()).isNotNull();
        assertThat(holds.get(1).getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
        assertThat(holds.get(1).getDeactivatedCount()).isEqualTo(41);
        assertThat(holds.get(1).getPlanHash()).isNotEqualTo(holds.get(0).getPlanHash());
        assertThat(us(changed).holdRowId()).isEqualTo(holds.get(1).getRowId());
        assertThat(items(holds.get(1).getRowId())).hasSize(41);
    }

    @Test
    @DisplayName("버린 뒤 같은 계획이 또 나오면 새 보류를 다시 연다")
    void discardedPlanReopens() {
        sync(60);
        derive(StockMasterSyncTrigger.SCHEDULE, 11L);
        StockMasterSyncHold first = em.find(StockMasterSyncHold.class, holds().getFirst().getRowId());
        first.discard(7L, java.time.LocalDateTime.of(2026, 12, 29, 1, 0));
        em.flush();
        em.clear();

        derive(StockMasterSyncTrigger.SCHEDULE, 12L);

        List<StockMasterSyncHold> holds = holds();
        assertThat(holds).extracting(StockMasterSyncHold::getStatus)
            .containsExactly(StockMasterSyncHoldStatus.DISCARDED, StockMasterSyncHoldStatus.OPEN);
        assertThat(holds.get(1).getPlanHash()).isEqualTo(holds.get(0).getPlanHash());
    }

    @Test
    @DisplayName("기준 안으로 들어오면 반영하고 열린 보류를 AUTO_APPLIED 로 닫는다")
    void withinLimitAutoApplies() {
        sync(60);
        derive(StockMasterSyncTrigger.SCHEDULE, 11L);
        sync(75);

        StockMasterDeriveResult applied = derive(StockMasterSyncTrigger.SCHEDULE, 12L);

        assertThat(us(applied).status()).isEqualTo(StockMasterSyncMarketStatus.APPLIED);
        assertThat(us(applied).deactivated()).isEqualTo(25);
        assertThat(activeUs()).isEqualTo(75);
        StockMasterSyncHold hold = holds().getFirst();
        assertThat(hold.getStatus()).isEqualTo(StockMasterSyncHoldStatus.EXPIRED);
        assertThat(hold.getCloseReason()).isEqualTo(StockMasterSyncHoldCloseReason.AUTO_APPLIED);
    }

    @Test
    @DisplayName("백필 회차는 기준을 넘어도 보류하지 않고 반영한다")
    void backfillNeverHolds() {
        sync(10);

        StockMasterDeriveResult result = derive(StockMasterSyncTrigger.BACKFILL, 11L);

        assertThat(us(result).status()).isEqualTo(StockMasterSyncMarketStatus.APPLIED);
        assertThat(us(result).deactivated()).isEqualTo(90);
        assertThat(holds()).isEmpty();
    }

    @Test
    @DisplayName("회차 기록이 없으면 보류를 남길 수 없어 반영하지 않고 FAILED 로 둔다")
    void heldWithoutRunIsFailedNotApplied() {
        sync(60);

        StockMasterDeriveResult result = derive(StockMasterSyncTrigger.SCHEDULE, null);

        assertThat(us(result).status()).isEqualTo(StockMasterSyncMarketStatus.FAILED);
        assertThat(us(result).errorMessage()).isEqualTo(StockMasterDeriver.HOLD_WITHOUT_RUN_MESSAGE);
        assertThat(activeUs()).isEqualTo(LISTED);
        assertThat(holds()).isEmpty();
    }

    @Test
    @DisplayName("추가 · 수정 미리보기 — INSERT 는 새 값 · 행 없음, UPDATE 는 지금 값과 바뀐 칸")
    void insertAndUpdatePreview() {
        List<SourceRecord> records = new java.util.ArrayList<>(IntStream.range(0, LISTED)
            .mapToObj(i -> new SourceRecord("NAS", symbol(i), null, null,
                i == 0 ? "RENAMED 0" : "NAME " + i, "2", "USD", Map.of("i", "" + i)))
            .toList());
        IntStream.range(0, 51).forEach(i -> records.add(
            new SourceRecord("NAS", "N%03d".formatted(i), null, null, "NEW " + i, "2", "USD", Map.of())));
        synchronizer.sync(MasterFile.KIS_NAS, records);
        em.flush();
        em.clear();

        StockMasterDeriveResult result = derive(StockMasterSyncTrigger.SCHEDULE, 11L);

        assertThat(us(result).status()).isEqualTo(StockMasterSyncMarketStatus.HELD);
        StockMasterSyncHold hold = holds().getFirst();
        assertThat(hold.getReasons()).isEqualTo(StockMasterSyncHoldReason.MARKET_INSERT.name());
        assertThat(hold.getInsertedCount()).isEqualTo(51);
        assertThat(hold.getUpdatedCount()).isEqualTo(1);
        assertThat(hold.getHoldingCount()).isZero();
        List<StockMasterSyncHoldItem> items = items(hold.getRowId());
        StockMasterSyncHoldItem update = items.stream()
            .filter(i -> i.getAction() == StockMasterSyncHoldItemAction.UPDATE).findFirst().orElseThrow();
        assertThat(update.getSymbol()).isEqualTo(symbol(0));
        assertThat(update.getNameKr()).isEqualTo("NAME 0");
        assertThat(update.getChangedFields()).isEqualTo("name_kr,name_en");
        assertThat(update.getHoldingCount()).isNull();
        StockMasterSyncHoldItem insert = items.stream()
            .filter(i -> i.getAction() == StockMasterSyncHoldItemAction.INSERT).findFirst().orElseThrow();
        assertThat(insert.getStockMasterRowId()).isNull();
        assertThat(insert.getNameEn()).startsWith("NEW ");
        assertThat(insert.getHoldingCount()).isNull();
        // 수정도 반영되지 않았다
        assertThat(stockMasterRepository.findAllByMarketIncludingInactive(StockMarket.US).stream()
            .filter(s -> s.getSymbol().equals(symbol(0))).findFirst().orElseThrow().getNameEn()).isEqualTo("NAME 0");
    }

    @Test
    @DisplayName("계획 지문 — 같은 원천이면 같고, 승인 반영은 지문이 같을 때만 쓴다")
    void approvalAppliesOnlyWithSameHash() {
        sync(60);
        ListingPlanner.Plan plan = deriver.snapshot().plan();
        List<ListingPlanner.Listing> listings = plan.listingsOf(StockMarket.US);
        MarketPlan first = writer.planMarket(StockMarket.US, listings);
        MarketPlan second = writer.planMarket(StockMarket.US, deriver.snapshot().plan().listingsOf(StockMarket.US));
        assertThat(second.planHash()).isEqualTo(first.planHash());
        assertThat(activeUs()).isEqualTo(LISTED);

        ApprovalApply stale = writer.applyMarketIfPlan(StockMarket.US, listings, "0".repeat(64));
        assertThat(stale.outcome()).isEmpty();
        assertThat(stale.plan().planHash()).isEqualTo(first.planHash());
        em.flush();
        em.clear();
        assertThat(activeUs()).isEqualTo(LISTED);

        ApprovalApply applied = writer.applyMarketIfPlan(StockMarket.US, listings, first.planHash());
        em.flush();
        em.clear();
        assertThat(applied.outcome()).isPresent();
        assertThat(applied.outcome().get().deactivated()).isEqualTo(40);
        assertThat(activeUs()).isEqualTo(60);

        assertThat(writer.applyMarketIfPlan(StockMarket.US, List.of(), first.planHash()).outcome()).isEmpty();
    }
}
