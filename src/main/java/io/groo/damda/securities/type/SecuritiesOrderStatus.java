package io.groo.damda.securities.type;

/**
 * 주문 하나의 상태 — 증권사 무관 어휘. 증권사 원문은 {@code SecuritiesOrder.statusName} 에 둔다.
 *
 * <p>이름은 토스 어휘({@code orders[].status})를 줄인 것이다. 토스의 정정 · 취소 대기({@code PENDING_CANCEL} ·
 * {@code PENDING_REPLACE})는 아직 살아 있는 주문이라 {@link #PENDING} 으로, 거절된 정정 · 취소는 원주문 상태를 알 수
 * 없어 {@link #OTHER} 로 둔다. 나무는 상태 코드가 없어 수량(주문 · 체결 · 미체결 · 취소)과 거부 사유로 가른다.
 */
public enum SecuritiesOrderStatus {
    /** 아직 체결이 하나도 없고 살아 있다. */
    PENDING,
    /** 일부 체결. */
    PARTIAL_FILLED,
    /** 전부 체결. */
    FILLED,
    CANCELED,
    /** 정정되어 새 주문으로 대체됐다. */
    REPLACED,
    REJECTED,
    OTHER;

    /** 아직 체결을 기다리는 주문인가 — 목록의 {@code OPEN} · {@code CLOSED} 가르기에 쓴다. */
    public boolean isOpen() {
        return this == PENDING || this == PARTIAL_FILLED;
    }
}
