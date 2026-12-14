package io.groo.damda.securities.type;

/**
 * 거래내역 한 줄의 종류 — 증권사 무관 어휘.
 *
 * <p>증권사 원문 이름은 {@code SecuritiesTransaction.kindName} 에 그대로 남긴다. <b>모르는 원문은 {@link #OTHER}</b> 다 —
 * 추측으로 매수 · 매도에 넣으면 손익이 틀린다. 매핑표는 게이트웨이마다 있다({@code TossSecuritiesGateway} 의 토스
 * {@code transactionType} · {@code NamuTransactionKinds} 의 나무 적요명).
 *
 * <p>환전은 들어온 쪽과 나간 쪽을 나눈다({@link #FX_IN} · {@link #FX_OUT}). 토스가 금액에 부호를 싣지 않아 한 이름으로
 * 묶으면 방향을 잃는다.
 */
public enum SecuritiesTransactionKind {
    BUY,
    SELL,
    DEPOSIT,
    WITHDRAWAL,
    DIVIDEND,
    INTEREST,
    /** 매매 밖에서 따로 빠진 수수료(외화보관수수료 등). 매매 수수료는 그 줄의 {@code commission} 에 있다. */
    FEE,
    TAX,
    /** 환전으로 받은 통화가 들어왔다. */
    FX_IN,
    /** 환전으로 낸 통화가 나갔다. */
    FX_OUT,
    /** 증권 입고(타사 이관 · 주식배당 등). */
    TRANSFER_IN,
    /** 증권 출고. */
    TRANSFER_OUT,
    OTHER
}
