package io.groo.damda.securities.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 증권 응답의 시각 표기와 시장 시간대.
 *
 * <p>시각은 <b>오프셋이 붙은 ISO-8601</b>로 낸다. 빼면 받는 쪽이 자기 시간대로 읽어 미국 장중 시각이 한국 새벽으로
 * 밀린다. {@code asOf} 는 서버 시각이라 서울로 적는다(같은 순간이면 어느 오프셋이든 뜻이 같다).
 */
public final class SecuritiesTimes {

    public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    public static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    /**
     * 상장 국가 → 거래소 현지 시간대. 캔들 시각 · 전일 종가의 "오늘" 은 그 시장의 날짜로 가른다.
     * {@code StockMarket} 이 드는 국가코드 전부를 덮는다.
     */
    private static final Map<String, ZoneId> MARKET_ZONES = Map.of(
        "KR", SEOUL,
        "US", NEW_YORK,
        "JP", ZoneId.of("Asia/Tokyo"),
        "HK", ZoneId.of("Asia/Hong_Kong"),
        "CN", ZoneId.of("Asia/Shanghai"),
        "VN", ZoneId.of("Asia/Ho_Chi_Minh"),
        "AU", ZoneId.of("Australia/Sydney"),
        "DE", ZoneId.of("Europe/Berlin"),
        "GB", ZoneId.of("Europe/London"),
        "ID", ZoneId.of("Asia/Jakarta"));

    private SecuritiesTimes() {
    }

    /** 지금을 오프셋 ISO-8601 로 — {@code asOf} 칸. */
    public static String now(Clock clock) {
        return format(clock.instant());
    }

    public static String format(Instant instant) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atZone(SEOUL).toOffsetDateTime());
    }

    /**
     * 그 종목 시장의 시간대. 국가를 모르면 <b>통화</b>로 가른다(USD 면 뉴욕, 그 밖은 서울) — 웹이 전일 종가를 고를 때
     * 쓰던 규칙과 같다. 심볼 모양으로 짐작하지 않는다(영문으로 시작하는 국내 코드가 있다).
     */
    public static ZoneId zoneOf(String countryCode, String currency) {
        if (countryCode != null && MARKET_ZONES.containsKey(countryCode)) {
            return MARKET_ZONES.get(countryCode);
        }
        return "USD".equals(currency) ? NEW_YORK : SEOUL;
    }
}
