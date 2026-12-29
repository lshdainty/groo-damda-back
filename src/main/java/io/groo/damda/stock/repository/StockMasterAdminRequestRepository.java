package io.groo.damda.stock.repository;

import io.groo.damda.stock.domain.StockMasterAdminRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 종목 마스터 관리자 요청 — 카드 수집기가 넣고, 백엔드는 집어서 처리 결과만 고친다. */
public interface StockMasterAdminRequestRepository {

    /** PENDING 요청 아이디 — 오래된 순(만든 시각 → 아이디). */
    List<Long> findPendingIds();

    /**
     * PENDING → PROCESSING 으로 원자적으로 가져간다({@code ... WHERE row_id = ? AND status = 'PENDING'}).
     *
     * @return 가져갔으면 true. 다른 서버가 먼저 가져갔거나 이미 처리됐으면 false
     */
    boolean claim(Long rowId, LocalDateTime now);

    /** PROCESSING → PENDING 으로 되돌린다(동기화 중이라 승인을 못 함 — 다음 주기에 다시). */
    boolean release(Long rowId, LocalDateTime now);

    Optional<StockMasterAdminRequest> findById(Long rowId);

    /** PROCESSING 인 채로 {@code cutoff} [UTC] 보다 먼저 집힌 요청 — 처리 중 멈춘 것이다. */
    List<StockMasterAdminRequest> findProcessingPickedBefore(LocalDateTime cutoff);
}
