package io.groo.damda.stock.repository;

import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.stock.domain.StockMasterSyncFileResult;
import io.groo.damda.stock.domain.StockMasterSyncMarketResult;
import io.groo.damda.stock.domain.StockMasterSyncRun;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncFileStatus;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import io.groo.damda.stock.type.StockMasterSyncRunStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import io.groo.core.exception.IntegrityViolations;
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
 * 동기화 회차 리포지토리 슬라이스 — H2 실제 SQL.
 *
 * <p>{@code running_slot} 은 매핑하지 않는 DB 생성 칸이라 엔티티로 만든 H2 스키마에는 없다. 운영 DDL 과 같은 생성 칸 · 유니크
 * 키를 테스트 트랜잭션 밖에서 붙였다 떼어 "RUNNING 은 하나만" 을 실제 DB 제약으로 본다(H2 는 DDL 이 트랜잭션을 커밋해서
 * 트랜잭션 안에서 붙이면 테스트 행이 남는다). 운영 DDL 은 {@code IF(`status` = 'RUNNING', 'X', NULL)} 인데 H2 에 IF 함수가 없어
 * 같은 뜻의 CASE 로 쓴다.
 *
 * <p>{@code PersistenceExceptionTranslationPostProcessor} 를 들이는 이유 — {@code @DataJpaTest} 슬라이스는 안 붙이지만
 * 운영에서는 부트가 붙여 {@code DataIntegrityViolationException} 으로 나온다(회차 기록이 그걸 잡는다).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        StockMasterSyncRunQueryDslRepository.class, PersistenceExceptionTranslationPostProcessor.class})
@ActiveProfiles("test")
class StockMasterSyncRunRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 22, 0);

    @Autowired private TestEntityManager em;
    @Autowired private StockMasterSyncRunRepository repository;
    @Autowired private DataSource dataSource;

    @BeforeTransaction
    void addRunningSlot() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("ALTER TABLE stock_master_sync_run ADD COLUMN IF NOT EXISTS running_slot varchar(1) "
            + "GENERATED ALWAYS AS (CASE WHEN status = 'RUNNING' THEN 'X' END)");
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS UK_stock_master_sync_run_running_slot "
            + "ON stock_master_sync_run (running_slot)");
    }

    @AfterTransaction
    void dropRunningSlot() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP INDEX IF EXISTS UK_stock_master_sync_run_running_slot");
        jdbc.execute("ALTER TABLE stock_master_sync_run DROP COLUMN IF EXISTS running_slot");
    }

    @Test
    @DisplayName("RUNNING 은 DB 하나에 하나만 — 둘째 RUNNING 은 유니크 키에 걸린다")
    void secondRunningCollides() {
        repository.insert(StockMasterSyncRun.start(StockMasterSyncTrigger.SCHEDULE, NOW));

        // 운영처럼 @Repository 번역을 거쳐 스프링 예외로 나오고, 회차 기록이 보는 판정(UNIQUE)으로도 읽힌다
        assertThatThrownBy(() -> repository.insert(StockMasterSyncRun.start(StockMasterSyncTrigger.BACKFILL, NOW)))
            .isInstanceOfSatisfying(DataIntegrityViolationException.class,
                e -> assertThat(IntegrityViolations.isUnique(e)).isTrue());
    }

    @Test
    @DisplayName("끝난 회차 · SKIPPED 는 자리를 차지하지 않는다 — 끝나면 다음 RUNNING 이 들어간다")
    void finishedRunsFreeTheSlot() {
        StockMasterSyncRun first = repository.insert(StockMasterSyncRun.start(StockMasterSyncTrigger.SCHEDULE, NOW));
        repository.insert(StockMasterSyncRun.skipped(StockMasterSyncTrigger.BACKFILL, NOW, "바쁨"));
        repository.insert(StockMasterSyncRun.skipped(StockMasterSyncTrigger.SCHEDULE, NOW, "바쁨"));
        first.finish(StockMasterSyncRunStatus.SUCCEEDED, NOW.plusMinutes(3), emptyTotals(), null);
        em.flush();

        StockMasterSyncRun next = repository.insert(StockMasterSyncRun.start(StockMasterSyncTrigger.SCHEDULE, NOW.plusDays(1)));

        assertThat(next.getRowId()).isNotNull();
    }

    @Test
    @DisplayName("남은 RUNNING 찾기 — 기준 시각보다 먼저 시작한 RUNNING 만, 감사 칸은 system")
    void findsStaleRunning() {
        StockMasterSyncRun stale = repository.insert(StockMasterSyncRun.start(StockMasterSyncTrigger.SCHEDULE, NOW.minusHours(2)));
        repository.insert(StockMasterSyncRun.skipped(StockMasterSyncTrigger.SCHEDULE, NOW.minusHours(3), "바쁨"));
        em.clear();

        List<StockMasterSyncRun> found = repository.findRunningStartedBefore(NOW.minusMinutes(30));

        assertThat(found).extracting(StockMasterSyncRun::getRowId).containsExactly(stale.getRowId());
        assertThat(found.getFirst().getCreateBy()).isEqualTo("system");
        assertThat(repository.findRunningStartedBefore(NOW.minusHours(3))).isEmpty();
        assertThat(repository.findById(stale.getRowId())).isPresent();
    }

    @Test
    @DisplayName("파일 · 시장 결과를 회차에 붙여 넣는다")
    void savesResults() {
        StockMasterSyncRun run = repository.insert(StockMasterSyncRun.start(StockMasterSyncTrigger.SCHEDULE, NOW));
        repository.saveFileResults(List.of(StockMasterSyncFileResult.of(run.getRowId(), MasterFile.KIS_NAS,
            StockMasterSyncFileStatus.OK, new StockMasterSyncFileResult.Counts(10, 1, 0, 2, 3, 4), 100L, 50L, null)));
        repository.saveMarketResults(List.of(StockMasterSyncMarketResult.of(run.getRowId(), StockMarket.US,
            StockMasterSyncMarketStatus.UNCHANGED, null, new StockMasterSyncMarketResult.Counts(9, 0, 0, 0, 0), null)));
        em.flush();
        em.clear();

        StockMasterSyncFileResult file = em.getEntityManager()
            .createQuery("select f from StockMasterSyncFileResult f", StockMasterSyncFileResult.class).getSingleResult();
        assertThat(file.getRunRowId()).isEqualTo(run.getRowId());
        assertThat(file.getRecordCount()).isEqualTo(10);
        assertThat(file.getDeactivatedCount()).isEqualTo(4);
        StockMasterSyncMarketResult market = em.getEntityManager()
            .createQuery("select m from StockMasterSyncMarketResult m", StockMasterSyncMarketResult.class).getSingleResult();
        assertThat(market.getMarketCode()).isEqualTo(StockMarket.US);
        assertThat(market.getActiveBefore()).isEqualTo(9);
    }

    private static StockMasterSyncRun.Totals emptyTotals() {
        return new StockMasterSyncRun.Totals(null, null, null, null, null, null, null, null, null);
    }
}
