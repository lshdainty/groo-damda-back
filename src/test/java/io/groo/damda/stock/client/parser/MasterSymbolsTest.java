package io.groo.damda.stock.client.parser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 종목코드 표기 정규화 — KIS 표기가 기준이다. */
class MasterSymbolsTest {

    @ParameterizedTest(name = "NH {0} → {1}")
    @CsvSource({
        "BRK_B, BRK/B",     // 클래스 — 밑줄 표기
        "BRK.B, BRK/B",     // 클래스 — 점 표기(실제 파일은 이쪽)
        "ABR_PD, ABR/D",    // 우선주 시리즈 D
        "ALL_PJ, ALL/J",
        "AAC.U, AAC/UN",    // 유닛
        "XYZ.WS, XYZ/WS",   // 워런트
        "AIIA.RT, AIIA/RT", // 권리 — 남은 구분자는 / 로
        "AAPL, AAPL",       // 구분자 없음 — 그대로
        "ABC_P, ABC/P"      // _P 뒤 시리즈가 없으면 우선주 규칙이 아니다
    })
    void normalizesNhUsTicker(String nh, String kis) {
        assertThat(MasterSymbols.normalizeNhUs(nh)).isEqualTo(kis);
    }

    @Test
    @DisplayName("KIS 국내 — 7자리 문자 접두사만 벗긴다")
    void stripsDomesticPrefix() {
        assertThat(MasterSymbols.stripDomesticPrefix("Q500061")).isEqualTo("500061");
        assertThat(MasterSymbols.stripDomesticPrefix("005930")).isEqualTo("005930");
        assertThat(MasterSymbols.stripDomesticPrefix("F70100034")).isEqualTo("F70100034");
        assertThat(MasterSymbols.stripDomesticPrefix("0061P0")).isEqualTo("0061P0");
    }
}
