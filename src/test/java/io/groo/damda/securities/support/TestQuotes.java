package io.groo.damda.securities.support;

import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.PriceQuote;

import java.math.BigDecimal;

/** 시험용 공통 시세 · 환율 — 칸이 늘어도 시험이 보는 칸만 적게 한다. */
public final class TestQuotes {

    private TestQuotes() {
    }

    /** 가격과 통화만 있는 시세(전일 종가 · 시장 · 장 상태 없음, 새로 받은 값). */
    public static PriceQuote quote(String symbol, BigDecimal price, String currency) {
        return new PriceQuote(symbol, price, currency, null, null, null, null, "2026-12-14T10:00:00+09:00", false);
    }

    /** {@code base → KRW} 환율. null 이면 못 구한 것. */
    public static ExchangeRate krwRate(String base, BigDecimal rate) {
        return new ExchangeRate(base, "KRW", rate, rate == null ? null : "2026-12-14T10:00:00+09:00");
    }
}
