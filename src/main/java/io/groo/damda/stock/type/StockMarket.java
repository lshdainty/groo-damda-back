package io.groo.damda.stock.type;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 종목이 상장된 시장. <b>순수한 시장 축</b>이며 파일 메타데이터는 들지 않는다
 * (그건 {@link MasterFile} 에 있다).
 *
 * <p><b>미국은 {@link #US} 하나다(2026-12-15).</b> 예전엔 KIS 거래소 코드(NAS · NYS · AMS)와 NH 만 주는
 * 장외(BTQ · PNK)로 나눴는데, 두 소스가 같은 종목을 다른 거래소로 분류해서(KIS 는 NYSE Arca ETF 를 AMS 로,
 * NH 는 일부를 BTQ 로) 같은 종목이 두 행으로 갈라졌다. 거래소는 이제 시장이 아니라 종목 마스터의
 * {@code exchange_code} 칸(NASDAQ · NYSE …)이 든다. 옛 다섯 코드는 DB 에 남아 있는 동안 읽기만 하려고 남긴다
 * — groo-sql M2 가 행을 전부 {@code US} 로 옮기고, enum 값은 PR-E 에서 지운다.
 *
 * <p>{@code owner} · {@code nhExchangeCode} 는 <b>옛 동기화 경로 전용</b>이다(PR-E 에서 지운다). 옛 경로는
 * 소유 시장에만 행을 만들고 남의 시장 레코드로는 보강만 했다. 새 경로(원천 → 대사 → 마스터)는 두 소스의 합집합으로
 * 행을 만들어 소유 · 보강을 쓰지 않는다.
 */
@Getter
@RequiredArgsConstructor
public enum StockMarket {

    // ── 국내 (KIS)
    KOSPI("KR", MasterSource.KIS, null, true),
    KOSDAQ("KR", MasterSource.KIS, null, true),
    KONEX("KR", MasterSource.KIS, null, true),
    KRX_IDX("KR", MasterSource.KIS, null, true),

    // ── 미국 — 거래소와 상관없이 하나. 거래소는 종목 마스터 exchange_code 가 든다.
    /**
     * 미국 전체. KIS(NAS · NYS · AMS) 와 NH(NQQ · NYY · ASQ · BTQ · PNK · TXQ) 를 KIS 표기 티커로 합친다.
     *
     * <p>{@code owner} 가 null 인 이유 — 옛 경로의 소유 · 보강 개념 밖에서 새 경로만 만드는 시장이다. 옛 경로는 이 시장의
     * 레코드를 만들지 않으므로 옛 경로에서는 아무 일도 하지 않는다.
     */
    US("US", null, null, true),

    // ── 해외 (KIS 가 주는 시장 — 옛 경로에서 NH 는 보강만)
    /** @deprecated 미국은 {@link #US} 하나다. DB 에 남은 행을 읽으려고만 둔다 — PR-E 에서 삭제. */
    @Deprecated
    NAS("US", MasterSource.KIS, "NQQ", true),
    /** @deprecated 미국은 {@link #US} 하나다. DB 에 남은 행을 읽으려고만 둔다 — PR-E 에서 삭제. */
    @Deprecated
    NYS("US", MasterSource.KIS, "NYY", true),
    /** @deprecated 미국은 {@link #US} 하나다. DB 에 남은 행을 읽으려고만 둔다 — PR-E 에서 삭제. */
    @Deprecated
    AMS("US", MasterSource.KIS, "ASQ", true),
    SHS("CN", MasterSource.KIS, "SHC", true),
    SHI("CN", MasterSource.KIS, null, true),
    SZS("CN", MasterSource.KIS, "SHZ", true),
    SZI("CN", MasterSource.KIS, null, true),
    TSE("JP", MasterSource.KIS, "TYO", true),
    HKS("HK", MasterSource.KIS, "HKG", true),
    HNX("VN", MasterSource.KIS, "HNX", true),
    HSX("VN", MasterSource.KIS, "HSX", true),

    // ── 해외 (NH 만 주는 시장). KIS 와 안 겹쳐 NH 코드를 그대로 시장코드로 쓴다.
    ASX("AU", MasterSource.NH, "ASX", true),
    GER("DE", MasterSource.NH, "GER", true),
    LSE("GB", MasterSource.NH, "LSE", true),
    JKT("ID", MasterSource.NH, "JKT", true),
    /** @deprecated 미국은 {@link #US} 하나다. DB 에 남은 행을 읽으려고만 둔다 — PR-E 에서 삭제. */
    @Deprecated
    BTQ("US", MasterSource.NH, "BTQ", true),
    /** @deprecated 미국은 {@link #US} 하나다. DB 에 남은 행을 읽으려고만 둔다 — PR-E 에서 삭제. */
    @Deprecated
    PNK("US", MasterSource.NH, "PNK", true),

    // ── 마스터파일에 없는 시장. 행은 groo-sql 마이그레이션이 넣고 파일 동기화는 건드리지 않는다.
    /**
     * KRX 금시장 현물 — {@code 금 99.99_1Kg} · {@code 미니금 99.99_100g} 두 상품. 시세는 나무 금현물 API 로만 받는다.
     *
     * <p>{@code owner} 가 null 인 이유 — 이 행을 만드는 마스터파일이 없다. 동기화는 레코드가 온 시장만 손대므로
     * ({@code MasterFileSynchronizer}) 이 시장의 행은 지워지지도 덮이지도 않는다. 종목 검색은 시장을 지정하지 않으면
     * 이 시장을 빼고 보여 준다 — 주식 검색에 금이 섞이지 않게.
     */
    KRX_GOLD("KR", null, null, false);

    private final String countryCode;
    /** 옛 경로 전용 — 이 시장 행을 만드는 소스. 다른 소스의 레코드는 보강만 한다. 옛 경로가 안 만드는 시장은 null. */
    private final MasterSource owner;
    /** 옛 경로 전용 — NH 해외 마스터의 거래소코드. NH 가 안 주는 시장은 null. */
    private final String nhExchangeCode;
    /** 마스터파일이 행을 만드는 시장인가. 아니면 행은 마이그레이션이 넣는다(KRX 금시장). */
    private final boolean fileSourced;

    /** 옛 미국 시장코드 — DB 에 하나라도 남아 있으면 동기화가 옛 경로로 돈다. PR-E 에서 enum 값과 함께 지운다. */
    @SuppressWarnings("deprecation")
    public static final Set<StockMarket> LEGACY_US = Set.copyOf(EnumSet.of(NAS, NYS, AMS, BTQ, PNK));

    private static final Map<String, StockMarket> BY_NH_EXCHANGE = Arrays.stream(values())
        .filter(m -> m.nhExchangeCode != null)
        .collect(Collectors.toUnmodifiableMap(m -> m.nhExchangeCode, Function.identity()));

    /** NH 거래소코드 → 시장. 우리가 모르는 거래소면 null(레코드를 버린다). */
    public static StockMarket byNhExchange(String exchangeCode) {
        return exchangeCode == null ? null : BY_NH_EXCHANGE.get(exchangeCode.trim());
    }

    /** 옛 경로 전용 — 이 시장 행을 해당 소스가 만들어도 되는가. 아니면 보강만 허용된다. */
    public boolean isOwnedBy(MasterSource source) {
        return owner != null && owner == source;
    }

    /** 옛 미국 시장코드(NAS · NYS · AMS · BTQ · PNK)인가. */
    public boolean isLegacyUs() {
        return LEGACY_US.contains(this);
    }

    /** 시장코드 문자열(자산 보유 칸 등)이 KRX 금시장인가. null · 모르는 값은 아니다. */
    public static boolean isKrxGold(String marketCode) {
        return marketCode != null && KRX_GOLD.name().equals(marketCode.trim());
    }
}
