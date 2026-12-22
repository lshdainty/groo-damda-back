package io.groo.damda.stock.type;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 종목이 상장된 시장. <b>순수한 시장 축</b>이며 파일 메타데이터는 들지 않는다
 * (그건 {@link MasterFile} 에 있다).
 *
 * <p><b>미국은 {@link #US} 하나다.</b> 두 소스가 같은 종목을 다른 거래소로 분류해서(KIS 는 NYSE Arca ETF 를 AMS 로,
 * NH 는 일부를 BTQ 로) 거래소를 시장으로 두면 같은 종목이 두 행으로 갈라진다. 거래소는 시장이 아니라 종목 마스터의
 * {@code exchange_code} 칸(NASDAQ · NYSE …)이 든다.
 */
@Getter
@RequiredArgsConstructor
public enum StockMarket {

    // ── 국내 (KIS)
    KOSPI("KR", null, true),
    KOSDAQ("KR", null, true),
    KONEX("KR", null, true),
    KRX_IDX("KR", null, true),

    // ── 미국 — 거래소와 상관없이 하나. 거래소는 종목 마스터 exchange_code 가 든다.
    /** 미국 전체. KIS(NAS · NYS · AMS) 와 NH(NQQ · NYY · ASQ · BTQ · PNK · TXQ) 를 KIS 표기 티커로 합친다. */
    US("US", null, true),

    // ── 해외 (KIS 가 주는 시장. NH 거래소코드가 있으면 NH 원천도 이 시장으로 묶인다)
    SHS("CN", "SHC", true),
    SHI("CN", null, true),
    SZS("CN", "SHZ", true),
    SZI("CN", null, true),
    TSE("JP", "TYO", true),
    HKS("HK", "HKG", true),
    HNX("VN", "HNX", true),
    HSX("VN", "HSX", true),

    // ── 해외 (NH 만 주는 시장). KIS 와 안 겹쳐 NH 코드를 그대로 시장코드로 쓴다.
    ASX("AU", "ASX", true),
    GER("DE", "GER", true),
    LSE("GB", "LSE", true),
    JKT("ID", "JKT", true),

    // ── 마스터파일에 없는 시장. 행은 groo-sql 마이그레이션이 넣고 파일 동기화는 건드리지 않는다.
    /**
     * KRX 금시장 현물 — {@code 금 99.99_1Kg} · {@code 미니금 99.99_100g} 두 상품. 시세는 나무 금현물 API 로만 받는다.
     *
     * <p>이 행을 만드는 마스터파일이 없다({@code fileSourced=false}). 파생은 파일 출처 시장만 손대므로
     * ({@code StockMasterDeriver}) 이 시장의 행은 지워지지도 덮이지도 않는다. 종목 검색은 시장을 지정하지 않으면
     * 이 시장을 빼고 보여 준다 — 주식 검색에 금이 섞이지 않게.
     */
    KRX_GOLD("KR", null, false);

    private final String countryCode;
    /** NH 해외 마스터의 거래소코드 — NH 원천 행을 이 시장으로 묶을 때 쓴다. NH 가 안 주는 시장 · 미국(거래소가 여럿)은 null. */
    private final String nhExchangeCode;
    /** 마스터파일이 행을 만드는 시장인가. 아니면 행은 마이그레이션이 넣는다(KRX 금시장). */
    private final boolean fileSourced;

    private static final Map<String, StockMarket> BY_NH_EXCHANGE = Arrays.stream(values())
        .filter(m -> m.nhExchangeCode != null)
        .collect(Collectors.toUnmodifiableMap(m -> m.nhExchangeCode, Function.identity()));

    /** NH 거래소코드 → 시장. 미국 거래소 · 우리가 모르는 거래소면 null. */
    public static StockMarket byNhExchange(String exchangeCode) {
        return exchangeCode == null ? null : BY_NH_EXCHANGE.get(exchangeCode.trim());
    }

    /** 시장코드 문자열(자산 보유 칸 등)이 KRX 금시장인가. null · 모르는 값은 아니다. */
    public static boolean isKrxGold(String marketCode) {
        return marketCode != null && KRX_GOLD.name().equals(marketCode.trim());
    }
}
