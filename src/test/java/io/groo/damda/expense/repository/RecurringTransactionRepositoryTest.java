package io.groo.damda.expense.repository;

import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.expense.domain.ExpenseCategory;
import io.groo.damda.expense.domain.RecurringTransaction;
import io.groo.damda.expense.service.dto.RecurringTransactionServiceDto;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import io.groo.damda.expense.type.ExpenseType;
import io.groo.damda.expense.type.TxKind;
import io.groo.damda.expense.type.RecurringFrequency;
import io.groo.damda.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RecurringTransaction QueryDsl 리포 슬라이스 테스트 — H2(create-drop)에서 실제 SQL 로 검증.
 *
 * <p>soft-delete(isDeleted=N) 필터, nextExecutionDate 오름차순 정렬, 카테고리 참조 여부,
 * 그리고 findDueTransactions 의 복합 실행 조건(활성·기한·최대횟수 가드)을 검증한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        RecurringTransactionQueryDslRepository.class})
@ActiveProfiles("test")
class RecurringTransactionRepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private RecurringTransactionRepository repository;
    @Autowired private EntityManagerFactory emf;

    private User persistUser(String userId) {
        return em.persist(User.createUser(null, userId, "테스터", userId + "@porest.com"));
    }

    private ExpenseCategory persistCategory(User user, String name) {
        return em.persist(ExpenseCategory.createCategory(user, name, "tag", "#fff", ExpenseType.EXPENSE, null));
    }

    private RecurringTransaction newRecurring(User user, ExpenseCategory cat, String desc,
                                              LocalDate nextExec, LocalDate endDate, Integer maxOccurrences) {
        return RecurringTransaction.createRecurring(
                user, cat, null, null, null, null, null,
                TxKind.EXPENSE, 10_000L, desc, "가게", "TRANSFER",
                RecurringFrequency.MONTHLY, 1, null, 1,
                null,
                LocalDate.of(2026, 1, 1), endDate, maxOccurrences,
                nextExec, true, true);
    }

    @Test
    @DisplayName("findByUser — 본인 반복거래만 nextExecutionDate 오름차순으로 반환하고 타인 것은 제외한다")
    void findByUserOrderedAndScoped() {
        User user = persistUser("u1");
        User other = persistUser("u2");
        em.persist(newRecurring(user, null, "7월", LocalDate.of(2026, 7, 10), null, null));
        em.persist(newRecurring(user, null, "6월", LocalDate.of(2026, 6, 15), null, null));
        em.persist(newRecurring(user, null, "8월", LocalDate.of(2026, 8, 1), null, null));
        em.persist(newRecurring(other, null, "타인", LocalDate.of(2026, 6, 1), null, null));
        em.flush();
        em.clear();

        List<RecurringTransaction> result = repository.findByUser(user.getRowId());

        assertThat(result).extracting(RecurringTransaction::getDescription)
                .containsExactly("6월", "7월", "8월");
    }

    @Test
    @DisplayName("soft delete 후에는 findById·findByUser 에서 제외된다")
    void softDeleteExcluded() {
        User user = persistUser("u1");
        RecurringTransaction keep = em.persist(newRecurring(user, null, "유지", LocalDate.of(2026, 6, 10), null, null));
        RecurringTransaction removed = em.persist(newRecurring(user, null, "삭제", LocalDate.of(2026, 6, 11), null, null));
        em.flush();

        repository.delete(removed); // deleteRecurring() → isDeleted=Y
        em.flush();
        em.clear();

        assertThat(repository.findById(removed.getRowId())).isEmpty();
        assertThat(repository.findByUser(user.getRowId()))
                .extracting(RecurringTransaction::getDescription)
                .containsExactly("유지");
        assertThat(repository.findById(keep.getRowId())).isPresent();
    }

    @Test
    @DisplayName("existsByCategory — 활성 반복거래가 참조하면 true, 없거나 삭제만 있으면 false")
    void existsByCategory() {
        User user = persistUser("u1");
        ExpenseCategory used = persistCategory(user, "구독");
        ExpenseCategory onlyDeleted = persistCategory(user, "통신");
        ExpenseCategory unused = persistCategory(user, "보험");
        em.persist(newRecurring(user, used, "넷플릭스", LocalDate.of(2026, 6, 10), null, null));
        RecurringTransaction deleted =
                em.persist(newRecurring(user, onlyDeleted, "옛통신", LocalDate.of(2026, 6, 10), null, null));
        deleted.deleteRecurring();
        em.flush();
        em.clear();

        assertThat(repository.existsByCategory(used.getRowId())).isTrue();
        assertThat(repository.existsByCategory(onlyDeleted.getRowId())).isFalse();
        assertThat(repository.existsByCategory(unused.getRowId())).isFalse();
    }

    @Test
    @DisplayName("findDueTransactions — 활성·미삭제·실행일도래·기한내·최대횟수 미달 조건을 모두 만족한 건만 반환한다")
    void findDueTransactionsGuards() {
        User user = persistUser("u1");
        LocalDate date = LocalDate.of(2026, 6, 30);

        // 포함: 실행일 도래(<=date), 활성, 기한/최대횟수 없음
        em.persist(newRecurring(user, null, "due", date, null, null));
        em.persist(newRecurring(user, null, "dueEarlier", LocalDate.of(2026, 6, 1), null, null));

        // 제외: 실행일 미도래(nextExecutionDate > date)
        em.persist(newRecurring(user, null, "future", LocalDate.of(2026, 7, 1), null, null));

        // 제외: 비활성(isActive=N)
        RecurringTransaction inactive =
                em.persist(newRecurring(user, null, "inactive", LocalDate.of(2026, 6, 20), null, null));
        inactive.toggleActive();

        // 제외: soft-delete
        RecurringTransaction deleted =
                em.persist(newRecurring(user, null, "deleted", LocalDate.of(2026, 6, 20), null, null));
        deleted.deleteRecurring();

        // 제외: 다음 회차가 종료일 뒤(endDate < next)
        em.persist(newRecurring(user, null, "ended", date, LocalDate.of(2026, 6, 29), null));
        // 포함: 종료일 전에 밀린 회차(next <= endDate < date) — 늦게 돌아도 그 회차는 기록한다(QA 30 4)
        em.persist(newRecurring(user, null, "missedBeforeEnd", LocalDate.of(2026, 6, 20), LocalDate.of(2026, 6, 29), null));
        // 포함: 기한 경계(endDate == date)
        em.persist(newRecurring(user, null, "endsToday", LocalDate.of(2026, 6, 20), date, null));

        // 제외: 최대횟수 도달(executedCount >= maxOccurrences) — 활성으로 되돌려 최대횟수 가드만 격리 검증
        RecurringTransaction maxReached =
                em.persist(newRecurring(user, null, "maxReached", LocalDate.of(2026, 6, 20), null, 2));
        maxReached.markExecuted(LocalDateTime.now(), LocalDate.of(2026, 6, 20)); // count 1
        maxReached.markExecuted(LocalDateTime.now(), LocalDate.of(2026, 6, 20)); // count 2 → isActive=N
        maxReached.toggleActive();                                              // 다시 활성화(count 2 유지)

        // 포함: 최대횟수 미달
        em.persist(newRecurring(user, null, "maxNotReached", LocalDate.of(2026, 6, 20), null, 5));

        em.flush();
        em.clear();

        List<RecurringTransaction> result = repository.findDueTransactions(date);

        assertThat(result).extracting(RecurringTransaction::getDescription)
                .containsExactlyInAnyOrder("due", "dueEarlier", "endsToday", "maxNotReached", "missedBeforeEnd");
    }

    // ── 계좌를 지우기 전 — 그 계좌를 쓰는 켜 둔 반복 ─────────────────────────────────

    private Asset persistAsset(User user, String name) {
        return em.persist(Asset.createAsset(user, name, AssetType.BANK_ACCOUNT, 0L, "KRW", null,
            null, null, null, 0, YNType.Y, null, null, null, null));
    }

    private RecurringTransaction using(User user, ExpenseCategory cat, Asset from, Asset to, String desc) {
        return RecurringTransaction.createRecurring(
                user, to == null ? cat : null, from, to, null, null, null,
                to == null ? TxKind.EXPENSE : TxKind.TRANSFER, 10_000L, desc, null, null,
                RecurringFrequency.MONTHLY, 1, null, 1,
                null,
                LocalDate.of(2026, 1, 1), null, null,
                LocalDate.of(2026, 10, 1), true, true);
    }

    /** 보내는(결제) · 받는 계좌 둘 다 잡고, 멈춘 · 지운 · 남의 · 다른 계좌 반복은 뺀다. */
    private record Fixture(User user, Asset bank, User other, Asset otherBank) { }

    private Fixture usingFixture() {
        User user = persistUser("u1");
        User other = persistUser("u2");
        ExpenseCategory cat = persistCategory(user, "통신");
        Asset bank = persistAsset(user, "급여통장");
        Asset savings = persistAsset(user, "적금");
        Asset spare = persistAsset(user, "생활비통장");
        Asset otherBank = persistAsset(other, "남의통장");
        em.persist(using(user, cat, bank, null, "통신비"));          // 결제 계좌
        em.persist(using(user, null, bank, savings, "적금 넣기"));    // 보내는 계좌
        em.persist(using(user, null, spare, bank, "용돈 받기"));      // 받는 계좌
        RecurringTransaction paused = em.persist(using(user, cat, bank, null, "멈춘 것"));
        paused.toggleActive();
        RecurringTransaction deleted = em.persist(using(user, cat, bank, null, "지운 것"));
        deleted.deleteRecurring();
        em.persist(using(user, cat, spare, null, "다른 계좌"));
        em.persist(using(other, null, otherBank, null, "남의 것"));
        em.flush();
        em.clear();
        return new Fixture(user, bank, other, otherBank);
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
    @DisplayName("findActiveByAsset — 보내는(결제) · 받는 계좌로 쓰는 켜 둔 반복만, 멈춘 · 지운 · 다른 계좌 · 남의 것은 뺀다")
    void findActiveByAssetScopes() {
        Fixture f = usingFixture();

        assertThat(repository.findActiveByAsset(f.user().getRowId(), f.bank().getRowId()))
                .extracting(RecurringTransaction::getDescription)
                .containsExactlyInAnyOrder("통신비", "적금 넣기", "용돈 받기");
        // 남의 계좌 번호로는 아무것도 못 읽는다
        assertThat(repository.findActiveByAsset(f.user().getRowId(), f.otherBank().getRowId())).isEmpty();
        assertThat(repository.existsActiveByAsset(f.user().getRowId(), f.bank().getRowId())).isTrue();
        assertThat(repository.existsActiveByAsset(f.user().getRowId(), f.otherBank().getRowId())).isFalse();
    }

    @Test
    @DisplayName("findActiveByAsset — 응답에 쓰는 카테고리 · 두 계좌를 함께 읽어 건수와 상관없이 쿼리 하나다")
    void findActiveByAssetIsOneQuery() {
        Fixture f = usingFixture();

        long statements = statementsOf(() -> repository.findActiveByAsset(f.user().getRowId(), f.bank().getRowId())
                .forEach(RecurringTransactionServiceDto.RecurringInfo::from));

        assertThat(statements).isEqualTo(1);
    }

    @Test
    @DisplayName("findByUser — 목록 응답(이름 · 지움 여부)을 만들어도 쿼리 하나다")
    void findByUserIsOneQuery() {
        Fixture f = usingFixture();

        long statements = statementsOf(() -> repository.findByUser(f.user().getRowId())
                .forEach(RecurringTransactionServiceDto.RecurringInfo::from));

        assertThat(statements).isEqualTo(1);
    }

    @Test
    @DisplayName("deactivateByAsset — 그 계좌를 쓰는 켜 둔 반복만 한 번에 멈추고, 다른 반복은 그대로 둔다")
    void deactivateByAsset() {
        Fixture f = usingFixture();

        long[] stopped = new long[1];
        long statements = statementsOf(() ->
                stopped[0] = repository.deactivateByAsset(f.user().getRowId(), f.bank().getRowId()));
        em.clear();

        assertThat(stopped[0]).isEqualTo(3);
        assertThat(statements).isEqualTo(1);
        assertThat(repository.findActiveByAsset(f.user().getRowId(), f.bank().getRowId())).isEmpty();
        assertThat(repository.findByUser(f.user().getRowId()))
                .filteredOn(r -> r.getIsActive() == YNType.Y)
                .extracting(RecurringTransaction::getDescription)
                .containsExactly("다른 계좌");
        assertThat(repository.findByUser(f.other().getRowId()))
                .extracting(RecurringTransaction::getIsActive)
                .containsExactly(YNType.Y);
    }

    @Test
    @DisplayName("RecurringInfo — 지운 계좌는 이름을 그대로 싣고 지움 여부를 계좌별로 싣는다")
    void infoCarriesDeletedFlags() {
        User user = persistUser("u1");
        Asset from = persistAsset(user, "급여통장");
        Asset to = persistAsset(user, "적금");
        em.persist(using(user, null, from, to, "적금 넣기"));
        to.deleteAsset();
        em.flush();
        em.clear();

        RecurringTransactionServiceDto.RecurringInfo info =
                RecurringTransactionServiceDto.RecurringInfo.from(repository.findByUser(user.getRowId()).get(0));

        assertThat(info.assetDeleted()).isFalse();
        assertThat(info.toAssetDeleted()).isTrue();
        assertThat(info.toAssetName()).isEqualTo("적금");
    }
}
