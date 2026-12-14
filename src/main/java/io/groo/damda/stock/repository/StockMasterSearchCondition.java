package io.groo.damda.stock.repository;

import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;

/**
 * 종목 검색 조건.
 *
 * @param keyword      한글명·영문명·심볼 부분 일치 검색어
 * @param countryCode  국가 필터 (KR, US, CN, JP, HK, VN)
 * @param securityType 종목 유형 필터
 * @param marketCode   시장 필터. <b>null 이면 KRX 금시장({@link StockMarket#KRX_GOLD})을 뺀다</b> — 주식 검색(예: "금")에
 *                     금현물 두 상품이 섞이지 않게. 금 추가 화면은 {@code KRX_GOLD} 를 지정해 두 상품만 받는다
 */
public record StockMasterSearchCondition(
    String keyword,
    String countryCode,
    StockSecurityType securityType,
    StockMarket marketCode
) {

    /** 시장을 지정하지 않는 검색 — 주식 검색. */
    public StockMasterSearchCondition(String keyword, String countryCode, StockSecurityType securityType) {
        this(keyword, countryCode, securityType, null);
    }
}
