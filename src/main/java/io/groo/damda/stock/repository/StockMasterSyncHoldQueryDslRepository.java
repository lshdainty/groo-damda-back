package io.groo.damda.stock.repository;

import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.QAssetHolding;
import io.groo.damda.stock.domain.QStockMasterSyncHold;
import io.groo.damda.stock.domain.StockMasterSyncHold;
import io.groo.damda.stock.domain.StockMasterSyncHoldItem;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncHoldStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
@Primary
@RequiredArgsConstructor
public class StockMasterSyncHoldQueryDslRepository implements StockMasterSyncHoldRepository {

    /** 보유 행 수를 셀 때 IN 목록 하나에 담는 심볼 수. */
    static final int COUNT_CHUNK = 1000;

    private final JPAQueryFactory queryFactory;
    private final EntityManager entityManager;
    private static final QStockMasterSyncHold hold = QStockMasterSyncHold.stockMasterSyncHold;
    private static final QAssetHolding holding = QAssetHolding.assetHolding;

    @Override
    public StockMasterSyncHold insert(StockMasterSyncHold entity) {
        entityManager.persist(entity);
        entityManager.flush();
        return entity;
    }

    @Override
    public void saveItems(Collection<StockMasterSyncHoldItem> items) {
        items.forEach(entityManager::persist);
    }

    @Override
    public Optional<StockMasterSyncHold> findById(Long rowId) {
        return Optional.ofNullable(entityManager.find(StockMasterSyncHold.class, rowId));
    }

    @Override
    public Optional<StockMasterSyncHold> findOpenByMarket(StockMarket market) {
        return Optional.ofNullable(queryFactory.selectFrom(hold)
            .where(hold.marketCode.eq(market),
                hold.status.eq(StockMasterSyncHoldStatus.OPEN),
                hold.isDeleted.eq(YNType.N))
            .orderBy(hold.rowId.desc())
            .fetchFirst());
    }

    @Override
    public void flush() {
        entityManager.flush();
    }

    @Override
    public Map<String, Long> countActiveHoldings(StockMarket market, Collection<String> symbols) {
        Map<String, Long> counts = new HashMap<>();
        List<String> all = new ArrayList<>(symbols);
        for (int from = 0; from < all.size(); from += COUNT_CHUNK) {
            List<String> chunk = all.subList(from, Math.min(all.size(), from + COUNT_CHUNK));
            List<Tuple> rows = queryFactory.select(holding.symbol, holding.count())
                .from(holding)
                .where(holding.marketCode.eq(market.name()),
                    holding.symbol.in(chunk),
                    holding.isDeleted.eq(YNType.N))
                .groupBy(holding.symbol)
                .fetch();
            for (Tuple row : rows) {
                counts.merge(row.get(holding.symbol), row.get(holding.count()), Long::sum);
            }
        }
        return counts;
    }
}
