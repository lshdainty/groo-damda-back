package io.groo.damda.dutchpay.domain;

import io.groo.core.type.YNType;
import io.groo.damda.dutchpay.type.SplitMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 총액 따라 바꾸기 — 거래 금액을 고친 뒤 [바꾸기]. 몫은 지금 저장된 몫의 비율대로 다시 나누고 남는 원은 결제자에게 간다.
 */
class DutchPayRetotalTest {

    private DutchPay dutchPay(SplitMethod method, long total) {
        return DutchPay.createDutchPay(null, null, "저녁", null, total, "KRW", method, LocalDate.of(2026, 12, 1));
    }

    private DutchPayParticipant add(DutchPay dp, String name, long amount, boolean payer) {
        DutchPayParticipant p = DutchPayParticipant.create(dp, null, name, amount, payer);
        dp.addParticipant(p);
        return p;
    }

    @Test
    @DisplayName("N분의 1 · 나도 포함 — 모두 새 총액 ÷ 인원, 남는 원은 결제자")
    void equalIncludingPayer() {
        DutchPay dp = dutchPay(SplitMethod.EQUAL, 30_001L);
        DutchPayParticipant me = add(dp, "나", 10_001L, true);
        DutchPayParticipant a = add(dp, "A", 10_000L, false);
        DutchPayParticipant b = add(dp, "B", 10_000L, false);

        dp.retotal(45_002L);

        assertThat(dp.getTotalAmount()).isEqualTo(45_002L);
        assertThat(a.getAmount()).isEqualTo(15_000L);
        assertThat(b.getAmount()).isEqualTo(15_000L);
        assertThat(me.getAmount()).isEqualTo(15_002L);
    }

    @Test
    @DisplayName("N분의 1 · 나 빼고 — 결제자는 인원에 들지 않고 남는 원만 갖는다")
    void equalExcludingPayer() {
        DutchPay dp = dutchPay(SplitMethod.EQUAL, 30_001L);
        DutchPayParticipant me = add(dp, "나", 1L, true);
        DutchPayParticipant a = add(dp, "A", 15_000L, false);
        DutchPayParticipant b = add(dp, "B", 15_000L, false);

        dp.retotal(40_001L);

        assertThat(a.getAmount()).isEqualTo(20_000L);
        assertThat(b.getAmount()).isEqualTo(20_000L);
        assertThat(me.getAmount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("개별 금액 — 갚을 사람은 몫의 비율대로(내림), 남는 원은 결제자. 낸 표시는 그대로")
    void customKeepsRatioAndPaidMark() {
        DutchPay dp = dutchPay(SplitMethod.CUSTOM, 50_000L);
        DutchPayParticipant me = add(dp, "나", 20_000L, true);
        DutchPayParticipant a = add(dp, "A", 20_000L, false);
        DutchPayParticipant b = add(dp, "B", 10_000L, false);
        a.markPaid();

        dp.retotal(60_001L);

        assertThat(a.getAmount()).isEqualTo(24_000L);
        assertThat(b.getAmount()).isEqualTo(12_000L);
        assertThat(me.getAmount()).isEqualTo(24_001L);
        assertThat(a.getIsPaid()).isEqualTo(YNType.Y);
        assertThat(me.getAmount() + a.getAmount() + b.getAmount()).isEqualTo(60_001L);
    }

    @Test
    @DisplayName("음수 총액도 막지 않는다 — 몫과 남는 원이 총액과 같은 부호로 나뉜다")
    void negativeTotal() {
        DutchPay dp = dutchPay(SplitMethod.RATIO, 30_000L);
        DutchPayParticipant me = add(dp, "나", 10_000L, true);
        DutchPayParticipant a = add(dp, "A", 20_000L, false);

        dp.retotal(-10_001L);

        assertThat(a.getAmount()).isEqualTo(-6_667L);
        assertThat(me.getAmount()).isEqualTo(-3_334L);
    }

    @Test
    @DisplayName("지운 참가자는 셈에 들지 않는다")
    void ignoresDeletedParticipants() {
        DutchPay dp = dutchPay(SplitMethod.CUSTOM, 20_000L);
        DutchPayParticipant me = add(dp, "나", 10_000L, true);
        DutchPayParticipant a = add(dp, "A", 10_000L, false);
        DutchPayParticipant gone = add(dp, "C", 99_999L, false);
        gone.deleteParticipant();

        dp.retotal(30_000L);

        assertThat(a.getAmount()).isEqualTo(15_000L);
        assertThat(me.getAmount()).isEqualTo(15_000L);
        assertThat(gone.getAmount()).isEqualTo(99_999L);
    }
}
