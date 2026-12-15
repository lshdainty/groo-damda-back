package io.groo.damda.stock.client.parser;

import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterFileFormat;
import io.groo.damda.stock.type.StockSecurityType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * KIS 국내 주식(.mst) — 행 단위. 앞은 단축코드(9)+표준코드(12)+한글명(가변),
 * 뒤는 시장마다 길이가 다른 고정영역(tail)이며 첫 2자가 증권그룹구분코드다.
 *
 * <p>tail 의 필드 이름 · 길이는 KIS 공식 정제 스크립트를 옮긴 {@link KisMasterLayouts} 에 있다.
 * 종목 마스터는 그중 그룹코드 하나만 쓰고, 원천 레코드에는 전 필드를 담는다.
 *
 * <p>ETN 단축코드에는 {@code Q} 접두사가 붙는다("Q500061"). 벗기지 않으면 같은 종목을
 * NH 와 대사할 때 전량이 어긋난다 — 실측 373건이 통째로 "서로 없는 종목" 으로 나왔다.
 * 종목 레코드는 벗긴 코드를, 원천 레코드는 파일 그대로의 코드를 든다({@link MasterSymbols}).
 */
@Component
public class KisDomesticStockParser extends AbstractMasterFileParser {

    /** 국내 단축코드 9 + 표준코드(ISIN) 12 */
    private static final int NAME_START = 21;

    /** 증권그룹구분코드 → 정규화. ETP(EF/EN/FE)와 신주인수권·ELW(EW/SW/SR)만 가르고 나머지는 주식. */
    private static final Set<String> ETF_GROUPS = Set.of("EF", "EN", "FE");
    private static final Set<String> WARRANT_GROUPS = Set.of("EW", "SW", "SR");

    @Override
    public boolean supports(MasterFile file) {
        return file.getFormat() == MasterFileFormat.KIS_DOMESTIC_STOCK;
    }

    @Override
    protected List<ParsedRow> parseRows(MasterFile file, byte[] raw, Counters counters) {
        List<ParsedRow> rows = new ArrayList<>();
        FixedWidthLayout tailLayout = KisMasterLayouts.domesticTailOf(file);
        int tail = tailLayout.recordSize();

        for (String line : lines(raw)) {
            if (line.length() < NAME_START + tail) {
                counters.skip();
                continue;
            }
            String rawSymbol = line.substring(0, 9).trim();
            if (rawSymbol.isEmpty()) {
                counters.skip();
                continue;
            }
            String symbol = MasterSymbols.stripDomesticPrefix(rawSymbol);
            String standardCode = line.substring(9, NAME_START).trim();
            String nameKr = line.substring(NAME_START, line.length() - tail).trim();
            Map<String, String> tailFields = tailLayout.readAll(line.substring(line.length() - tail));
            // 첫 필드가 증권그룹구분코드다(코스피 스크립트는 "그룹코드" 로 부른다).
            String groupCode = tailFields.values().iterator().next();

            Map<String, String> payload = new LinkedHashMap<>();
            payload.put(KisMasterLayouts.DOMESTIC_SHORT_CODE, rawSymbol);
            payload.put(KisMasterLayouts.DOMESTIC_STANDARD_CODE, standardCode);
            payload.put(KisMasterLayouts.DOMESTIC_NAME, nameKr);
            payload.putAll(tailFields);
            SourceRecord source = new SourceRecord(file.getMarket().name(), rawSymbol, standardCode,
                nameKr, null, groupCode, "KRW", payload);

            InstrumentRecord instrument = nameKr.isEmpty() ? null
                : InstrumentRecord.kis(file.getMarket(), symbol, emptyToNull(standardCode), null,
                    nameKr, null, securityType(groupCode), "KRW");
            rows.add(new ParsedRow(source, instrument));
        }
        return rows;
    }

    private static StockSecurityType securityType(String groupCode) {
        if (ETF_GROUPS.contains(groupCode)) {
            return StockSecurityType.ETF;
        }
        if (WARRANT_GROUPS.contains(groupCode)) {
            return StockSecurityType.WARRANT;
        }
        return StockSecurityType.STOCK;
    }
}
