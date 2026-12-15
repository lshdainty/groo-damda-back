package io.groo.damda.stock.repository;

import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;
import io.groo.core.type.YNType;
import io.groo.damda.stock.domain.QStockMasterSource;
import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.type.MasterFile;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Repository
@Primary
@RequiredArgsConstructor
public class StockMasterSourceQueryDslRepository implements StockMasterSourceRepository {
    private final JPAQueryFactory queryFactory;
    private final EntityManager entityManager;
    private static final QStockMasterSource source = QStockMasterSource.stockMasterSource;

    @Override
    public List<StockMasterSource> findAllByMasterFile(MasterFile file) {
        return queryFactory.selectFrom(source)
            .where(source.masterFile.eq(file))
            .fetch();
    }

    @Override
    public long countAll() {
        Long total = queryFactory.select(source.count()).from(source).fetchOne();
        return total == null ? 0L : total;
    }

    @Override
    public long markSeen(MasterFile file, LocalDate today) {
        // 엔티티가 고친 행(비활성화 포함)을 먼저 내려 보내야 아래 조건이 오늘 상태를 본다.
        entityManager.flush();
        return queryFactory.update(source)
            .set(source.lastSeenDate, today)
            .where(source.masterFile.eq(file),
                source.isActive.eq(YNType.Y),
                source.isDeleted.eq(YNType.N),
                source.lastSeenDate.lt(today))
            .execute();
    }

    @Override
    public List<StatusCount> countByStatus() {
        List<Tuple> rows = queryFactory
            .select(source.source, source.matchStatus, source.isActive, source.count())
            .from(source)
            .where(source.isDeleted.eq(YNType.N))
            .groupBy(source.source, source.matchStatus, source.isActive)
            .fetch();
        List<StatusCount> counts = new ArrayList<>(rows.size());
        for (Tuple row : rows) {
            Long count = row.get(source.count());
            counts.add(new StatusCount(row.get(source.source), row.get(source.matchStatus),
                row.get(source.isActive) == YNType.Y, count == null ? 0L : count));
        }
        return counts;
    }

    @Override
    public List<String> findActiveMatchSymbols(Collection<MasterFile> files, Collection<String> sourceMarkets) {
        BooleanBuilder where = new BooleanBuilder()
            .and(source.masterFile.in(files))
            .and(source.isActive.eq(YNType.Y))
            .and(source.isDeleted.eq(YNType.N));
        if (sourceMarkets != null) {
            where.and(source.sourceMarket.in(sourceMarkets));
        }
        return queryFactory.select(source.matchSymbol).from(source).where(where).fetch();
    }

    @Override
    public StockMasterSource save(StockMasterSource entity) {
        entityManager.persist(entity);
        return entity;
    }
}
