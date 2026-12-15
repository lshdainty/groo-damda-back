package io.groo.damda.securities.service.dto;

import io.groo.damda.securities.type.InstrumentKind;

/**
 * 종목 마스터로 해석한 종목 하나. 게이트웨이는 이것만 받는다.
 *
 * <p><b>해석은 파사드가 한 번만 한다.</b> 예전엔 나무 서비스가 종목마다 {@code StockMasterResolver} 를 불렀고
 * 토스는 해석하지 않았다. 같은 요청이 증권사에 따라 다른 종목으로 갈 수 있던 자리다.
 *
 * <p>마스터에 없는 종목도 버리지 않고 {@link #unresolved} 로 넘긴다 — 토스는 심볼만으로 시세를 주므로 예전처럼
 * 물을 수 있어야 하고, 나무는 국내 · 해외를 가를 수 없어 건너뛴다. 어느 쪽인지는 구현체가 정한다.
 *
 * @param marketCode  stock_master 시장코드. 해석 못 했으면 null
 * @param symbol      종목코드. 해석했으면 마스터의 표기, 못 했으면 요청 그대로(앞뒤 공백만 뺀다)
 * @param countryCode 상장 국가({@code KR} · {@code US} …). 해석 못 했으면 null
 * @param currency    거래 통화. 모르면 null
 * @param kind        종류
 * @param securityType stock_master 증권 구분({@code STOCK} · {@code ETF} …). 모르면 null. 나무는 ETF 상세를 다른 API
 *                     ({@code etfCurrent})로 받아야 해서 갈래를 고르는 데 쓴다
 * @param exchangeCode stock_master 거래소({@code NASDAQ} · {@code NYSE} · 미국 밖은 시장코드). 모르면 null — 응답에
 *                     {@code marketCode} 와 나란히 싣는다
 */
public record ResolvedInstrument(
        String marketCode,
        String symbol,
        String countryCode,
        String currency,
        InstrumentKind kind,
        String securityType,
        String exchangeCode
) {

    /** 증권 구분을 모르는 자리(시세 · 캔들) — 구분이 갈래를 바꾸지 않는다. */
    public ResolvedInstrument(String marketCode, String symbol, String countryCode, String currency,
                              InstrumentKind kind) {
        this(marketCode, symbol, countryCode, currency, kind, null, null);
    }

    /** 마스터에 없는 종목 — 심볼만 안다. */
    public static ResolvedInstrument unresolved(String symbol) {
        return new ResolvedInstrument(null, symbol == null ? null : symbol.trim(), null, null, InstrumentKind.STOCK);
    }

    /** 마스터로 해석했는가 — 국가를 알아야 국내 · 해외 갈래를 고를 수 있다. */
    public boolean isResolved() {
        return countryCode != null;
    }

    public boolean isDomestic() {
        return "KR".equals(countryCode);
    }

    public boolean isEtf() {
        return "ETF".equals(securityType);
    }
}
