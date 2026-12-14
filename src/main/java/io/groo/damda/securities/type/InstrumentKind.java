package io.groo.damda.securities.type;

/**
 * 시세를 물을 종목의 종류.
 *
 * <p>증권사마다 종류별로 부르는 API 가 다르다(나무 금현물은 {@code /krgold} 계열). 그래서 종목 마스터를 해석할 때
 * 종류를 같이 정해 구현체가 갈래를 고르게 한다. 지금은 주식만 있다 — 금현물 시세는 4c 에서 붙인다.
 */
public enum InstrumentKind {
    STOCK,
    /** 금현물 — 자리만 둔다(4c). */
    GOLD
}
