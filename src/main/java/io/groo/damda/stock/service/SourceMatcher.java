package io.groo.damda.stock.service;

import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.client.parser.MasterSymbols;
import io.groo.damda.stock.repository.StockMasterRepository.MatchKey;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterFileFormat;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 원천 레코드 → 지금의 종목 마스터 행. <b>새 대사 규칙</b>을 그림자로 계산한다(종목 마스터는 바꾸지 않는다).
 *
 * <p>대사 범위(scope)를 먼저 정하고 그 안에서 심볼로 찾는다.
 * <ul>
 *   <li><b>국내</b> — KOSPI · KOSDAQ · KONEX 행을 6자리 코드로. KIS 의 {@code Q} 접두사는 벗긴다.</li>
 *   <li><b>지수</b> — KIS 업종지수 · 상해/심천 지수(유형 1)는 <b>같은 시장의 지수 행</b>만 본다. 상해지수 SHI
 *       {@code 000001} 과 심천 주식 SZS {@code 000001} 이 국가(CN)로 묶으면 부딪히기 때문이다.</li>
 *   <li><b>미국</b> — KIS NAS · NYS · AMS 와 NH NQQ · NYY · ASQ · BTQ · PNK · TXQ 를 거래소와 상관없이 하나로 본다.
 *       두 소스가 같은 종목을 다른 거래소로 분류해서다(KIS 는 NYSE Arca ETF 를 AMS 로, NH 는 일부를 BTQ 로).
 *       키는 KIS 표기로 맞춘 심볼이고, 후보 중 BTQ 가 아닌 행을 먼저 고른다 — BTQ 행은 KIS 행과 겹친 중복이다.</li>
 *   <li><b>그 밖의 해외</b> — 거래소로 맞춘다(NH SHC→SHS · SHZ→SZS · TYO→TSE · HKG→HKS · HNX · HSX,
 *       NH 만 주는 ASX · GER · LSE · JKT 는 자기 시장). 국가로 맞추지 않는다.</li>
 *   <li>모르는 원천 시장 코드는 {@link SourceMatchStatus#IGNORED}.</li>
 * </ul>
 */
final class SourceMatcher {

    /** NH 해외 거래소 중 미국. TXQ 는 종목 마스터 시장이 없지만 미국 종목이라 미국 범위로 대사한다. */
    static final Set<String> NH_US_EXCHANGES = Set.of("NQQ", "NYY", "ASQ", "BTQ", "PNK", "TXQ");

    /** NH 국내 시장구분 1:코스피 4:코스닥 A:ETN. */
    private static final Set<String> NH_DOMESTIC_MARKETS = Set.of("1", "4", "A");

    private static final Set<StockMarket> KR_STOCK_MARKETS =
        EnumSet.of(StockMarket.KOSPI, StockMarket.KOSDAQ, StockMarket.KONEX);

    private static final String US = "US";

    private final Map<String, List<MatchKey>> index;

    private SourceMatcher(Map<String, List<MatchKey>> index) {
        this.index = index;
    }

    /** 종목 마스터 유효 행으로 대사 색인을 만든다. */
    static SourceMatcher of(Collection<MatchKey> rows) {
        Map<String, List<MatchKey>> index = new HashMap<>();
        for (MatchKey row : rows) {
            index.computeIfAbsent(masterKey(row), k -> new ArrayList<>(1)).add(row);
        }
        return new SourceMatcher(index);
    }

    /** 파일 하나를 대사할 때 읽어야 할 종목 마스터 국가. NH 해외는 거래소가 여럿이라 국내 빼고 전부다. */
    static Set<String> countriesFor(MasterFile file) {
        if (file.getMarket() != null) {
            return Set.of(file.getMarket().getCountryCode());
        }
        if (file.getFormat() == MasterFileFormat.NH_DOMESTIC_STOCK) {
            return Set.of("KR");
        }
        return Arrays.stream(StockMarket.values())
            .map(StockMarket::getCountryCode)
            .filter(c -> !"KR".equals(c))
            .collect(Collectors.toUnmodifiableSet());
    }

    /** 대사용 심볼 — KIS 표기 기준. KIS 국내는 접두사를 벗기고, NH 미국은 표기를 바꾼다. 나머지는 그대로. */
    static String matchSymbol(MasterFile file, SourceRecord record) {
        String symbol = record.sourceSymbol();
        return switch (file.getFormat()) {
            case KIS_DOMESTIC_STOCK -> MasterSymbols.stripDomesticPrefix(symbol);
            case NH_OVERSEAS -> NH_US_EXCHANGES.contains(record.sourceMarket())
                ? MasterSymbols.normalizeNhUs(symbol) : symbol;
            default -> symbol;
        };
    }

    /** 이 원천 행이 미국 범위인가 — 요약 집계가 미국 티커를 셀 때 쓴다. */
    static boolean isUs(MasterFile file, String sourceMarket) {
        if (file.getFormat() == MasterFileFormat.NH_OVERSEAS) {
            return NH_US_EXCHANGES.contains(sourceMarket);
        }
        return file.getMarket() != null && US.equals(file.getMarket().getCountryCode());
    }

    Result match(MasterFile file, SourceRecord record, String matchSymbol) {
        String key = sourceKey(file, record, matchSymbol);
        if (key == null) {
            return Result.IGNORED;
        }
        List<MatchKey> candidates = index.getOrDefault(key, List.of());
        // BTQ 행은 KIS 행과 겹친 중복이라 다른 후보가 있으면 뒤로 뺀다. BTQ 만 있으면 그 행이다.
        List<MatchKey> preferred = candidates.stream().filter(c -> c.market() != StockMarket.BTQ).toList();
        if (preferred.isEmpty()) {
            preferred = candidates;
        }
        if (preferred.isEmpty()) {
            return Result.UNMATCHED;
        }
        if (preferred.size() > 1) {
            return Result.AMBIGUOUS;
        }
        return new Result(preferred.get(0).rowId(), SourceMatchStatus.MATCHED);
    }

    /** 원천 행의 대사 키. null 이면 대사 대상이 아니다(모르는 원천 시장). */
    private static String sourceKey(MasterFile file, SourceRecord record, String matchSymbol) {
        String market = record.sourceMarket();
        return switch (file.getFormat()) {
            case KIS_DOMESTIC_STOCK -> "KR:" + matchSymbol;
            case KIS_DOMESTIC_INDEX -> indexKey(file.getMarket(), matchSymbol);
            case KIS_OVERSEAS -> {
                StockMarket fileMarket = file.getMarket();
                if ("1".equals(record.sourceType())) {
                    yield indexKey(fileMarket, matchSymbol);
                }
                yield US.equals(fileMarket.getCountryCode()) ? usKey(matchSymbol) : marketKey(fileMarket, matchSymbol);
            }
            case NH_DOMESTIC_STOCK -> NH_DOMESTIC_MARKETS.contains(market) ? "KR:" + matchSymbol : null;
            case NH_OVERSEAS -> {
                if (NH_US_EXCHANGES.contains(market)) {
                    yield usKey(matchSymbol);
                }
                StockMarket mapped = StockMarket.byNhExchange(market);
                yield mapped == null ? null : marketKey(mapped, matchSymbol);
            }
        };
    }

    /** 종목 마스터 행의 대사 키. NH 가 만든 미국 행(BTQ · PNK)은 NH 표기라 KIS 표기로 바꿔 넣는다. */
    private static String masterKey(MatchKey row) {
        StockMarket market = row.market();
        if (row.securityType() == StockSecurityType.INDEX) {
            return indexKey(market, row.symbol());
        }
        if (KR_STOCK_MARKETS.contains(market)) {
            return "KR:" + row.symbol();
        }
        if (US.equals(market.getCountryCode())) {
            return usKey(MasterSource.NH.name().equals(row.source())
                ? MasterSymbols.normalizeNhUs(row.symbol()) : row.symbol());
        }
        return marketKey(market, row.symbol());
    }

    private static String indexKey(StockMarket market, String symbol) {
        return "IDX:" + market.name() + ':' + symbol;
    }

    private static String usKey(String symbol) {
        return "US:" + symbol;
    }

    private static String marketKey(StockMarket market, String symbol) {
        return "MKT:" + market.name() + ':' + symbol;
    }

    /** 대사 결과 — MATCHED 일 때만 {@code stockMasterRowId} 가 있다. */
    record Result(Long stockMasterRowId, SourceMatchStatus status) {
        static final Result UNMATCHED = new Result(null, SourceMatchStatus.UNMATCHED);
        static final Result AMBIGUOUS = new Result(null, SourceMatchStatus.AMBIGUOUS);
        static final Result IGNORED = new Result(null, SourceMatchStatus.IGNORED);
    }
}
