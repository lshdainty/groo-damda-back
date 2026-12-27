package io.groo.damda.stock.repository;

import com.querydsl.jpa.impl.JPAQueryFactory;
import io.groo.core.type.YNType;
import io.groo.damda.stock.domain.QStockMasterSyncRun;
import io.groo.damda.stock.domain.StockMasterSyncFileResult;
import io.groo.damda.stock.domain.StockMasterSyncMarketResult;
import io.groo.damda.stock.domain.StockMasterSyncRun;
import io.groo.damda.stock.type.StockMasterSyncRunStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
@Primary
@RequiredArgsConstructor
public class StockMasterSyncRunQueryDslRepository implements StockMasterSyncRunRepository {
    private final JPAQueryFactory queryFactory;
    private final EntityManager entityManager;
    private static final QStockMasterSyncRun run = QStockMasterSyncRun.stockMasterSyncRun;

    @Override
    public StockMasterSyncRun insert(StockMasterSyncRun entity) {
        entityManager.persist(entity);
        entityManager.flush();
        return entity;
    }

    @Override
    public Optional<StockMasterSyncRun> findById(Long rowId) {
        return Optional.ofNullable(entityManager.find(StockMasterSyncRun.class, rowId));
    }

    @Override
    public List<StockMasterSyncRun> findRunningStartedBefore(LocalDateTime cutoff) {
        return queryFactory.selectFrom(run)
            .where(run.status.eq(StockMasterSyncRunStatus.RUNNING),
                run.startedAt.lt(cutoff),
                run.isDeleted.eq(YNType.N))
            .fetch();
    }

    @Override
    public void saveFileResults(Collection<StockMasterSyncFileResult> rows) {
        rows.forEach(entityManager::persist);
    }

    @Override
    public void saveMarketResults(Collection<StockMasterSyncMarketResult> rows) {
        rows.forEach(entityManager::persist);
    }
}
