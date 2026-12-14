package io.groo.damda.securities.type;

/**
 * 장 상태를 묻는 시장. 담다가 다루는 시장은 국내와 미국 둘이다.
 *
 * <p>종목의 상장 시장({@code StockMarket} — KOSPI · NAS …)과 다르다. 장 상태는 거래소 하나가 아니라 그 나라 시장 전체의
 * 시간표라 국가 단위로 묻는다.
 */
public enum MarketRegion {
    KR,
    US
}
