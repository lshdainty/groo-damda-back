package io.groo.damda.dutchpay.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import io.groo.damda.dutchpay.type.SplitMethod;
import io.groo.damda.expense.domain.Expense;
import io.groo.damda.user.domain.User;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "dutch_pay")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DutchPay extends AuditingFieldsWithIp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_row_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_expense_row_id")
    private Expense sourceExpense;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "total_amount", nullable = false)
    private Long totalAmount;

    @Column(name = "currency", nullable = false, length = 10)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "split_method", nullable = false, length = 20)
    private SplitMethod splitMethod;

    /** [userClock] 사용자·업무가 정한 벽시계 — 타임존 변환 금지(자정 근처 날짜가 밀린다) */
    @Column(name = "dutch_pay_date", nullable = false)
    private LocalDate dutchPayDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_settled", nullable = false, length = 1)
    private YNType isSettled;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    // 참가자는 soft-delete(is_deleted) 로 관리 — 물리 삭제(orphanRemoval) 대신 플래그 처리.
    // 순서를 등록순(row_id)으로 고정한다 — 정렬이 없으면 DB 반환 순서(수정된 행이 밀리는 등)에
    // 따라 매번 달라지는데, 화면은 첫 참가자를 결제자로 그려서 완료 체크 한 번에 결제자가
    // 다른 사람으로 뒤바뀌고 받을 돈 집계까지 흔들린다.
    @OneToMany(mappedBy = "dutchPay", cascade = CascadeType.ALL)
    @OrderBy("rowId ASC")
    private List<DutchPayParticipant> participants = new ArrayList<>();

    /** 활성(미삭제) 참가자만. 정산/노출/검증의 기준. */
    public List<DutchPayParticipant> getActiveParticipants() {
        return this.participants.stream()
            .filter(p -> p.getIsDeleted() == YNType.N)
            .toList();
    }

    /** 결제한 사람. 저장된 값이라 참가자 순서가 바뀌어도 흔들리지 않는다. */
    public DutchPayParticipant getPayer() {
        return getActiveParticipants().stream()
            .filter(DutchPayParticipant::isPayer)
            .findFirst()
            .orElse(null);
    }

    /**
     * 결제자에게 갚아야 할 사람들 — 받을 돈·정산 완료 판정의 대상.
     *
     * <p><b>결제자가 0명이면 전원이 여기 담긴다.</b> 그 상태에서 {@link #settleAll()} 은 돈을
     * 낸 사람까지 납부 처리하고 {@link #checkSettled()} 는 그 사람의 입금을 기다린다.
     * 새로 들어오는 요청은 결제자를 반드시 한 명 담게 됐지만(QA 2026-09-07 #80, 입구에서
     * 400) <b>이미 저장된 0명짜리 행은 그대로 남아 있어</b> 이 분기가 계속 필요하다 —
     * 마이그레이션이 그 행들을 채우기 전까지 이 동작이 그 행들의 유일한 정의다.
     *
     * <p>그래서 이 분기를 <b>지우지 않는다.</b> 여기서 "결제자가 없으면 전원이 채무자" 를
     * 빼면 0명짜리 행이 조용히 "받을 돈 없음" 으로 바뀌어, 고쳐야 할 데이터가 화면에서
     * 정상으로 보이게 된다 — 마이그레이션이 세어야 할 대상이 사라진다.
     */
    public List<DutchPayParticipant> getDebtors() {
        return getActiveParticipants().stream()
            .filter(p -> !p.isPayer())
            .toList();
    }

    /** 원거래를 고쳐 쓴 새 거래로 옮긴다(D13) — 옛 거래는 지워졌다. */
    public void relinkSourceExpense(Expense expense) {
        this.sourceExpense = expense;
    }

    public static DutchPay createDutchPay(User user, Expense sourceExpense,
                                           String title, String description,
                                           Long totalAmount, String currency,
                                           SplitMethod splitMethod, LocalDate dutchPayDate) {
        DutchPay dutchPay = new DutchPay();
        dutchPay.user = user;
        dutchPay.sourceExpense = sourceExpense;
        dutchPay.title = title;
        dutchPay.description = description;
        dutchPay.totalAmount = totalAmount;
        dutchPay.currency = currency;
        dutchPay.splitMethod = splitMethod;
        dutchPay.dutchPayDate = dutchPayDate;
        dutchPay.isSettled = YNType.N;
        dutchPay.isDeleted = YNType.N;
        return dutchPay;
    }

    public void updateDutchPay(String title, String description, Long totalAmount,
                                String currency, SplitMethod splitMethod, LocalDate dutchPayDate) {
        this.title = title;
        this.description = description;
        this.totalAmount = totalAmount;
        this.currency = currency;
        this.splitMethod = splitMethod;
        this.dutchPayDate = dutchPayDate;
    }

    /**
     * 총액을 바꾸고 몫을 <b>지금 비율대로</b> 다시 나눈다 — 원거래의 금액을 고친 뒤 사용자가 [바꾸기]를 골랐을 때다.
     *
     * <p>비율의 몫 수는 저장돼 있지 않다. 그래서 "지금 비율" 은 <b>지금 저장된 몫</b>이다:
     * <ul>
     *   <li><b>N분의 1</b> — 갚을 사람은 모두 새 총액 ÷ 인원(내림)이고, 남는 원은 결제자에게 간다. 만들 때와 같은 셈이다.
     *       결제자가 인원에 드는지("나도 포함")는 결제자 몫이 갚을 사람 몫 이상인지로 읽는다 — 빠졌으면 결제자 몫은 남는 원뿐이라
     *       인원보다 작다.</li>
     *   <li><b>비율 · 개별 금액</b> — 갚을 사람마다 새 총액 × 내 몫 ÷ 몫의 합(내림)이고, 남는 원은 결제자에게 간다.</li>
     * </ul>
     * 셈은 {@link BigDecimal} 로 한다(총액 × 몫이 long 을 넘을 수 있다). 내림은 0 쪽이라 새 총액이 음수여도 남는 원의 부호가 총액과 같다
     * — 기록용 앱이라 음수를 막지 않는다.
     *
     * <p>낸 표시(is_paid · paid_at)는 그대로 둔다 — 이미 낸 사람의 몫이 바뀐다는 것은 확인창이 미리 말한다.
     * 결제자가 없는 옛 행은 남는 원을 첫 참가자에게 준다(마이그레이션이 결제자를 채우는 규칙과 같다).
     */
    public void retotal(Long newTotal) {
        List<DutchPayParticipant> active = getActiveParticipants();
        if (active.isEmpty()) {
            this.totalAmount = newTotal;
            return;
        }
        DutchPayParticipant payer = getPayer();
        DutchPayParticipant remainderTaker = payer != null ? payer : active.get(0);
        List<DutchPayParticipant> sharers = active.stream()
            .filter(p -> p != remainderTaker)
            .toList();
        BigDecimal next = BigDecimal.valueOf(newTotal);

        if (this.splitMethod == SplitMethod.EQUAL) {
            long smallest = sharers.stream().mapToLong(DutchPayParticipant::getAmount).min().orElse(0L);
            boolean takerCounted = remainderTaker.getAmount() >= smallest;
            int heads = sharers.size() + (takerCounted ? 1 : 0);
            long per = heads == 0 ? 0L
                : next.divide(BigDecimal.valueOf(heads), 0, RoundingMode.DOWN).longValueExact();
            sharers.forEach(p -> p.updateAmount(per));
        } else {
            BigDecimal base = active.stream()
                .map(p -> BigDecimal.valueOf(p.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (base.signum() != 0) {
                for (DutchPayParticipant p : sharers) {
                    p.updateAmount(next.multiply(BigDecimal.valueOf(p.getAmount()))
                        .divide(base, 0, RoundingMode.DOWN)
                        .longValueExact());
                }
            }
        }
        long shared = sharers.stream().mapToLong(DutchPayParticipant::getAmount).sum();
        remainderTaker.updateAmount(newTotal - shared);
        this.totalAmount = newTotal;
    }

    public void deleteDutchPay() {
        this.isDeleted = YNType.Y;
        // 부모 삭제 시 활성 참가자도 함께 soft-delete (cascade)
        getActiveParticipants().forEach(DutchPayParticipant::deleteParticipant);
    }

    /** 전체 정산 — 갚을 사람들만 완료 처리한다. 결제자는 애초에 갚을 게 없다. */
    public void settleAll() {
        this.isSettled = YNType.Y;
        getDebtors().forEach(DutchPayParticipant::markPaid);
    }

    /**
     * 정산 완료 판정 — <b>결제자를 뺀</b> 참여자가 전부 입금했으면 완료.
     *
     * <p>예전엔 결제자까지 is_paid 여야 완료로 봤는데, 결제자는 갚을 게 없어서 그 체크를
     * 누를 UI 자체가 없었다. 전체 정산으로만 빠져나갈 수 있는 상태였다.
     *
     * <p>참여자가 결제자뿐이면(혼자 쓴 기록) 갚을 사람이 없으니 완료로 본다.
     */
    public void checkSettled() {
        boolean allPaid = !getActiveParticipants().isEmpty() && getDebtors().stream()
            .allMatch(p -> p.getIsPaid() == YNType.Y);
        this.isSettled = allPaid ? YNType.Y : YNType.N;
    }

    public void addParticipant(DutchPayParticipant participant) {
        this.participants.add(participant);
    }

    /** 교체 시 기존 활성 참가자를 soft-delete (물리 삭제 대신 플래그). */
    public void clearParticipants() {
        getActiveParticipants().forEach(DutchPayParticipant::deleteParticipant);
    }
}
