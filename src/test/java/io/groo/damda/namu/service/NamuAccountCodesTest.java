package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.securities.type.SecuritiesOrderStatus;
import io.groo.damda.securities.type.SecuritiesTransactionKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 나무 계좌 계열의 표 — 거래유형(적요명) · 주문 상태(수량) · 주문 ID · 불투명 커서. */
class NamuAccountCodesTest {

    @Test
    @DisplayName("적요명 → 거래 종류 — 순서가 뜻이다(주식배당입고는 입고, 배당금입금은 배당, 배당소득세는 세금) · 취소 · 모르는 값은 OTHER")
    void transactionKinds() {
        assertThat(NamuTransactionKinds.of("주식매수")).isEqualTo(SecuritiesTransactionKind.BUY);
        assertThat(NamuTransactionKinds.of("주식 매도")).isEqualTo(SecuritiesTransactionKind.SELL);
        assertThat(NamuTransactionKinds.of("매수취소")).isEqualTo(SecuritiesTransactionKind.OTHER);
        assertThat(NamuTransactionKinds.of("주식배당입고")).isEqualTo(SecuritiesTransactionKind.TRANSFER_IN);
        assertThat(NamuTransactionKinds.of("타사대체출고")).isEqualTo(SecuritiesTransactionKind.TRANSFER_OUT);
        assertThat(NamuTransactionKinds.of("배당금입금")).isEqualTo(SecuritiesTransactionKind.DIVIDEND);
        assertThat(NamuTransactionKinds.of("예탁금이용료")).isEqualTo(SecuritiesTransactionKind.INTEREST);
        assertThat(NamuTransactionKinds.of("배당소득세")).isEqualTo(SecuritiesTransactionKind.TAX);
        assertThat(NamuTransactionKinds.of("양도세출금")).isEqualTo(SecuritiesTransactionKind.TAX);
        assertThat(NamuTransactionKinds.of("외화보관수수료")).isEqualTo(SecuritiesTransactionKind.FEE);
        assertThat(NamuTransactionKinds.of("환전입금")).isEqualTo(SecuritiesTransactionKind.FX_IN);
        assertThat(NamuTransactionKinds.of("환전출금")).isEqualTo(SecuritiesTransactionKind.FX_OUT);
        assertThat(NamuTransactionKinds.of("환전")).isEqualTo(SecuritiesTransactionKind.OTHER);
        assertThat(NamuTransactionKinds.of("이체입금")).isEqualTo(SecuritiesTransactionKind.DEPOSIT);
        assertThat(NamuTransactionKinds.of("이체출금")).isEqualTo(SecuritiesTransactionKind.WITHDRAWAL);
        assertThat(NamuTransactionKinds.of("무엇")).isEqualTo(SecuritiesTransactionKind.OTHER);
        assertThat(NamuTransactionKinds.of(null)).isEqualTo(SecuritiesTransactionKind.OTHER);
    }

    @Test
    @DisplayName("주문 상태 — 거부 → 미체결 → 취소 → 체결 순으로 가른다")
    void orderStatus() {
        BigDecimal z = BigDecimal.ZERO;
        BigDecimal one = BigDecimal.ONE;
        assertThat(NamuOrders.status(true, one, z, z)).isEqualTo(SecuritiesOrderStatus.REJECTED);
        assertThat(NamuOrders.status(false, one, z, z)).isEqualTo(SecuritiesOrderStatus.PENDING);
        assertThat(NamuOrders.status(false, one, z, one)).isEqualTo(SecuritiesOrderStatus.PARTIAL_FILLED);
        assertThat(NamuOrders.status(false, z, one, one)).isEqualTo(SecuritiesOrderStatus.CANCELED);
        assertThat(NamuOrders.status(false, z, z, one)).isEqualTo(SecuritiesOrderStatus.FILLED);
        assertThat(NamuOrders.status(false, null, null, null)).isEqualTo(SecuritiesOrderStatus.OTHER);
    }

    @Test
    @DisplayName("주문 ID — 갈래 · 날짜 · 번호를 싣고 되읽는다 · 알아볼 수 없으면 null")
    void orderId() {
        String id = NamuOrderId.of(true, LocalDate.of(2026, 10, 22), new BigDecimal("1001.000"));
        assertThat(id).isEqualTo("KR-20261022-1001");
        assertThat(NamuOrderId.parse(id)).isEqualTo(
            new NamuOrderId(true, LocalDate.of(2026, 10, 22), new BigDecimal("1001")));
        assertThat(NamuOrderId.parse("US-20261022-55").domestic()).isFalse();
        assertThat(NamuOrderId.of(false, LocalDate.of(2026, 10, 22), null)).isNull();
        assertThat(NamuOrderId.parse("JP-20261022-1")).isNull();
        assertThat(NamuOrderId.parse("KR-2026-1")).isNull();
        assertThat(NamuOrderId.parse("KR-20261022-x")).isNull();
        assertThat(NamuOrderId.parse(null)).isNull();
    }

    @Test
    @DisplayName("커서 — 연속조회 표 · 날짜를 싸고 푼다 · 종류가 섞이거나 깨진 커서는 400 · 비면 첫 페이지")
    void cursors() {
        NamuHttpClient.Continuation c = new NamuHttpClient.Continuation("A\nB", "Y");
        assertThat(NamuCursors.decodeContinuation(NamuCursors.encodeContinuation(c))).isEqualTo(c);
        assertThat(NamuCursors.encodeContinuation(null)).isNull();
        assertThat(NamuCursors.decodeContinuation(" ")).isNull();
        assertThat(NamuCursors.decodeDay(NamuCursors.encodeDay(LocalDate.of(2026, 1, 2))))
            .isEqualTo(LocalDate.of(2026, 1, 2));
        assertThat(NamuCursors.decodeDay(null)).isNull();

        String day = NamuCursors.encodeDay(LocalDate.of(2026, 1, 2));
        assertThatThrownBy(() -> NamuCursors.decodeContinuation(day)).isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> NamuCursors.decodeDay("!!!")).isInstanceOf(InvalidValueException.class);
        String badDay = Base64.getUrlEncoder().encodeToString("d:2026".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> NamuCursors.decodeDay(badDay)).isInstanceOf(InvalidValueException.class);
        String noFlag = Base64.getUrlEncoder().encodeToString("t:\nK".getBytes(StandardCharsets.UTF_8));
        assertThat(NamuCursors.decodeContinuation(noFlag)).isEqualTo(new NamuHttpClient.Continuation("K", null));
        String broken = Base64.getUrlEncoder().encodeToString("t:Y".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> NamuCursors.decodeContinuation(broken)).isInstanceOf(InvalidValueException.class);
    }
}
