package io.groo.damda.asset.domain;

import io.groo.core.type.YNType;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 외화 예수금 줄(CASH_FX) — 원화 평가 1회 반올림 · 음수 허용 · 유일성 키 분리. */
class AssetHoldingFxCashTest {

    private static Asset account() {
        User u = User.createUser(null, "fx", "테스터", "fx@hangroo.io");
        return Asset.createAsset(u, "증권", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null);
    }

    @Test
    @DisplayName("만들면 원화 평가 = round(금액 × 환율) 1회, 원가 0, 키는 F:통화")
    void createComputesValue() {
        AssetHolding line = AssetHolding.createFxCash(account(), " usd ", new BigDecimal("100.25"),
            new BigDecimal("1385.55"), 0);

        // 100.25 × 1385.55 = 138,901.3875 → 138,901
        assertThat(line.getHoldingValue()).isEqualTo(138_901L);
        assertThat(line.getTotalCost()).isZero();
        assertThat(line.getCurrency()).isEqualTo("USD");
        assertThat(line.isFxCash()).isTrue();
        assertThat(line.isLinked()).isFalse();
        assertThat(line.holdingKey()).isEqualTo("USD");
        assertThat(line.uniquenessKey()).isEqualTo("F:USD");
    }

    @Test
    @DisplayName("HALF_UP — .5 는 올린다, 음수는 0 에서 먼 쪽으로")
    void halfUp() {
        AssetHolding plus = AssetHolding.createFxCash(account(), "USD", new BigDecimal("0.5"), BigDecimal.ONE, 0);
        AssetHolding minus = AssetHolding.createFxCash(account(), "USD", new BigDecimal("-0.5"), BigDecimal.ONE, 0);
        assertThat(plus.getHoldingValue()).isEqualTo(1L);
        assertThat(minus.getHoldingValue()).isEqualTo(-1L);
    }

    @Test
    @DisplayName("증감은 0 이하가 돼도 지우지 않고, 되돌리면 정확히 원래 값")
    void deltaRoundTrip() {
        AssetHolding line = AssetHolding.createFxCash(account(), "USD", new BigDecimal("10.00"),
            new BigDecimal("1300"), 0);

        line.applyFxDelta(new BigDecimal("-25.37"));
        assertThat(line.getQuantity()).isEqualByComparingTo("-15.37");
        assertThat(line.getHoldingValue()).isEqualTo(-19_981L);
        assertThat(line.getIsDeleted()).isEqualTo(YNType.N);

        line.applyFxDelta(new BigDecimal("25.37"));
        assertThat(line.getQuantity()).isEqualByComparingTo("10.00");
        assertThat(line.getHoldingValue()).isEqualTo(13_000L);

        line.applyFxDelta(null);
        line.applyFxDelta(BigDecimal.ZERO);
        assertThat(line.getQuantity()).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("수정 · 환율 갱신은 평가를 다시 센다 — 환율이 없으면 평가 0")
    void updates() {
        AssetHolding line = AssetHolding.createFxCash(account(), "USD", null, new BigDecimal("1300"), 3);
        assertThat(line.getQuantity()).isEqualByComparingTo("0");

        line.updateFxCash(new BigDecimal("2"), new BigDecimal("1400"), null);
        assertThat(line.getHoldingValue()).isEqualTo(2_800L);
        assertThat(line.getSortOrder()).isEqualTo(3);

        line.updateFxRate(new BigDecimal("1450.5"));
        assertThat(line.getHoldingValue()).isEqualTo(2_901L);

        line.updateFxCash(null, null, 7);
        assertThat(line.getQuantity()).isEqualByComparingTo("0");
        assertThat(line.getHoldingValue()).isZero();
        assertThat(line.getSortOrder()).isEqualTo(7);
    }

    @Test
    @DisplayName("이름이 USD 인 수동 보유 · 연동 종목과 유일성 키가 겹치지 않는다")
    void keysDoNotCollide() {
        Asset a = account();
        AssetHolding manual = AssetHolding.create(a, HoldingType.STOCK, YNType.N, null, null,
            BigDecimal.ONE, "USD", 1_000L, 0L, 0);
        AssetHolding linked = AssetHolding.create(a, HoldingType.STOCK, YNType.Y, null, "USD",
            BigDecimal.ONE, null, null, 0L, 0);
        AssetHolding fx = AssetHolding.createFxCash(a, "USD", BigDecimal.ONE, BigDecimal.ONE, 0);

        assertThat(manual.uniquenessKey()).isEqualTo("M:USD");
        assertThat(linked.uniquenessKey()).isEqualTo("L:USD");
        assertThat(fx.uniquenessKey()).isEqualTo("F:USD");
        assertThat(AssetHolding.fxUniquenessKey(null)).isNull();
        assertThat(AssetHolding.fxUniquenessKey("  ")).isNull();
        assertThat(HoldingType.CASH_FX.isTradable()).isFalse();
        assertThat(HoldingType.STOCK.isTradable()).isTrue();
    }

    @Test
    @DisplayName("매매의 외화 증감 — 매수 −(금액+수수료), 매도 +(금액−수수료), 원화 결제 · OPENING 은 0")
    void tradeFxDelta() {
        Asset a = account();
        AssetTrade buy = AssetTrade.create(null, a, null, TradeType.BUY, HoldingType.STOCK, "AAPL",
            YNType.Y, BigDecimal.ONE, 1L, 0L, BigDecimal.ONE, 1L, LocalDateTime.now(), null);
        assertThat(buy.isFxSettled()).isFalse();
        assertThat(buy.fxDeltaOf()).isEqualByComparingTo("0");

        buy.settleInFx("USD", new BigDecimal("100.00"), new BigDecimal("1.50"), new BigDecimal("1300"));
        assertThat(buy.isFxSettled()).isTrue();
        assertThat(buy.fxDeltaOf()).isEqualByComparingTo("-101.50");

        AssetTrade sell = AssetTrade.create(null, a, null, TradeType.SELL, HoldingType.STOCK, "AAPL",
            YNType.Y, BigDecimal.ONE, 1L, 0L, BigDecimal.ONE.negate(), -1L, LocalDateTime.now(), null);
        sell.settleInFx("USD", new BigDecimal("100.00"), null, new BigDecimal("1300"));
        assertThat(sell.getSettlementFxFee()).isEqualByComparingTo("0");
        assertThat(sell.fxDeltaOf()).isEqualByComparingTo("100.00");

        AssetTrade opening = AssetTrade.create(null, a, null, TradeType.OPENING, HoldingType.STOCK, "AAPL",
            YNType.Y, BigDecimal.ONE, 1L, 0L, BigDecimal.ONE, 1L, LocalDateTime.now(), null);
        opening.settleInFx("USD", new BigDecimal("1"), BigDecimal.ZERO, BigDecimal.ONE);
        assertThat(opening.fxDeltaOf()).isEqualByComparingTo("0");
    }
}
