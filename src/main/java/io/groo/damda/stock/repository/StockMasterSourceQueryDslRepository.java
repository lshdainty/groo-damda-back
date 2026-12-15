package io.groo.damda.stock.repository;

import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;
import io.groo.core.type.YNType;
import io.groo.damda.stock.domain.QStockMasterSource;
import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.SourceMatchStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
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
    public List<SyncState> findSyncStates(MasterFile file) {
        List<Tuple> rows = queryFactory
            .select(source.rowId, source.sourceMarket, source.sourceSymbol, source.matchSymbol, source.payloadHash,
                source.stockMasterRowId, source.matchStatus, source.isActive, source.isDeleted)
            .from(source)
            .where(source.masterFile.eq(file))
            .fetch();
        List<SyncState> result = new ArrayList<>(rows.size());
        for (Tuple row : rows) {
            result.add(new SyncState(row.get(source.rowId), row.get(source.sourceMarket), row.get(source.sourceSymbol),
                row.get(source.matchSymbol), row.get(source.payloadHash), row.get(source.stockMasterRowId),
                row.get(source.matchStatus), row.get(source.isActive) == YNType.Y,
                row.get(source.isDeleted) == YNType.Y));
        }
        return result;
    }

    @Override
    public List<StockMasterSource> findAllByRowIdIn(Collection<Long> rowIds) {
        if (rowIds == null || rowIds.isEmpty()) {
            return List.of();
        }
        return queryFactory.selectFrom(source)
            .where(source.rowId.in(rowIds))
            .fetch();
    }

    @Override
    public void flushAndDetach(Collection<StockMasterSource> rows) {
        entityManager.flush();
        // clear() 는 쓰지 않는다 — 바깥 트랜잭션이 들고 있는 다른 엔티티까지 떼어낸다.
        for (StockMasterSource row : rows) {
            entityManager.detach(row);
        }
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
    public List<SourceRow> findActiveRows(MasterFile file, Long afterRowId, int limit) {
        BooleanBuilder where = new BooleanBuilder()
            .and(source.masterFile.eq(file))
            .and(source.isActive.eq(YNType.Y))
            .and(source.isDeleted.eq(YNType.N));
        if (afterRowId != null) {
            where.and(source.rowId.gt(afterRowId));
        }
        List<Tuple> rows = queryFactory
            .select(source.rowId, source.masterFile, source.sourceMarket, source.matchSymbol, source.standardCode,
                source.nameKr, source.nameEn, source.sourceType, source.currency, source.payload,
                source.stockMasterRowId, source.matchStatus)
            .from(source)
            .where(where)
            .orderBy(source.rowId.asc())
            .limit(limit)
            .fetch();
        List<SourceRow> result = new ArrayList<>(rows.size());
        for (Tuple row : rows) {
            result.add(new SourceRow(row.get(source.rowId), row.get(source.masterFile), row.get(source.sourceMarket),
                row.get(source.matchSymbol), row.get(source.standardCode), row.get(source.nameKr),
                row.get(source.nameEn), row.get(source.sourceType), row.get(source.currency), row.get(source.payload),
                row.get(source.stockMasterRowId), row.get(source.matchStatus)));
        }
        return result;
    }

    @Override
    public long updateMatch(Collection<Long> rowIds, Long stockMasterRowId, SourceMatchStatus status) {
        if (rowIds == null || rowIds.isEmpty()) {
            return 0L;
        }
        // 자동 flush 를 끈다(COMMIT). 기본(AUTO)이면 문장마다 영속성 컨텍스트의 종목 마스터 수만 행을 dirty check 해
        // 첫 파생(대상 수만 건 × 문장 수만 개)이 사실상 끝나지 않는다. 이 문장은 종목 마스터 엔티티를 읽지도 바꾸지도 않고,
        // 새로 만든 종목 행은 IDENTITY 라 persist 때 이미 INSERT 되어 FK 도 맞는다.
        return entityManager.createQuery("update StockMasterSource s set s.stockMasterRowId = :target, s.matchStatus = :status"
                + " where s.rowId in :ids")
            .setFlushMode(FlushModeType.COMMIT)
            .setParameter("target", stockMasterRowId)
            .setParameter("status", status)
            .setParameter("ids", rowIds)
            .executeUpdate();
    }

    @Override
    public StockMasterSource save(StockMasterSource entity) {
        entityManager.persist(entity);
        return entity;
    }
}
