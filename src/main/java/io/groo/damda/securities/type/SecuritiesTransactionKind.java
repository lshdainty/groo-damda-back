package io.groo.damda.securities.type;

/**
 * 거래내역 한 줄의 종류 — 증권사 무관 어휘(4b).
 *
 * <p>증권사 원문 이름은 {@code SecuritiesTransaction.kindName} 에 그대로 남긴다. 매핑은 실측 전이라 모르는 원문은
 * {@link #OTHER} 로 둔다 — 추측으로 매수 · 매도에 넣으면 손익이 틀린다.
 */
public enum SecuritiesTransactionKind {
    BUY, SELL, DEPOSIT, WITHDRAWAL, DIVIDEND, INTEREST, FEE, TAX, FX, TRANSFER_IN, TRANSFER_OUT, OTHER
}
