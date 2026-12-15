package io.groo.damda.expense.repository;

import com.querydsl.core.types.dsl.BooleanExpression;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.QAsset;
import io.groo.damda.expense.domain.QExpenseCategory;
import io.groo.damda.expense.domain.QRecurringTransaction;
import io.groo.damda.expense.domain.RecurringTransaction;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
@Primary
@RequiredArgsConstructor
public class RecurringTransactionQueryDslRepository implements RecurringTransactionRepository {
    private final JPAQueryFactory queryFactory;
    private final EntityManager entityManager;
    private static final QRecurringTransaction recurring = QRecurringTransaction.recurringTransaction;
    private static final QExpenseCategory category = new QExpenseCategory("recurringCategory");
    private static final QAsset asset = new QAsset("recurringAsset");
    private static final QAsset toAsset = new QAsset("recurringToAsset");

    @Override
    public Optional<RecurringTransaction> findById(Long rowId) {
        return Optional.ofNullable(
            queryFactory.selectFrom(recurring)
                .where(recurring.rowId.eq(rowId), recurring.isDeleted.eq(YNType.N))
                .fetchOne()
        );
    }

    @Override
    public List<RecurringTransaction> findByUser(Long userRowId) {
        // 응답이 카테고리 이름 · 두 계좌의 이름 · 지움 여부를 읽는다 — 함께 읽어 건마다 따로 묻지 않는다.
        return queryFactory.selectFrom(recurring)
            .leftJoin(recurring.category, category).fetchJoin()
            .leftJoin(recurring.asset, asset).fetchJoin()
            .leftJoin(recurring.toAsset, toAsset).fetchJoin()
            .where(
                recurring.user.rowId.eq(userRowId),
                recurring.isDeleted.eq(YNType.N)
            )
            .orderBy(recurring.nextExecutionDate.asc(), recurring.rowId.desc())
            .fetch();
    }

    @Override
    public List<RecurringTransaction> findActiveByCategory(Long categoryRowId) {
        return queryFactory.selectFrom(recurring)
            .where(recurring.category.rowId.eq(categoryRowId), recurring.isDeleted.eq(YNType.N))
            .fetch();
    }

    @Override
    public List<RecurringTransaction> findActiveByAsset(Long userRowId, Long assetRowId) {
        return queryFactory.selectFrom(recurring)
            .leftJoin(recurring.category, category).fetchJoin()
            .leftJoin(recurring.asset, asset).fetchJoin()
            .leftJoin(recurring.toAsset, toAsset).fetchJoin()
            .where(activeUsing(userRowId, assetRowId))
            .orderBy(recurring.nextExecutionDate.asc(), recurring.rowId.desc())
            .fetch();
    }

    @Override
    public boolean existsActiveByAsset(Long userRowId, Long assetRowId) {
        return queryFactory.selectOne()
            .from(recurring)
            .where(activeUsing(userRowId, assetRowId))
            .fetchFirst() != null;
    }

    /**
     * 벌크 UPDATE 라 감사 필드({@code modify_at})를 타지 않는다. 버전은 올린다 — 이 사이 열어 둔 수정 폼이
     * 옛 값으로 덮으면 낙관적 잠금으로 걸린다.
     */
    @Override
    public long deactivateByAsset(Long userRowId, Long assetRowId) {
        return queryFactory.update(recurring)
            .set(recurring.isActive, YNType.N)
            .set(recurring.version, recurring.version.add(1L))
            .where(activeUsing(userRowId, assetRowId))
            .execute();
    }

    /** 이 사용자의 지우지 않은 켜 둔 반복 중 이 계좌를 보내는(결제) · 받는 계좌로 쓰는 것. */
    private static BooleanExpression activeUsing(Long userRowId, Long assetRowId) {
        return recurring.user.rowId.eq(userRowId)
            .and(recurring.isDeleted.eq(YNType.N))
            .and(recurring.isActive.eq(YNType.Y))
            .and(recurring.asset.rowId.eq(assetRowId).or(recurring.toAsset.rowId.eq(assetRowId)));
    }

    @Override
    public boolean existsByCategory(Long categoryRowId) {
        return queryFactory.selectOne()
            .from(recurring)
            .where(
                recurring.category.rowId.eq(categoryRowId),
                recurring.isDeleted.eq(YNType.N)
            )
            .fetchFirst() != null;
    }

    @Override
    public List<RecurringTransaction> findDueTransactions(LocalDate date) {
        return queryFactory.selectFrom(recurring)
            .where(
                recurring.isActive.eq(YNType.Y),
                recurring.isDeleted.eq(YNType.N),
                recurring.nextExecutionDate.loe(date),
                // 종료일은 <b>회차 날짜</b>와 견준다 — 밀린 회차가 종료일 전이면 늦게 돌아도 기록한다.
                recurring.endDate.isNull().or(recurring.endDate.goe(recurring.nextExecutionDate)),
                recurring.maxOccurrences.isNull().or(recurring.executedCount.lt(recurring.maxOccurrences))
            )
            .fetch();
    }

    @Override
    public RecurringTransaction save(RecurringTransaction entity) {
        entityManager.persist(entity);
        return entity;
    }

    @Override
    public void delete(RecurringTransaction entity) {
        entity.deleteRecurring();
    }
}
