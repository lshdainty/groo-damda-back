package io.groo.damda.securities.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * 공통 DTO 의 숫자 칸 규칙 — 표시용 칸은 문자열, 계산은 BigDecimal, 수익률은 <b>% 문자열</b>.
 *
 * <p>증권사마다 수익률 단위가 다르다(토스는 소수비율 {@code 0.1077}, 나무는 %). 공통 DTO 에 둘이 섞여 나가면 화면이
 * 어느 쪽인지 알 수 없어 100 배 어긋난 숫자를 그린다. 그래서 한 단위(%)로 맞추는 일을 여기 한 곳에서 한다.
 */
public final class SecuritiesNumbers {

    /** 서버가 계산해 내는 수익률의 소수 자리 — 화면이 둘째 자리까지 그린다. */
    private static final int RATE_SCALE = 2;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private SecuritiesNumbers() {
    }

    /** 문자열 숫자 → BigDecimal. 비었거나 숫자가 아니면 null. */
    public static BigDecimal decimal(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** BigDecimal → 표시용 문자열. 지수 표기 없이, 자릿수 그대로. null 은 null. */
    public static String text(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    /**
     * 소수비율 문자열 → % 문자열({@code "0.1077"} → {@code "10.77"}). 소수점만 옮긴다 — 곱셈으로 바꾸면 자릿수가 늘거나
     * 반올림이 끼어든다. 못 읽으면 null.
     */
    public static String ratioToPercent(String ratio) {
        BigDecimal r = decimal(ratio);
        return r == null ? null : r.movePointRight(2).toPlainString();
    }

    /** {@code part / base × 100} 을 % 문자열로. 어느 쪽이든 없거나 분모가 0 이면 null(0% 로 지어내지 않는다). */
    public static String percent(BigDecimal part, BigDecimal base) {
        if (part == null || base == null || base.signum() == 0) {
            return null;
        }
        return part.multiply(HUNDRED).divide(base, RATE_SCALE, RoundingMode.HALF_UP).toPlainString();
    }

    /** {@code a - b}. 어느 쪽이든 없으면 null. */
    public static BigDecimal minus(BigDecimal a, BigDecimal b) {
        return a == null || b == null ? null : a.subtract(b);
    }

    /** {@code a × b}. 어느 쪽이든 없으면 null. */
    public static BigDecimal times(BigDecimal a, BigDecimal b) {
        return a == null || b == null ? null : a.multiply(b);
    }

    /**
     * 합. <b>하나라도 없으면 null</b> — 모르는 값을 0 으로 치고 더하면 합계가 그럴듯하게 틀린다.
     *
     * @param values 더할 것들. 비었으면 null
     */
    public static <T> BigDecimal sumOrNull(Stream<T> values, Function<T, BigDecimal> f) {
        BigDecimal[] total = {null};
        boolean[] missing = {false};
        boolean[] any = {false};
        values.forEach(v -> {
            any[0] = true;
            BigDecimal x = f.apply(v);
            if (x == null) {
                missing[0] = true;
            } else {
                total[0] = total[0] == null ? x : total[0].add(x);
            }
        });
        return !any[0] || missing[0] ? null : Objects.requireNonNull(total[0]);
    }
}
