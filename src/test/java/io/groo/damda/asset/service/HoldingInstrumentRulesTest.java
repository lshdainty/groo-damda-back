package io.groo.damda.asset.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.asset.type.HoldingType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 보유 유형 × 시장 짝 규칙 — 미국 통합 시장 {@code US} 로도 주식 보유를 만들고 검증할 수 있어야 한다.
 */
class HoldingInstrumentRulesTest {

    @ParameterizedTest(name = "주식 · 연동={0} · 시장 {1} 통과")
    @CsvSource({"true,US", "false,US", "true,KOSPI", "true,", "false,"})
    @DisplayName("주식 줄은 US · 국내 · 미확정(null) 시장 모두 통과한다")
    void stockPasses(boolean linked, String market) {
        assertThatCode(() -> HoldingInstrumentRules.requireCodeAllowed(HoldingType.STOCK, linked, true))
            .doesNotThrowAnyException();
        assertThatCode(() -> HoldingInstrumentRules.requireMarketMatches(HoldingType.STOCK, linked, market))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("금 연동 줄에 US 종목은 400 — KRX 금시장만 된다")
    void goldNeedsKrxGold() {
        assertThatThrownBy(() -> HoldingInstrumentRules.requireMarketMatches(HoldingType.GOLD, true, "US"))
            .isInstanceOf(InvalidValueException.class);
        assertThatCode(() -> HoldingInstrumentRules.requireMarketMatches(HoldingType.GOLD, true, "KRX_GOLD"))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("주식 줄에 KRX 금시장 종목은 400 · 코인은 코드 자체가 안 된다")
    void stockRejectsGoldAndCryptoRejectsCode() {
        assertThatThrownBy(() -> HoldingInstrumentRules.requireMarketMatches(HoldingType.STOCK, true, "KRX_GOLD"))
            .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> HoldingInstrumentRules.requireCodeAllowed(HoldingType.CRYPTO, false, true))
            .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> HoldingInstrumentRules.requireCodeAllowed(HoldingType.GOLD, false, true))
            .isInstanceOf(InvalidValueException.class);
    }
}
