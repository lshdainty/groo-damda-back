package io.groo.damda.stock.client.parser;

import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 원천 유형 코드 → 종목 유형 — 파서(옛 경로)와 새 동기화 경로가 같은 규칙을 쓴다. 모르는 코드 · 빈 값은 STOCK 으로 떨어진다.
 */
class MasterSecurityTypesTest {

    @ParameterizedTest(name = "한투 국내 {0} → {1}")
    @CsvSource(value = {"ST,STOCK", "EF,ETF", "EN,ETF", "FE,ETF", "EW,WARRANT", "SW,WARRANT", "SR,WARRANT", "RT,STOCK", "NULL,STOCK"},
        nullValues = "NULL")
    @DisplayName("한투 국내 증권그룹구분")
    void kisDomestic(String code, StockSecurityType expected) {
        assertThat(MasterSecurityTypes.kisDomestic(code)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "한투 해외 {0} → {1}")
    @CsvSource(value = {"1,INDEX", "2,STOCK", "3,ETF", "4,WARRANT", "9,STOCK", "NULL,STOCK"}, nullValues = "NULL")
    @DisplayName("한투 해외 Security type")
    void kisOverseas(String code, StockSecurityType expected) {
        assertThat(MasterSecurityTypes.kisOverseas(code)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "나무 해외 gIssue {0} → {1}")
    @CsvSource(value = {"01,STOCK", "12,ETF", "13,ETF", "14,ETF", "09,WARRANT", "02,STOCK", "NULL,STOCK"}, nullValues = "NULL")
    @DisplayName("나무 해외 gIssue — 12 · 13 · 14 는 ETF 로 접는다")
    void nhOverseas(String code, StockSecurityType expected) {
        assertThat(MasterSecurityTypes.nhOverseas(code)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "나무 국내 시장구분 {0} → {1}")
    @CsvSource(value = {"A,ETF", "1,STOCK", "4,STOCK", "NULL,STOCK"}, nullValues = "NULL")
    @DisplayName("나무 국내 시장구분 — A 만 ETF")
    void nhDomestic(String code, StockSecurityType expected) {
        assertThat(MasterSecurityTypes.nhDomestic(code)).isEqualTo(expected);
    }
}
