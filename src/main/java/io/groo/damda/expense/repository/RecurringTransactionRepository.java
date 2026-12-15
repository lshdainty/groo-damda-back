package io.groo.damda.expense.repository;

import io.groo.damda.expense.domain.RecurringTransaction;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RecurringTransactionRepository {
    Optional<RecurringTransaction> findById(Long rowId);
    List<RecurringTransaction> findByUser(Long userRowId);
    List<RecurringTransaction> findDueTransactions(LocalDate date);
    /** 해당 카테고리를 참조하는 (삭제되지 않은) 반복 거래 존재 여부 — 상위 승격 가드용. */
    boolean existsByCategory(Long categoryRowId);

    /** 해당 카테고리를 쓰는 활성 반복거래 — 일괄 카테고리 이동용. */
    List<RecurringTransaction> findActiveByCategory(Long categoryRowId);
    /**
     * 이 계좌를 보내는 · 받는 · 결제 계좌로 쓰는 <b>켜 둔</b> 반복 — 계좌를 지우기 전 확인 대화상자에 보인다.
     * 카테고리 · 두 계좌를 함께 읽어 건수와 상관없이 쿼리 하나다.
     */
    List<RecurringTransaction> findActiveByAsset(Long userRowId, Long assetRowId);

    /** 이 계좌를 쓰는 켜 둔 반복이 있는가 — "반복도 멈춤" 없이 지우는 요청을 막는다. */
    boolean existsActiveByAsset(Long userRowId, Long assetRowId);

    /**
     * 이 계좌를 쓰는 켜 둔 반복을 한 번에 멈춘다(일시정지 — {@code is_active = N}) → 멈춘 건수.
     * 벌크 UPDATE 라 건수와 상관없이 쿼리 하나다.
     */
    long deactivateByAsset(Long userRowId, Long assetRowId);
    RecurringTransaction save(RecurringTransaction recurring);
    void delete(RecurringTransaction recurring);
}
