package io.groo.damda.securities.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** 공통 숫자 규칙 — 수익률은 % 문자열, 모르는 값은 0 으로 치지 않는다. */
class SecuritiesNumbersTest {

    @Test
    @DisplayName("소수비율 → % 는 소수점만 옮긴다(자릿수 유지) · 못 읽으면 null")
    void ratioToPercent() {
        assertThat(SecuritiesNumbers.ratioToPercent("0.1077")).isEqualTo("10.77");
        assertThat(SecuritiesNumbers.ratioToPercent("-0.0141")).isEqualTo("-1.41");
        assertThat(SecuritiesNumbers.ratioToPercent("1")).isEqualTo("100");
        assertThat(SecuritiesNumbers.ratioToPercent("x")).isNull();
        assertThat(SecuritiesNumbers.ratioToPercent(" ")).isNull();
        assertThat(SecuritiesNumbers.ratioToPercent(null)).isNull();
    }

    @Test
    @DisplayName("percent — 둘째 자리 반올림 · 분모 0 · 없음은 null")
    void percent() {
        assertThat(SecuritiesNumbers.percent(new BigDecimal("1"), new BigDecimal("3"))).isEqualTo("33.33");
        assertThat(SecuritiesNumbers.percent(new BigDecimal("1"), BigDecimal.ZERO)).isNull();
        assertThat(SecuritiesNumbers.percent(null, BigDecimal.ONE)).isNull();
    }

    @Test
    @DisplayName("sumOrNull — 하나라도 모르면 null · 비었으면 null")
    void sumOrNull() {
        assertThat(SecuritiesNumbers.sumOrNull(Stream.of("1", "2.5"), SecuritiesNumbers::decimal))
            .isEqualByComparingTo("3.5");
        assertThat(SecuritiesNumbers.sumOrNull(Arrays.stream(new String[]{"1", null}), SecuritiesNumbers::decimal))
            .isNull();
        assertThat(SecuritiesNumbers.sumOrNull(Stream.<String>empty(), SecuritiesNumbers::decimal)).isNull();
        assertThat(SecuritiesNumbers.minus(BigDecimal.ONE, null)).isNull();
        assertThat(SecuritiesNumbers.times(null, BigDecimal.ONE)).isNull();
        assertThat(SecuritiesNumbers.text(null)).isNull();
    }
}
