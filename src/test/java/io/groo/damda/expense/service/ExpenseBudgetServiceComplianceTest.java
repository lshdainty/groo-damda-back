package io.groo.damda.expense.service;

import io.groo.damda.expense.domain.Expense;
import io.groo.damda.expense.domain.ExpenseBudget;
import io.groo.damda.expense.domain.ExpenseCategory;
import io.groo.damda.expense.repository.ExpenseBudgetRepository;
import io.groo.damda.expense.repository.ExpenseCategoryRepository;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.expense.service.dto.ExpenseBudgetServiceDto;
import io.groo.damda.expense.type.ExpenseType;
import io.groo.damda.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import io.groo.core.time.ServiceClock;
import io.groo.core.time.UserClock;

/**
 * 예산 이행률 집계 로직 회귀 방지 테스트 — 의도된 동작 검증:
 *  - 전체 상한(category=null)이 있으면 그것만 한도로 사용(카테고리 합과 중복집계 금지)
 *  - 전체 상한이 없을 때만 카테고리별 한도 합을 한도로 사용
 *  - 한도 0 이면 이행률 0 (0 나눗셈 방지)
 */
@ExtendWith(MockitoExtension.class)
class ExpenseBudgetServiceComplianceTest {

    @Mock private ExpenseBudgetRepository expenseBudgetRepository;
    @Mock private ExpenseCategoryRepository expenseCategoryRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private UserRepository userRepository;
    // 날짜 판정용 — mock 이면 null 이 흘러 NPE. 실물을 주입하되 사용자 조회는 비어
    // 서비스 기준(Asia/Seoul)으로 폴백한다.
    @Spy private UserClock userClock = new UserClock(rowId -> null, new ServiceClock("Asia/Seoul"));

    @InjectMocks private ExpenseBudgetServiceImpl sut;

    private static final long USER_ID = 1L;

    /**
     * 이번 달 안의 확실한 <b>과거</b> — 1일 00:00.
     *
     * <p>{@code now().minusDays(n)} 을 쓰면 매월 1~n 일에 그 값이 <b>지난 달</b>로 떨어져
     * 이번 달 집계에서 빠진다. 실제로 9월 1일에 이 클래스가 통째로 깨졌다.
     */
    private static LocalDateTime thisMonthPast() {
        return LocalDate.now().withDayOfMonth(1).atStartOfDay();
    }

    /**
     * 이번 달 안의 확실한 <b>미래</b> — 말일 23:59:59.
     *
     * <p>미래 판정은 {@code ExpenseAggregates.countable} 이 시각(LocalDateTime)으로 한다.
     * 말일을 쓰는 이유는 달을 안 벗어나기 위해서다 — 달을 벗어나면 "미래라서 빠졌다" 가 아니라
     * "이번 달이 아니라서 빠졌다" 가 되어 테스트가 의도를 잃는다.
     */
    private static LocalDateTime thisMonthFuture() {
        LocalDate today = LocalDate.now();
        return today.withDayOfMonth(today.lengthOfMonth()).atTime(23, 59, 59);
    }

    private ExpenseBudget overallBudget(long amount) {
        return ExpenseBudget.createBudget(null, null, amount, 2026, 6);
    }

    private ExpenseBudget categoryBudget(long amount) {
        ExpenseCategory cat = ExpenseCategory.createCategory(null, "식비", "tag", "#fff", ExpenseType.EXPENSE, null);
        return ExpenseBudget.createBudget(null, cat, amount, 2026, 6);
    }

    /**
     * 이행률은 이제 거래 날짜로 월을 가른다 — 고정 날짜를 쓰면 대상 월(이번 달)에 안 잡힌다.
     * 이번 달 1일 00:00 이면 항상 이번 달이고 미래도 아니라 집계에 들어간다.
     */
    private Expense expense(ExpenseType type, long amount) {
        return Expense.createExpense(null, null, null, type, amount, null,
                LocalDate.now().withDayOfMonth(1).atStartOfDay(), null, null, null,
            null,
            null,
            null);
    }

    private void givenBudgets(List<ExpenseBudget> budgets) {
        given(expenseBudgetRepository.findByUser(eq(USER_ID), anyInt(), anyInt())).willReturn(budgets);
    }

    private void givenExpenses(List<Expense> expenses) {
        given(expenseRepository.findByDateRange(eq(USER_ID), any(LocalDate.class), any(LocalDate.class), isNull()))
                .willReturn(expenses);
    }

    @Test
    @DisplayName("전체 상한이 있으면 카테고리 합이 아니라 전체 상한을 한도로 쓴다(중복집계 방지)")
    void overallLimitTakesPrecedence() {
        givenBudgets(List.of(overallBudget(100_000L), categoryBudget(50_000L)));
        givenExpenses(List.of(expense(ExpenseType.EXPENSE, 80_000L)));

        List<ExpenseBudgetServiceDto.ComplianceMonth> result = sut.getCompliance(USER_ID, 1);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).totalLimit()).isEqualTo(100_000L); // 150,000 아님
        assertThat(result.get(0).totalSpent()).isEqualTo(80_000L);
    }

    @Test
    @DisplayName("전체 상한이 없으면 카테고리별 한도의 합을 한도로 쓴다")
    void categorySumWhenNoOverall() {
        givenBudgets(List.of(categoryBudget(30_000L), categoryBudget(20_000L)));
        givenExpenses(List.of(expense(ExpenseType.EXPENSE, 25_000L)));

        var result = sut.getCompliance(USER_ID, 1);

        assertThat(result.get(0).totalLimit()).isEqualTo(50_000L);
    }

    @Test
    @DisplayName("수입은 지출 합계에서 제외된다")
    void incomeExcludedFromSpent() {
        givenBudgets(List.of(overallBudget(100_000L)));
        givenExpenses(List.of(
                expense(ExpenseType.EXPENSE, 40_000L),
                expense(ExpenseType.INCOME, 500_000L) // 제외
        ));

        var result = sut.getCompliance(USER_ID, 1);

        assertThat(result.get(0).totalSpent()).isEqualTo(40_000L);
    }

    @Test
    @DisplayName("한도가 0이면 한도 0 · 지출은 그대로 — 화면이 빈 자리로 그린다")
    void zeroLimitGivesZeroPercent() {
        givenBudgets(List.of());
        givenExpenses(List.of(expense(ExpenseType.EXPENSE, 10_000L)));

        var result = sut.getCompliance(USER_ID, 1);

        assertThat(result.get(0).totalLimit()).isEqualTo(0L);
        assertThat(result.get(0).totalSpent()).isEqualTo(10_000L);
    }

    @Test
    @DisplayName("한도 · 지출 — 8,500 / 10,000 그대로 싣는다")
    void compliance85() {
        givenBudgets(List.of(overallBudget(10_000L)));
        givenExpenses(List.of(expense(ExpenseType.EXPENSE, 8_500L)));

        var result = sut.getCompliance(USER_ID, 1);

        assertThat(result.get(0).totalLimit()).isEqualTo(10_000L);
        assertThat(result.get(0).totalSpent()).isEqualTo(8_500L);
    }

    @Test
    @DisplayName("퍼센트는 서버가 만들지 않는다 — 2,173,950 / 3,000,000 을 72.5 로 미리 반올림하면 화면이 73% 로 또 반올림했다(QA 12-25 F9)")
    void complianceCarriesNoRoundedPercent() {
        givenBudgets(List.of(overallBudget(3_000_000L)));
        givenExpenses(List.of(expense(ExpenseType.EXPENSE, 2_173_950L)));

        var month = sut.getCompliance(USER_ID, 1).get(0);

        assertThat(month.totalLimit()).isEqualTo(3_000_000L);
        assertThat(month.totalSpent()).isEqualTo(2_173_950L);
        assertThat(ExpenseBudgetServiceDto.ComplianceMonth.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("year", "month", "totalLimit", "totalSpent");
    }

    private Expense expenseAt(long amount, LocalDateTime when) {
        return Expense.createExpense(null, null, null, ExpenseType.EXPENSE, amount, null,
            when, null, null, null, null, null, null);
    }

    /** 환불로 표시한 지출 — 마크 모델에서는 수입 행이 아니라 원거래에 표식이 찍힌다. */
    private Expense refundedAt(long amount, LocalDateTime when) {
        Expense e = expenseAt(amount, when);
        e.markRefunded(when.plusDays(1));
        return e;
    }

    @Test
    @DisplayName("아직 오지 않은 지출은 이행률에서 뺀다 — 요약 카드와 차트가 어긋나면 안 된다")
    void complianceExcludesFutureSpending() {
        givenBudgets(List.of(overallBudget(500_000L)));
        givenExpenses(List.of(
            expenseAt(100_000L, thisMonthPast()),
            // 반복거래 선생성분 — 요약 카드는 안 세는데 차트만 세면 같은 화면에서 값이 달라진다.
            expenseAt(400_000L, thisMonthFuture())));

        var result = sut.getCompliance(USER_ID, 1);

        assertThat(result.get(0).totalSpent()).isEqualTo(100_000L);
    }

    @Test
    @DisplayName("환불된 지출은 이행률에서도 빠진다")
    void complianceExcludesRefunded() {
        givenBudgets(List.of(overallBudget(500_000L)));
        givenExpenses(List.of(
            expenseAt(100_000L, thisMonthPast()),
            // 환불된 거래는 삭제와 똑같이 빠진다 — 옛 모델은 수입 행으로 30,000 을 깎았다.
            refundedAt(30_000L, thisMonthPast())));

        var result = sut.getCompliance(USER_ID, 1);

        assertThat(result.get(0).totalSpent()).isEqualTo(100_000L);
    }

    /**
     * 카드 이월(D4)은 예산에 안 들어간다 — 카드를 만들 때 적은 "이전 미결제 사용액" 은
     * 앱을 쓰기 전에 이미 쓴 돈이라 그 달의 지출이 아니다. 종전엔 이 화면만 카드 쪽 규칙
     * ({@code countable}) 을 써서, 카드를 등록한 달의 이행률이 수백 % 로 솟았다.
     */
    @Test
    @DisplayName("카드 이월 30만은 예산 이행률에 안 들어간다")
    void cardCarryoverExcluded() {
        givenBudgets(List.of(overallBudget(100_000L)));
        Expense carryover = expense(ExpenseType.EXPENSE, 300_000L);
        carryover.markAutoGenerated(Expense.AUTO_SOURCE_CARD_CARRYOVER);
        givenExpenses(List.of(expense(ExpenseType.EXPENSE, 40_000L), carryover));

        var result = sut.getCompliance(USER_ID, 1);

        assertThat(result.get(0).totalSpent()).isEqualTo(40_000L);
    }
}
