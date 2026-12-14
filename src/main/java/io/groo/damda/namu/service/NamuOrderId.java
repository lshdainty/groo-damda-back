package io.groo.damda.namu.service;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 나무 주문의 공통 식별자 — {@code KR-yyyyMMdd-통합주문번호} · {@code US-yyyyMMdd-주문번호}.
 *
 * <p>나무 주문 조회는 <b>주문일과 국내 · 해외</b>를 알아야 부를 수 있다(주문번호만으로 묻는 API 가 없다). 그래서 목록에서 낸 ID
 * 에 그 둘을 실어 상세 조회가 그날 그 갈래만 부르게 한다.
 *
 * @param number 나무 주문번호(국내 통합주문번호 · 해외 주문번호)
 */
record NamuOrderId(boolean domestic, LocalDate day, BigDecimal number) {

    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    static String of(boolean domestic, LocalDate day, BigDecimal number) {
        return number == null ? null
            : (domestic ? "KR" : "US") + "-" + YMD.format(day) + "-" + number.stripTrailingZeros().toPlainString();
    }

    /** 알아볼 수 없으면 null. */
    static NamuOrderId parse(String raw) {
        if (raw == null) {
            return null;
        }
        String[] parts = raw.trim().split("-");
        if (parts.length != 3 || !("KR".equals(parts[0]) || "US".equals(parts[0]))) {
            return null;
        }
        try {
            return new NamuOrderId("KR".equals(parts[0]), LocalDate.parse(parts[1], YMD), new BigDecimal(parts[2]));
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }
}
