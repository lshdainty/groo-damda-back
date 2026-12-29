package io.groo.damda.stock.repository;

import com.querydsl.jpa.impl.JPAQueryFactory;
import io.groo.core.type.YNType;
import io.groo.damda.stock.domain.QStockMasterAdminRequest;
import io.groo.damda.stock.domain.StockMasterAdminRequest;
import io.groo.damda.stock.type.StockMasterAdminRequestStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
@Primary
@RequiredArgsConstructor
public class StockMasterAdminRequestQueryDslRepository implements StockMasterAdminRequestRepository {

    /** 일괄 UPDATE 는 감사 리스너를 안 거치므로 수정자를 직접 적는다(로그인 없는 쓰기 = system). */
    static final String SYSTEM = "system";

    private final JPAQueryFactory queryFactory;
    private final EntityManager entityManager;
    private static final QStockMasterAdminRequest request = QStockMasterAdminRequest.stockMasterAdminRequest;

    @Override
    public List<Long> findPendingIds() {
        return queryFactory.select(request.rowId)
            .from(request)
            .where(request.status.eq(StockMasterAdminRequestStatus.PENDING), request.isDeleted.eq(YNType.N))
            .orderBy(request.createAt.asc(), request.rowId.asc())
            .fetch();
    }

    @Override
    public boolean claim(Long rowId, LocalDateTime now) {
        return move(rowId, StockMasterAdminRequestStatus.PENDING, StockMasterAdminRequestStatus.PROCESSING, now, now);
    }

    @Override
    public boolean release(Long rowId, LocalDateTime now) {
        return move(rowId, StockMasterAdminRequestStatus.PROCESSING, StockMasterAdminRequestStatus.PENDING, null, now);
    }

    private boolean move(Long rowId, StockMasterAdminRequestStatus from, StockMasterAdminRequestStatus to,
                         LocalDateTime pickedAt, LocalDateTime now) {
        int updated = entityManager.createQuery("update StockMasterAdminRequest r set r.status = :to,"
                + " r.pickedAt = :pickedAt, r.modifyAt = :now, r.modifyBy = :by"
                + " where r.rowId = :id and r.status = :from")
            .setParameter("to", to)
            .setParameter("pickedAt", pickedAt)
            .setParameter("now", now)
            .setParameter("by", SYSTEM)
            .setParameter("id", rowId)
            .setParameter("from", from)
            .executeUpdate();
        return updated == 1;
    }

    @Override
    public Optional<StockMasterAdminRequest> findById(Long rowId) {
        return Optional.ofNullable(queryFactory.selectFrom(request).where(request.rowId.eq(rowId)).fetchOne());
    }

    @Override
    public List<StockMasterAdminRequest> findProcessingPickedBefore(LocalDateTime cutoff) {
        return queryFactory.selectFrom(request)
            .where(request.status.eq(StockMasterAdminRequestStatus.PROCESSING),
                request.pickedAt.lt(cutoff),
                request.isDeleted.eq(YNType.N))
            .fetch();
    }
}
