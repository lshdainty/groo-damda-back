package io.groo.damda.stock.repository;

import io.groo.core.exception.IntegrityViolations;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.stock.domain.StockMasterAdminRequest;
import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterAdminRequestStatus;
import io.groo.damda.stock.type.StockMasterSyncHoldCloseReason;
import io.groo.damda.stock.type.StockMasterSyncHoldReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 관리자 요청 · 보류 리포지토리 슬라이스 — H2 실제 SQL.
 *
 * <p>{@code pending_slot} · {@code open_slot} 은 매핑하지 않는 DB 생성 칸이라, 운영 DDL 과 같은 칸 · 유니크 키를 테스트
 * 트랜잭션 밖에서 붙였다 뗀다(H2 에 IF 가 없어 같은 뜻의 CASE 로 쓴다).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        StockMasterAdminRequestQueryDslRepository.class, StockMasterSyncHoldQueryDslRepository.class,
        PersistenceExceptionTranslationPostProcessor.class})
@ActiveProfiles("test")
class StockMasterAdminRequestRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 29, 3, 0);

    @Autowired private TestEntityManager em;
    @Autowired private StockMasterAdminRequestRepository repository;
    @Autowired private StockMasterSyncHoldRepository holdRepository;
    @Autowired private DataSource dataSource;

    @BeforeTransaction
    void addSlots() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("ALTER TABLE stock_master_admin_request ADD COLUMN IF NOT EXISTS pending_slot varchar(10) "
            + "GENERATED ALWAYS AS (CASE WHEN status IN ('PENDING', 'PROCESSING') THEN market_code END)");
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS UK_stock_master_admin_request_pending_slot "
            + "ON stock_master_admin_request (pending_slot)");
        jdbc.execute("ALTER TABLE stock_master_sync_hold ADD COLUMN IF NOT EXISTS open_slot varchar(10) "
            + "GENERATED ALWAYS AS (CASE WHEN status = 'OPEN' THEN market_code END)");
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS UK_stock_master_sync_hold_open_slot "
            + "ON stock_master_sync_hold (open_slot)");
    }

    @AfterTransaction
    void dropSlots() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP INDEX IF EXISTS UK_stock_master_admin_request_pending_slot");
        jdbc.execute("ALTER TABLE stock_master_admin_request DROP COLUMN IF EXISTS pending_slot");
        jdbc.execute("DROP INDEX IF EXISTS UK_stock_master_sync_hold_open_slot");
        jdbc.execute("ALTER TABLE stock_master_sync_hold DROP COLUMN IF EXISTS open_slot");
    }

    private StockMasterAdminRequest persist(String market) {
        StockMasterAdminRequest request = em.persist(StockMasterAdminRequest.pending("APPROVE", null, market, 7L, "관리자", "메모"));
        em.flush();
        return request;
    }

    private static StockMasterSyncHold hold(StockMarket market) {
        return StockMasterSyncHold.open(1L, market, List.of(StockMasterSyncHoldReason.MARKET_INSERT),
            new StockMasterSyncHold.Figures(10, 60, 0, 0, 0, 50, 30, 0, 200), "b".repeat(64), NOW);
    }

    @Test
    @DisplayName("PENDING 을 오래된 순으로 — 처리 중 · 끝난 요청은 빠진다")
    void pendingOldestFirst() {
        StockMasterAdminRequest first = persist("US");
        StockMasterAdminRequest second = persist("KOSPI");
        StockMasterAdminRequest done = persist("TSE");
        done.finish(StockMasterAdminRequestStatus.DONE, "끝", null, NOW);
        em.flush();

        assertThat(repository.findPendingIds()).containsExactly(first.getRowId(), second.getRowId());
    }

    @Test
    @DisplayName("집기는 원자적 — PENDING 일 때만 PROCESSING 으로, 두 번째는 실패. 되돌리면 다시 PENDING")
    void claimAndRelease() {
        StockMasterAdminRequest request = persist("US");

        assertThat(repository.claim(request.getRowId(), NOW)).isTrue();
        assertThat(repository.claim(request.getRowId(), NOW)).isFalse();
        em.clear();
        StockMasterAdminRequest picked = repository.findById(request.getRowId()).orElseThrow();
        assertThat(picked.getStatus()).isEqualTo(StockMasterAdminRequestStatus.PROCESSING);
        assertThat(picked.getPickedAt()).isEqualTo(NOW);
        assertThat(picked.getModifyBy()).isEqualTo("system");

        assertThat(repository.findProcessingPickedBefore(NOW.plusMinutes(11))).extracting(StockMasterAdminRequest::getRowId)
            .containsExactly(request.getRowId());
        assertThat(repository.findProcessingPickedBefore(NOW)).isEmpty();

        assertThat(repository.release(request.getRowId(), NOW)).isTrue();
        assertThat(repository.release(request.getRowId(), NOW)).isFalse();
        em.clear();
        StockMasterAdminRequest released = repository.findById(request.getRowId()).orElseThrow();
        assertThat(released.getStatus()).isEqualTo(StockMasterAdminRequestStatus.PENDING);
        assertThat(released.getPickedAt()).isNull();
    }

    @Test
    @DisplayName("시장당 열린 요청은 하나 — 같은 시장 둘째 PENDING 은 유니크 키에 걸리고, 끝난 요청은 자리를 비운다")
    void onePendingPerMarket() {
        StockMasterAdminRequest first = persist("US");

        assertThatThrownBy(() -> persist("US"))
            .satisfies(e -> assertThat(IntegrityViolations.isUnique(e)).isTrue());
        em.clear();

        StockMasterAdminRequest reloaded = repository.findById(first.getRowId()).orElseThrow();
        reloaded.finish(StockMasterAdminRequestStatus.REJECTED, "거절", null, NOW);
        em.flush();
        assertThat(persist("US").getRowId()).isNotNull();
    }

    @Test
    @DisplayName("보류 — 시장당 OPEN 하나, 닫은 뒤 flush 하면 새 OPEN 이 들어간다")
    void oneOpenHoldPerMarket() {
        StockMasterSyncHold open = holdRepository.insert(hold(StockMarket.US));

        assertThatThrownBy(() -> holdRepository.insert(hold(StockMarket.US)))
            .isInstanceOf(DataIntegrityViolationException.class);
        em.clear();

        StockMasterSyncHold reloaded = holdRepository.findOpenByMarket(StockMarket.US).orElseThrow();
        assertThat(reloaded.getRowId()).isEqualTo(open.getRowId());
        reloaded.expire(StockMasterSyncHoldCloseReason.PLAN_CHANGED, null, NOW);
        holdRepository.flush();
        StockMasterSyncHold next = holdRepository.insert(hold(StockMarket.US));

        assertThat(holdRepository.findOpenByMarket(StockMarket.US)).get()
            .extracting(StockMasterSyncHold::getRowId).isEqualTo(next.getRowId());
        assertThat(holdRepository.findOpenByMarket(StockMarket.KOSPI)).isEmpty();
        assertThat(holdRepository.findById(open.getRowId())).isPresent();
        assertThat(holdRepository.countActiveHoldings(StockMarket.US, List.of())).isEmpty();
    }
}
