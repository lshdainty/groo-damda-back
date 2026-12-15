package io.groo.damda.stock.client.dto;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 마스터파일 1행을 <b>버리는 것 없이</b> 옮긴 원천 레코드. {@code stock_master_source} 한 행이 된다.
 *
 * <p>{@link InstrumentRecord} 는 종목 마스터가 쓰는 몇 필드로 줄인 값이고, 이쪽은 파일이 준 전 필드를 그대로 든다.
 * 그래서 파서가 시장을 못 정해 {@code InstrumentRecord} 를 만들지 않는 행(NH 의 모르는 거래소 등)도 여기에는 남는다.
 *
 * <p>승격 칸(시장 · 심볼 · 이름 · 유형 · 통화)은 검색 · 대사용으로 꺼내 둔 <b>사본</b>이다. 원본은 {@code payload} 에
 * 전부 있다(행 종단 LF 만 뺀다) — 나중에 다른 필드가 필요해져도 파일을 다시 받지 않고 여기서 꺼낸다.
 *
 * @param sourceMarket 원천 시장 · 거래소 코드. KIS 는 파일의 시장(KOSPI · NAS …), NH 해외는 거래소코드({@code sStockCode}
 *                     NQQ · BTQ · TXQ …), NH 국내는 시장구분({@code sMarket} 1 · 4 · A)
 * @param sourceSymbol 파일에 적힌 그대로의 종목코드 (KIS ETN {@code Q500067}, NH {@code BRK.B} · {@code ABR_PD})
 * @param standardCode 표준코드(ISIN). 파일이 안 주면 null
 * @param nameKr       한글명. NH 국내는 선두 지수 마커(* / #)를 뗀 값. 비면 null
 * @param nameEn       영문명. 비면 null
 * @param sourceType   원천 유형 코드 그대로 (KIS 국내 증권그룹구분코드 ST · EF …, KIS 해외 1~4, NH 해외 gIssue 01 · 12 …)
 * @param currency     통화. 국내 파일은 통화 필드가 없어 KRW
 * @param payload      전 필드 {이름: 값} — 파일 선언 순서. 값은 공백만 지운다(NH 는 .h 규칙대로 우측만)
 */
public record SourceRecord(
    String sourceMarket,
    String sourceSymbol,
    String standardCode,
    String nameKr,
    String nameEn,
    String sourceType,
    String currency,
    Map<String, String> payload
) {
    public SourceRecord {
        standardCode = blankToNull(standardCode);
        nameKr = blankToNull(nameKr);
        nameEn = blankToNull(nameEn);
        sourceType = blankToNull(sourceType);
        currency = blankToNull(currency);
        // 순서가 해시의 일부다 — Map.copyOf 는 순서를 잃는다.
        payload = Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }

    /** 유니크 키 (파일 안에서) — 원천 시장 + 원천 심볼. */
    public String key() {
        return sourceMarket + ':' + sourceSymbol;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
