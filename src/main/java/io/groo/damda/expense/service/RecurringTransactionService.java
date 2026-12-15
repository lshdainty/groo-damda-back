package io.groo.damda.expense.service;

import io.groo.damda.expense.service.dto.RecurringTransactionServiceDto;

import java.util.List;

public interface RecurringTransactionService {
    RecurringTransactionServiceDto.RecurringInfo createRecurring(RecurringTransactionServiceDto.CreateCommand command);
    List<RecurringTransactionServiceDto.RecurringInfo> getRecurrings(Long userRowId);
    List<RecurringTransactionServiceDto.RecurringInfo> getRecurrings(Long userRowId, boolean upcomingOnly, Integer limit);
    RecurringTransactionServiceDto.RecurringInfo updateRecurring(Long recurringId, Long userRowId, RecurringTransactionServiceDto.UpdateCommand command);
    /**
     * 이 계좌를 보내는 · 받는 · 결제 계좌로 쓰는 켜 둔 반복 — 계좌를 지우기 전 "반복도 멈출까요" 에 보인다.
     * 남의 계좌면 403, 없거나 지운 계좌면 404.
     */
    List<RecurringTransactionServiceDto.RecurringInfo> getActiveRecurringsUsingAsset(Long userRowId, Long assetRowId);
    void deleteRecurring(Long recurringId, Long userRowId);
    RecurringTransactionServiceDto.RecurringInfo toggleActive(Long recurringId, Long userRowId);
    void executeDueTransactions();
}
