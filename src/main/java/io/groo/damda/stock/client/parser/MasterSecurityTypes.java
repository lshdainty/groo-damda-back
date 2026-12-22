package io.groo.damda.stock.client.parser;

import io.groo.damda.stock.type.StockSecurityType;

import java.util.Set;

/**
 * 소스마다 다른 원본 종목 구분값 → 종목 유형 4종({@link StockSecurityType}). 원천 → 마스터 파생({@code ListingPlanner})이
 * 원천 유형 칸을 종목 유형으로 접을 때 쓴다.
 */
public final class MasterSecurityTypes {

    /** KIS 국내 증권그룹구분코드 중 ETP(EF/EN/FE)와 신주인수권 · ELW(EW/SW/SR). 나머지는 주식. */
    private static final Set<String> KIS_ETF_GROUPS = Set.of("EF", "EN", "FE");
    private static final Set<String> KIS_WARRANT_GROUPS = Set.of("EW", "SW", "SR");

    /** NH 해외 gIssue 중 ETF 로 접는 값 — 12:ETF, 13 · 14 는 ETN · ETC 류(KIS 가 ETP 로 묶는 기준). 코드표가 공개돼 있지 않아 실측 기준이다. */
    private static final Set<String> NH_ETF_ISSUES = Set.of("12", "13", "14");
    private static final String NH_WARRANT_ISSUE = "09";

    private MasterSecurityTypes() {}

    /** KIS 국내 주식 — 증권그룹구분코드. */
    public static StockSecurityType kisDomestic(String groupCode) {
        if (groupCode == null) {
            return StockSecurityType.STOCK;   // Set.of 는 null 을 물으면 NPE 다
        }
        if (KIS_ETF_GROUPS.contains(groupCode)) {
            return StockSecurityType.ETF;
        }
        if (KIS_WARRANT_GROUPS.contains(groupCode)) {
            return StockSecurityType.WARRANT;
        }
        return StockSecurityType.STOCK;
    }

    /** KIS 해외 — 종목유형(1:지수 / 2:주식 / 3:ETP / 4:워런트). */
    public static StockSecurityType kisOverseas(String typeCode) {
        if (typeCode == null) {
            return StockSecurityType.STOCK;
        }
        return switch (typeCode) {
            case "1" -> StockSecurityType.INDEX;
            case "3" -> StockSecurityType.ETF;
            case "4" -> StockSecurityType.WARRANT;
            default -> StockSecurityType.STOCK;
        };
    }

    /** NH 해외 — gIssue 를 4종으로 접는다(12 · 13 · 14 → ETF, 09 → WARRANT, 나머지 → STOCK). */
    public static StockSecurityType nhOverseas(String issue) {
        if (issue != null && NH_ETF_ISSUES.contains(issue)) {
            return StockSecurityType.ETF;
        }
        if (NH_WARRANT_ISSUE.equals(issue)) {
            return StockSecurityType.WARRANT;
        }
        return StockSecurityType.STOCK;
    }

    /** NH 국내 — 종목구분 칸이 없어 시장구분 A(ETN)만 ETF 로 본다. */
    public static StockSecurityType nhDomestic(String marketFlag) {
        return "A".equals(marketFlag) ? StockSecurityType.ETF : StockSecurityType.STOCK;
    }
}
