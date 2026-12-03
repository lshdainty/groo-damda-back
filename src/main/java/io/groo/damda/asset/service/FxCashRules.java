package io.groo.damda.asset.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.common.exception.DeskErrorCode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Set;

/**
 * 외화 예수금(2-C, {@code CASH_FX}) 규칙 — 자산 편집과 달러 결제 매매가 같은 판정을 쓰게 한 자리에 둔다.
 *
 * <p>스키마 · 서버 구조는 통화 일반이고, 이번에 여는 통화는 {@link #SUPPORTED} 목록 하나로만 정한다.
 */
public final class FxCashRules {

    /** 지금 여는 외화 예수금 통화(사용자 결정 2026-12-03 — USD 하나). 늘릴 때는 이 목록만 고친다. */
    public static final Set<String> SUPPORTED = Set.of("USD");

    /** 환율 컬럼 {@code decimal(18,6)} 의 소수 자릿수 — 넘으면 DB 가 조용히 잘라 서버 계산과 어긋난다. */
    static final int RATE_SCALE = 6;

    private FxCashRules() {}

    /** 통화 표기를 맞춘다 — 앞뒤 공백 제거 · 대문자. 비면 null. */
    public static String normalizeCurrency(String currency) {
        return AssetHolding.normalizeKey(currency);
    }

    /** 외화 예수금은 원화 투자 자산에만 둔다 — 원가 · 평가가 원화라는 "길 A" 의 전제다. */
    public static void requireKrwInvestment(Asset asset) {
        requireKrwInvestment(asset.getAssetType(), asset.getCurrency());
    }

    /** @see #requireKrwInvestment(Asset) — 아직 저장 전인 생성 · 수정 요청의 값으로 판정한다. */
    public static void requireKrwInvestment(AssetType type, String assetCurrency) {
        boolean krw = assetCurrency == null || "KRW".equalsIgnoreCase(assetCurrency.trim());
        if (type != AssetType.INVESTMENT || !krw) {
            throw new InvalidValueException(DeskErrorCode.ASSET_FX_CASH_NOT_ALLOWED);
        }
    }

    /** 지원 통화인가 — 아니면 400. 다듬은 통화를 돌려준다. */
    public static String requireSupportedCurrency(String currency) {
        String normalized = normalizeCurrency(currency);
        if (normalized == null || !SUPPORTED.contains(normalized)) {
            throw new InvalidValueException(DeskErrorCode.ASSET_FX_CURRENCY_UNSUPPORTED);
        }
        return normalized;
    }

    /** 환율은 0 초과 · 소수 6자리까지. */
    public static void requireValidRate(BigDecimal rate) {
        if (rate == null || rate.signum() <= 0 || rate.stripTrailingZeros().scale() > RATE_SCALE) {
            throw new InvalidValueException(DeskErrorCode.ASSET_FX_RATE_INVALID);
        }
    }

    /**
     * 금액의 소수 자릿수는 통화 기본 자릿수({@link Currency#getDefaultFractionDigits()}, USD 2)까지.
     * 센트 아래 값이 들어오면 화면 · 증권사 어디에도 없는 돈이 생긴다.
     */
    public static void requireAmountScale(String currency, BigDecimal amount) {
        if (amount == null) {
            return;
        }
        int digits = fractionDigits(currency);
        BigDecimal stripped = amount.stripTrailingZeros();
        if (stripped.scale() > digits) {
            throw new InvalidValueException(DeskErrorCode.ASSET_FX_AMOUNT_SCALE);
        }
    }

    /** 통화 기본 소수 자릿수. 자바가 모르는 코드는 지원 목록을 통과할 수 없으므로 0 으로 본다. */
    static int fractionDigits(String currency) {
        try {
            int digits = Currency.getInstance(currency).getDefaultFractionDigits();
            return Math.max(digits, 0);
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    /** 외화 → 원화 — {@code 금액 × 환율} 을 원 단위로 <b>한 번</b> 반올림(HALF_UP). */
    public static long toKrw(BigDecimal amount, BigDecimal rate) {
        if (amount == null || rate == null) {
            return 0L;
        }
        return amount.multiply(rate).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
}
