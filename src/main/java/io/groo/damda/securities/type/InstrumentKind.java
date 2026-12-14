package io.groo.damda.securities.type;

/**
 * 시세를 물을 종목의 종류.
 *
 * <p>증권사마다 종류별로 부르는 API 가 다르다(나무 금현물은 {@code /krgold} 계열). 그래서 종목 마스터를 해석할 때
 * 종류를 같이 정해 구현체가 갈래를 고르게 한다. 종류는 종목 마스터의 시장이 정한다 — {@code KRX_GOLD} 면 금현물,
 * 나머지는 주식.
 *
 * <p>어느 증권사가 어느 종류의 시세를 주는지는 {@code SecuritiesGateway#instrumentKinds()} 가 말한다. 파사드는 시세
 * 묶음을 종류로 나눠 그 종류를 주는 증권사로 보낸다 — 금을 주지 않는 증권사에 금을 물으면 엉뚱한 API(주식 현재가)에
 * 금 종목코드가 실려 나간다.
 */
public enum InstrumentKind {
    STOCK,
    /** KRX 금시장 금현물. 시세는 g 당 원화다. 나무만 준다({@code /krgold/quote/v1/goldCurrent}). */
    GOLD
}
