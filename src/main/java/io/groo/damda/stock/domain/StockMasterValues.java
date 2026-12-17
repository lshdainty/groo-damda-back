package io.groo.damda.stock.domain;

import io.groo.core.type.YNType;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;

/**
 * 원천(두 소스의 원천 행 묶음)에서 칸별 정본 규칙으로 정한 종목 마스터 한 행의 값 — 새 동기화 경로가 만든다.
 *
 * @param market        우리 시장(미국은 {@link StockMarket#US})
 * @param symbol        우리 표기 심볼 — 미국은 KIS 표기
 * @param standardCode  ISIN — 국내는 KIS, 해외는 NH
 * @param nameKr        한글명 — {@code nameSource} 가 어디서 왔는지 말한다
 * @param nameSource    한글명 출처 {@code KIS} · {@code NH} · {@code EN}(영문명으로 채움)
 * @param nameEn        영문명 — KIS, 없으면 NH
 * @param securityType  유형 — KIS, KIS 가 없으면 NH 를 4종으로 접은 값
 * @param currency      거래 통화 — KIS, 없으면 NH
 * @param exchangeCode  거래소 — 미국은 NASDAQ · NYSE …, 그 밖은 시장코드와 같은 값
 * @param priceDecimals 가격 소수점 자릿수 — NH, 없으면 KIS 해외 {@code float position}
 * @param nxtTradable   NXT 거래 가능 — NH 국내만
 * @param creator       새 행에만 쓰는 옛 {@code source} 칸 값(NOT NULL 이라 채운다). 기존 행은 갱신하지 않는다 — PR-E 에서 칸째 지운다
 */
public record StockMasterValues(
    StockMarket market,
    String symbol,
    String standardCode,
    String nameKr,
    String nameSource,
    String nameEn,
    StockSecurityType securityType,
    String currency,
    String exchangeCode,
    Integer priceDecimals,
    YNType nxtTradable,
    String creator
) {
}
