package io.groo.damda.stock.service;

import io.groo.core.type.YNType;
import io.groo.damda.stock.client.parser.MasterSecurityTypes;
import io.groo.damda.stock.domain.StockMasterValues;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterFileFormat;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 새 동기화 경로의 대사 — 두 소스의 활성 원천 행을 <b>상장 하나</b>로 묶고 칸별 정본 규칙으로 종목 마스터 한 행의 값을 정한다.
 * DB 를 보지 않는 순수 계산이라 따로 둔다.
 *
 * <h2>상장 키 — (우리 시장, 대사 심볼)</h2>
 * <ul>
 *   <li><b>미국</b> — KIS NAS · NYS · AMS 와 NH NQQ · NYY · ASQ · BTQ · PNK · TXQ 를 {@link StockMarket#US} 하나로.
 *       심볼은 KIS 표기({@code match_symbol} — NH {@code BRK.B} → {@code BRK/B})</li>
 *   <li><b>국내 주식</b> — KIS 코스피 · 코스닥 · 코넥스와 NH 국내(1 · 4 · A)를 6자리 코드로. 시장은 KIS 가 정하고,
 *       KIS 에 없을 때만 NH 시장구분(1 · A → KOSPI, 4 → KOSDAQ)을 쓴다 — 두 소스가 시장을 다르게 말해도 행이 둘로
 *       갈라지지 않게</li>
 *   <li><b>국내 업종지수</b> — {@code KRX_IDX} 끼리</li>
 *   <li><b>그 밖의 해외</b> — 거래소별(KIS 파일 시장 · NH SHC→SHS · SHZ→SZS · TYO→TSE · HKG→HKS · HNX · HSX).
 *       지수는 KIS 지수 파일(SHI · SZI)의 시장끼리. NH 만 주는 시장(ASX · GER · LSE · JKT)은 자기 시장</li>
 *   <li>모르는 원천 시장(NH 의 처음 보는 거래소 · 국내 시장구분)은 묶지 않는다 — IGNORED</li>
 * </ul>
 * 심볼 비교는 대소문자를 가리지 않는다 — DB 콜레이션({@code utf8mb4_unicode_ci})이 유니크 키를 그렇게 본다.
 *
 * <h2>칸별 정본</h2>
 * <ul>
 *   <li>한글명 — 국내는 KIS. 해외는 NH 한글명에 한글이 있으면 NH, 없으면 KIS 한글명(한글이 있을 때), 그것도 없으면 영문명
 *       (KIS → NH). 출처는 {@code name_source} 에 KIS · NH · EN 으로 남긴다</li>
 *   <li>영문명 — KIS, 없으면 NH. NH 영문명은 모음을 뺀 약칭(GENERL MOTOR ORD)이라 뒤로 둔다.
 *       KIS 국내 파일엔 영문명이 없어 국내는 사실상 NH 다</li>
 *   <li>거래소 — 미국은 NH 거래소(NQQ→NASDAQ · NYY→NYSE · ASQ→NYSE_AMERICAN · BTQ→CBOE · PNK→OTC · TXQ→TXSE),
 *       NH 가 없으면 KIS(NAS→NASDAQ · NYS→NYSE · AMS→NYSE_AMERICAN). 그 밖은 시장코드 그대로</li>
 *   <li>유형 — KIS 4종. KIS 가 없는 상장은 NH 를 4종으로 접는다({@link MasterSecurityTypes})</li>
 *   <li>ISIN — 국내는 KIS, 해외는 NH</li>
 *   <li>통화 — KIS, 없으면 NH</li>
 *   <li>가격 자릿수 — NH, 없으면 KIS 해외 {@code float position}</li>
 *   <li>NXT 거래 가능 — NH</li>
 * </ul>
 * 한글명(대체 포함)이나 통화를 끝내 못 정한 상장은 만들 수 없어(NOT NULL) 그 원천을 IGNORED 로 둔다.
 */
final class ListingPlanner {

    static final String NAME_SOURCE_EN = "EN";

    /** NH 미국 거래소 → 거래소 코드. 순서가 우선순위다 — 한 상장에 NH 행이 둘 이상이면 앞의 것을 대표로 쓴다(BTQ 가 맨 뒤). */
    private static final Map<String, String> NH_US_EXCHANGE = orderedMap(
        "NQQ", "NASDAQ",
        "NYY", "NYSE",
        "ASQ", "NYSE_AMERICAN",
        "TXQ", "TXSE",
        "PNK", "OTC",
        "BTQ", "CBOE");

    /** KIS 미국 파일 → 거래소 코드. NH 가 그 상장을 안 줄 때만 쓴다. */
    private static final Map<MasterFile, String> KIS_US_EXCHANGE = new EnumMap<>(Map.of(
        MasterFile.KIS_NAS, "NASDAQ",
        MasterFile.KIS_NYS, "NYSE",
        MasterFile.KIS_AMS, "NYSE_AMERICAN"));

    private static final String US = "US";
    private static final String KR = "KR";

    private ListingPlanner() {}

    /** 상장 하나 — 정한 값과 그 상장으로 묶인 원천 행(파일 순). */
    record Listing(StockMasterValues values, List<SourceFact> sources) {
    }

    /**
     * @param listings 시장별 상장 — 시장마다 심볼 대소문자 무시 유일
     * @param ignored  묶지 못한 원천 행
     */
    record Plan(Map<StockMarket, List<Listing>> listings, List<SourceFact> ignored) {
        List<Listing> listingsOf(StockMarket market) {
            return listings.getOrDefault(market, List.of());
        }
    }

    static Plan plan(List<SourceFact> facts) {
        // KIS 국내가 말하는 시장 — NH 국내 행의 시장을 여기서 먼저 찾는다.
        Map<String, StockMarket> kisDomesticMarket = new LinkedHashMap<>();
        for (SourceFact fact : facts) {
            if (fact.file().getFormat() == MasterFileFormat.KIS_DOMESTIC_STOCK) {
                kisDomesticMarket.putIfAbsent(upper(fact.matchSymbol()), fact.file().getMarket());
            }
        }

        Map<String, List<SourceFact>> groups = new LinkedHashMap<>();
        Map<String, StockMarket> groupMarket = new LinkedHashMap<>();
        List<SourceFact> ignored = new ArrayList<>();
        for (SourceFact fact : sorted(facts)) {
            StockMarket market = marketOf(fact, kisDomesticMarket);
            if (market == null || fact.matchSymbol() == null) {
                ignored.add(fact);
                continue;
            }
            String key = market.name() + ':' + upper(fact.matchSymbol());
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(fact);
            groupMarket.putIfAbsent(key, market);
        }

        Map<StockMarket, List<Listing>> listings = new EnumMap<>(StockMarket.class);
        groups.forEach((key, sources) -> {
            StockMasterValues values = valuesOf(groupMarket.get(key), sources);
            if (values == null) {
                ignored.addAll(sources);
                return;
            }
            listings.computeIfAbsent(values.market(), m -> new ArrayList<>()).add(new Listing(values, List.copyOf(sources)));
        });
        return new Plan(listings, ignored);
    }

    /** 원천 행이 속할 우리 시장. 모르면 null. */
    static StockMarket marketOf(SourceFact fact, Map<String, StockMarket> kisDomesticMarket) {
        MasterFile file = fact.file();
        return switch (file.getFormat()) {
            case KIS_DOMESTIC_STOCK, KIS_DOMESTIC_INDEX -> file.getMarket();
            case KIS_OVERSEAS -> US.equals(file.getMarket().getCountryCode()) ? StockMarket.US : file.getMarket();
            case NH_DOMESTIC_STOCK -> {
                StockMarket nh = switch (fact.sourceMarket() == null ? "" : fact.sourceMarket()) {
                    case "1", "A" -> StockMarket.KOSPI;
                    case "4" -> StockMarket.KOSDAQ;
                    default -> null;
                };
                yield nh == null ? null : kisDomesticMarket.getOrDefault(upper(fact.matchSymbol()), nh);
            }
            case NH_OVERSEAS -> {
                if (NH_US_EXCHANGE.containsKey(fact.sourceMarket())) {
                    yield StockMarket.US;
                }
                StockMarket mapped = StockMarket.byNhExchange(fact.sourceMarket());
                // 옛 미국 코드로 풀리는 거래소는 위에서 다 걸렀다 — 여기 오면 미국 밖이다.
                yield mapped == null || mapped.isLegacyUs() ? null : mapped;
            }
        };
    }

    /** 상장 하나의 값. 한글명(대체 포함)이나 통화를 못 정하면 null. */
    static StockMasterValues valuesOf(StockMarket market, List<SourceFact> sources) {
        List<SourceFact> kis = sources.stream().filter(SourceFact::isKis).toList();
        List<SourceFact> nh = sources.stream().filter(s -> !s.isKis()).toList();
        boolean us = market == StockMarket.US;
        boolean domestic = KR.equals(market.getCountryCode());
        SourceFact nhPrimary = us ? primaryNhUs(nh) : first(nh);
        SourceFact kisPrimary = first(kis);

        String nameEn = firstNonNull(kisPrimary, nhPrimary, SourceFact::nameEn);
        String[] name = domestic ? domesticName(kisPrimary, nhPrimary, nameEn) : overseasName(kisPrimary, nhPrimary, nameEn);
        String currency = firstNonNull(kisPrimary, nhPrimary, SourceFact::currency);
        if (name == null || currency == null) {
            return null;
        }
        String standardCode = domestic
            ? (kisPrimary != null ? kisPrimary.standardCode() : null)
            : (nhPrimary != null ? nhPrimary.standardCode() : null);
        YNType nxt = nhPrimary == null || nhPrimary.nxtTradable() == null ? null
            : (nhPrimary.nxtTradable() ? YNType.Y : YNType.N);
        String symbol = (kisPrimary != null ? kisPrimary : nhPrimary).matchSymbol();

        return new StockMasterValues(
            market,
            symbol,
            standardCode,
            name[0],
            name[1],
            nameEn,
            kisPrimary != null ? kisType(kisPrimary) : nhType(nhPrimary),
            currency,
            exchangeOf(market, kis, nhPrimary),
            firstNonNull(nhPrimary, kisPrimary, SourceFact::priceDecimals),
            nxt,
            (kisPrimary != null ? MasterSource.KIS : MasterSource.NH).name());
    }

    /** 국내 한글명 — KIS, 없으면 NH, 그것도 없으면 영문명. */
    private static String[] domesticName(SourceFact kis, SourceFact nh, String nameEn) {
        if (kis != null && kis.nameKr() != null) {
            return new String[] {kis.nameKr(), MasterSource.KIS.name()};
        }
        if (nh != null && nh.nameKr() != null) {
            return new String[] {nh.nameKr(), MasterSource.NH.name()};
        }
        return nameEn == null ? null : new String[] {nameEn, NAME_SOURCE_EN};
    }

    /**
     * 해외 한글명 — NH 한글명에 한글이 있으면 NH, 없으면 KIS 한글명(한글이 있을 때), 그것도 없으면 영문명(KIS → NH).
     * 영문명도 없으면 한글이 없더라도 남은 한글명 칸(NH → KIS)을 쓴다 — 행을 못 만드는 것보다 낫다.
     */
    private static String[] overseasName(SourceFact kis, SourceFact nh, String nameEn) {
        if (nh != null && hasHangul(nh.nameKr())) {
            return new String[] {nh.nameKr(), MasterSource.NH.name()};
        }
        if (kis != null && hasHangul(kis.nameKr())) {
            return new String[] {kis.nameKr(), MasterSource.KIS.name()};
        }
        if (nameEn != null) {
            return new String[] {nameEn, NAME_SOURCE_EN};
        }
        if (nh != null && nh.nameKr() != null) {
            return new String[] {nh.nameKr(), MasterSource.NH.name()};
        }
        if (kis != null && kis.nameKr() != null) {
            return new String[] {kis.nameKr(), MasterSource.KIS.name()};
        }
        return null;
    }

    private static String exchangeOf(StockMarket market, List<SourceFact> kis, SourceFact nhPrimary) {
        if (market != StockMarket.US) {
            return market.name();
        }
        if (nhPrimary != null) {
            return NH_US_EXCHANGE.get(nhPrimary.sourceMarket());
        }
        return kis.stream().map(s -> KIS_US_EXCHANGE.get(s.file())).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private static StockSecurityType kisType(SourceFact kis) {
        return switch (kis.file().getFormat()) {
            case KIS_DOMESTIC_STOCK -> MasterSecurityTypes.kisDomestic(kis.sourceType());
            case KIS_DOMESTIC_INDEX -> StockSecurityType.INDEX;
            default -> MasterSecurityTypes.kisOverseas(kis.sourceType());
        };
    }

    private static StockSecurityType nhType(SourceFact nh) {
        return switch (nh.file().getFormat()) {
            case NH_DOMESTIC_STOCK -> MasterSecurityTypes.nhDomestic(nh.sourceMarket());
            default -> MasterSecurityTypes.nhOverseas(nh.sourceType());
        };
    }

    /** NH 미국 행이 둘 이상이면 거래소 우선순위로 하나 — 같은 순위면 앞의 행. */
    private static SourceFact primaryNhUs(List<SourceFact> nh) {
        List<String> order = List.copyOf(NH_US_EXCHANGE.keySet());
        return nh.stream()
            .min(Comparator.comparingInt(s -> order.indexOf(s.sourceMarket())))
            .orElse(null);
    }

    static boolean hasHangul(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if ((c >= '가' && c <= '힣') || (c >= 'ᄀ' && c <= 'ᇿ') || (c >= '㄰' && c <= '㆏')) {
                return true;
            }
        }
        return false;
    }

    /** 파일 선언 순(KIS 가 앞) → 원천 행 순. 같은 입력이면 같은 대표 · 같은 값이 나오게. */
    private static List<SourceFact> sorted(List<SourceFact> facts) {
        return facts.stream()
            .sorted(Comparator.comparing(SourceFact::file).thenComparing(SourceFact::rowId,
                Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
    }

    private static <T> T firstNonNull(SourceFact first, SourceFact second, Function<SourceFact, T> getter) {
        T value = first == null ? null : getter.apply(first);
        if (value != null) {
            return value;
        }
        return second == null ? null : getter.apply(second);
    }

    private static SourceFact first(List<SourceFact> facts) {
        return facts.isEmpty() ? null : facts.get(0);
    }

    static String upper(String symbol) {
        return symbol == null ? null : symbol.trim().toUpperCase(Locale.ROOT);
    }

    private static Map<String, String> orderedMap(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }
}
