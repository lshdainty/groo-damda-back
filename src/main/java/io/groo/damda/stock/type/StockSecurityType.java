package io.groo.damda.stock.type;

/**
 * 종목 유형. 파일마다 다른 원본 구분값을 4종으로 정규화한다(+ 파일 밖 금현물 {@link #COMMODITY}).
 *
 * <p>ETN·ETC 는 KIS 해외파일이 ETP(3)로 묶는 기준을 따라 ETF 로 정규화한다.
 */
public enum StockSecurityType {
    STOCK,
    ETF,
    INDEX,
    WARRANT,
    /** 상품 현물 — KRX 금시장 금(시장 {@code KRX_GOLD}). 마스터파일이 아니라 마이그레이션이 넣는 행이다. */
    COMMODITY
}
