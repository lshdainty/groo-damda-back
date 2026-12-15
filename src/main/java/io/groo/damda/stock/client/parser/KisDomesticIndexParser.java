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

/**
 * KIS 국내 업종지수(idxcode.mst) — 시장플래그(1) + 업종코드(4) + 업종명. 업종코드는 전 시장 유니크다.
 *
 * <p>파일 끝의 {@code 99999} 행은 이름이 빈 채움 행이라 종목도 원천도 만들지 않는다.
 */
@Component
public class KisDomesticIndexParser extends AbstractMasterFileParser {

    @Override
    public boolean supports(MasterFile file) {
        return file.getFormat() == MasterFileFormat.KIS_DOMESTIC_INDEX;
    }

    @Override
    protected List<ParsedRow> parseRows(MasterFile file, byte[] raw, Counters counters) {
        List<ParsedRow> rows = new ArrayList<>();
        for (String line : lines(raw)) {
            if (line.length() <= 5) {
                counters.skip();
                continue;
            }
            String flag = line.substring(0, 1);
            String symbol = line.substring(1, 5).trim();
            String nameKr = line.substring(5).trim();
            if (symbol.isEmpty() || nameKr.isEmpty()) {
                counters.skip();
                continue;
            }
            Map<String, String> payload = new LinkedHashMap<>();
            payload.put(KisMasterLayouts.INDEX_MARKET_FLAG, flag.trim());
            payload.put(KisMasterLayouts.INDEX_CODE, symbol);
            payload.put(KisMasterLayouts.INDEX_NAME, nameKr);
            rows.add(new ParsedRow(
                new SourceRecord(file.getMarket().name(), symbol, null, nameKr, null, null, "KRW", payload),
                InstrumentRecord.kis(file.getMarket(), symbol, null, null,
                    nameKr, null, StockSecurityType.INDEX, "KRW")));
        }
        return rows;
    }
}
