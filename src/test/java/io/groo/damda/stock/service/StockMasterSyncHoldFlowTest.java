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
import io.groo.damda.stock.config.StockMasterAdminProperties;
import io.groo.damda.stock.config.StockMasterSyncHoldProperties;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.domain.StockMasterAdminRequest;
import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.domain.StockMasterSyncHoldItem;
import io.groo.damda.stock.repository.StockMasterAdminRequestQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterAdminRequestRepository;
import io.groo.damda.stock.repository.StockMasterQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.repository.StockMasterSyncHoldQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterSyncHoldRepository;
import io.groo.damda.stock.service.StockMasterDerivationWriter.ApprovalApply;
import io.groo.damda.stock.service.StockMasterDerivationWriter.MarketPlan;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterAdminRequestStatus;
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
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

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
        StockMasterSyncHoldService.class, StockMasterAdminRequestQueryDslRepository.class})
@ActiveProfiles("test")
class StockMasterSyncHoldFlowTest {

    private static final int LISTED = 100;

    @Autowired private TestEntityManager em;
    @Autowired private DataSource dataSource;
    @Autowired private StockMasterSourceRepository sourceRepository;
    @Autowired private StockMasterRepository stockMasterRepository;
    @Autowired private StockMasterDeriver deriver;
    @Autowired private StockMasterDerivationWriter writer;
    @Autowired private StockMasterSyncHoldProperties holdProperties;
    @Autowired private StockMasterSyncHoldRepository holdRepository;
    @Autowired private StockMasterAdminRequestRepository requestRepository;
    @Autowired private PlatformTransactionManager transactionManager;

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

    // ── 상장 목록이 빈 시장 — 하노이(HNX) 종목이 호치민(HSX)으로 옮겨 HNX 가 통째로 빈 경우

    private static final List<String> MOVED = List.of("PVS", "SHS", "IDC");

    /** 옮기기 전 — 한투 · 나무 모두 HNX. HSX 에는 VNM 하나. 백필로 넣어 둔다. */
    private void listedOnHnx() {
        syncVn(MasterFile.KIS_HSX, "HSX", List.of("VNM"));
        syncVn(MasterFile.KIS_HNX, "HNX", MOVED);
        syncNhVn("HNX");
        StockMasterDeriveResult backfill = derive(StockMasterSyncTrigger.BACKFILL, null);
        assertThat(market(backfill, StockMarket.HNX).inserted()).isEqualTo(MOVED.size());
        assertThat(activeSymbols(StockMarket.HSX)).containsExactly("VNM");
    }

    /** 옮긴 뒤 — 한투 호치민 파일과 나무가 HSX 로 준다. 한투 하노이 파일은 그대로 남아 있다. */
    private void moveToHsx() {
        List<String> hsx = new ArrayList<>(MOVED);
        hsx.add("VNM");
        syncVn(MasterFile.KIS_HSX, "HSX", hsx);
        syncNhVn("HSX");
    }

    private void syncVn(MasterFile file, String sourceMarket, List<String> symbols) {
        synchronizer.sync(file, symbols.stream()
            .map(s -> new SourceRecord(sourceMarket, s, null, "종목" + s, "NAME " + s, "2", "VND", Map.of())).toList());
        em.flush();
        em.clear();
    }

    /** 나무 해외 파일 — VNM 은 늘 HSX, 옮기는 종목은 {@code exchange}. */
    private void syncNhVn(String exchange) {
        List<SourceRecord> records = new ArrayList<>();
        records.add(new SourceRecord("HSX", "VNM", null, "종목VNM", "NAME VNM", "01", "VND", Map.of()));
        MOVED.forEach(s -> records.add(new SourceRecord(exchange, s, null, "종목" + s, "NAME " + s, "01", "VND", Map.of())));
        synchronizer.sync(MasterFile.NH_OVERSEAS, records);
        em.flush();
        em.clear();
    }

    private static MarketResult market(StockMasterDeriveResult result, StockMarket market) {
        return result.markets().stream().filter(m -> m.market() == market).findFirst().orElseThrow();
    }

    private List<String> activeSymbols(StockMarket market) {
        return stockMasterRepository.findAllByMarketIncludingInactive(market).stream()
            .filter(StockMaster::isActive).map(StockMaster::getSymbol).sorted().toList();
    }

    /** 보류 승인 요청 하나를 실제 처리기로 처리한다 — 회차 기록만 흉내 낸다. */
    private StockMasterAdminRequest approve(StockMasterSyncHold hold) {
        StockMasterAdminProperties admin = new StockMasterAdminProperties();
        admin.setSsoUserIds(List.of(7L));
        StockMasterSyncRunRecorder recorder = mock(StockMasterSyncRunRecorder.class);
        given(recorder.acquireExclusive(any())).willReturn(Optional.of(55L));
        StockMasterAdminRequest request = em.persist(StockMasterAdminRequest.pending("APPROVE", hold.getRowId(),
            hold.getMarketCode().name(), 7L, "관리자", "이전 확인"));
        em.flush();
        em.clear();
        new StockMasterAdminRequestProcessor(requestRepository, holdRepository, admin, recorder, deriver, writer,
            Clock.systemUTC(), transactionManager).processPending();
        em.flush();
        em.clear();
        return em.find(StockMasterAdminRequest.class, request.getRowId());
    }

    @Test
    @DisplayName("거래소 이전으로 빈 시장 — 옮겨 간 HSX 는 반영, HNX 는 기준 이하여도 보류. 승인하면 HNX 행만 비활성, 다음 회차는 건너뜀")
    void emptyMarketHeldThenApproved() {
        listedOnHnx();
        moveToHsx();

        StockMasterDeriveResult result = derive(StockMasterSyncTrigger.SCHEDULE, 11L);

        assertThat(market(result, StockMarket.HSX).status()).isEqualTo(StockMasterSyncMarketStatus.APPLIED);
        assertThat(activeSymbols(StockMarket.HSX)).containsExactly("IDC", "PVS", "SHS", "VNM");
        assertThat(market(result, StockMarket.HNX).status()).isEqualTo(StockMasterSyncMarketStatus.HELD);
        assertThat(result.deactivated()).isZero();
        assertThat(activeSymbols(StockMarket.HNX)).containsExactly("IDC", "PVS", "SHS");
        StockMasterSyncHold hold = holds().getFirst();
        assertThat(hold.getRowId()).isEqualTo(market(result, StockMarket.HNX).holdRowId());
        assertThat(hold.getMarketCode()).isEqualTo(StockMarket.HNX);
        assertThat(hold.getReasons()).isEqualTo(StockMasterSyncHoldReason.MARKET_DEACTIVATE.name());
        assertThat(hold.getActiveBefore()).isEqualTo(3);
        assertThat(hold.getDeactivatedCount()).isEqualTo(3);
        assertThat(hold.getInsertedCount()).isZero();
        assertThat(hold.getUpdatedCount()).isZero();
        assertThat(hold.getRunDeactivatedTotal()).isZero();
        assertThat(items(hold.getRowId())).extracting(StockMasterSyncHoldItem::getSymbol)
            .containsExactly("IDC", "PVS", "SHS");
        assertThat(items(hold.getRowId())).extracting(StockMasterSyncHoldItem::getAction)
            .containsOnly(StockMasterSyncHoldItemAction.DEACTIVATE);

        // 같은 계획이 또 나오면 같은 보류를 유지한다
        StockMasterDeriveResult again = derive(StockMasterSyncTrigger.SCHEDULE, 12L);
        assertThat(market(again, StockMarket.HNX).holdRowId()).isEqualTo(hold.getRowId());
        assertThat(market(again, StockMarket.HSX).status()).isEqualTo(StockMasterSyncMarketStatus.UNCHANGED);
        assertThat(holds()).singleElement().satisfies(h -> {
            assertThat(h.getStatus()).isEqualTo(StockMasterSyncHoldStatus.OPEN);
            assertThat(h.getLastRunRowId()).isEqualTo(12L);
        });

        // 승인 — HNX 행만 비활성
        StockMasterAdminRequest request = approve(hold);
        assertThat(request.getStatus()).isEqualTo(StockMasterAdminRequestStatus.DONE);
        assertThat(holds()).singleElement()
            .satisfies(h -> assertThat(h.getStatus()).isEqualTo(StockMasterSyncHoldStatus.APPROVED));
        assertThat(activeSymbols(StockMarket.HNX)).isEmpty();
        assertThat(activeSymbols(StockMarket.HSX)).containsExactly("IDC", "PVS", "SHS", "VNM");
        assertThat(activeUs()).isEqualTo(LISTED);

        // 그다음 회차 — 활성 행이 없어 건너뛰고 새 보류도 없다
        StockMasterDeriveResult after = derive(StockMasterSyncTrigger.SCHEDULE, 13L);
        assertThat(market(after, StockMarket.HNX).status()).isEqualTo(StockMasterSyncMarketStatus.SKIPPED_EMPTY);
        assertThat(market(after, StockMarket.HSX).status()).isEqualTo(StockMasterSyncMarketStatus.UNCHANGED);
        assertThat(after.heldMarkets()).isZero();
        assertThat(holds()).hasSize(1);
    }

    @Test
    @DisplayName("빈 시장 승인도 지문이 달라졌으면 만료 — 아무 행도 비활성으로 돌리지 않는다")
    void emptyMarketApprovalExpiresWhenPlanChanged() {
        listedOnHnx();
        moveToHsx();
        derive(StockMasterSyncTrigger.SCHEDULE, 11L);
        StockMasterSyncHold hold = holds().getFirst();
        // 상장 목록은 여전히 비었지만, 보류 뒤 한 행이 이미 비활성이 되어 계획이 달라졌다
        stockMasterRepository.findAllByMarketIncludingInactive(StockMarket.HNX).stream()
            .filter(s -> s.getSymbol().equals("PVS")).findFirst().orElseThrow().deactivate();
        em.flush();
        em.clear();

        StockMasterAdminRequest request = approve(hold);

        assertThat(request.getStatus()).isEqualTo(StockMasterAdminRequestStatus.EXPIRED);
        assertThat(holds()).singleElement().satisfies(h -> {
            assertThat(h.getStatus()).isEqualTo(StockMasterSyncHoldStatus.EXPIRED);
            assertThat(h.getCloseReason()).isEqualTo(StockMasterSyncHoldCloseReason.PLAN_CHANGED);
        });
        assertThat(activeSymbols(StockMarket.HNX)).containsExactly("IDC", "SHS");
    }

    @Test
    @DisplayName("백필 회차나 보류를 꺼 둔 정기 회차는 빈 시장을 손대지 않는다(SKIPPED_EMPTY)")
    void emptyMarketUntouchedWhenHoldInactive() {
        listedOnHnx();
        moveToHsx();

        StockMasterDeriveResult backfill = derive(StockMasterSyncTrigger.BACKFILL, 11L);
        assertThat(market(backfill, StockMarket.HNX).status()).isEqualTo(StockMasterSyncMarketStatus.SKIPPED_EMPTY);

        holdProperties.setEnabled(false);
        try {
            StockMasterDeriveResult disabled = derive(StockMasterSyncTrigger.SCHEDULE, 12L);
            assertThat(market(disabled, StockMarket.HNX).status()).isEqualTo(StockMasterSyncMarketStatus.SKIPPED_EMPTY);
        } finally {
            holdProperties.setEnabled(true);
        }
        assertThat(activeSymbols(StockMarket.HNX)).containsExactly("IDC", "PVS", "SHS");
        assertThat(holds()).isEmpty();
    }

    @Test
    @DisplayName("빈 목록의 자동 반영은 아무것도 하지 않는다 — 안전판")
    void applyMarketIgnoresEmptyListing() {
        assertThat(writer.applyMarket(StockMarket.US, List.of())).isEqualTo(StockMasterDerivationWriter.MarketOutcome.EMPTY);
        em.flush();
        em.clear();
        assertThat(activeUs()).isEqualTo(LISTED);
    }
}
