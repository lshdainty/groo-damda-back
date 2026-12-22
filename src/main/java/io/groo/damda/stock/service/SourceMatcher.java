package io.groo.damda.stock.service;

import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.client.parser.MasterSymbols;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterFileFormat;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;

import java.util.Set;

/**
 * 원천 행의 <b>대사 심볼</b>과 미국 범위 판정. 원천 동기화가 {@code match_symbol} 을 적을 때와 대사 요약이 미국 티커를 셀 때 쓴다.
 *
 * <p>대사 심볼은 KIS 표기 기준이다 — KIS 국내 ETN 의 {@code Q} 접두사는 벗기고, NH 미국은 표기를 KIS 로 바꾼다
 * ({@code BRK.B} → {@code BRK/B}). 상장으로 묶는 실제 대사는 {@link ListingPlanner} 가 한다.
 */
final class SourceMatcher {

    /** NH 해외 거래소 중 미국. 거래소와 상관없이 {@link StockMarket#US} 하나로 묶인다. */
    static final Set<String> NH_US_EXCHANGES = Set.of("NQQ", "NYY", "ASQ", "BTQ", "PNK", "TXQ");

    private SourceMatcher() {}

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
        return file.getMarket() == StockMarket.US;
    }

    /** 원천 행의 대사 결과 — 원천 동기화는 기존 행의 값을 그대로 들고 가고, 새 행은 {@link #UNMATCHED} 로 넣는다. */
    record Result(Long stockMasterRowId, SourceMatchStatus status) {
        static final Result UNMATCHED = new Result(null, SourceMatchStatus.UNMATCHED);
    }
}
