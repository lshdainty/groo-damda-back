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
 * KIS 해외(.cod) — 탭 구분 24컬럼. 종목 마스터가 쓰는 컬럼: 심볼(4), 실시간심볼(5), 한글명(6), 영문명(7),
 * 종목유형(8, 1:지수/2:주식/3:ETP/4:워런트), 통화(9). 원천 레코드에는 24컬럼 전부를 이름과 함께 담는다
 * ({@link KisMasterLayouts#OVERSEAS_COLUMNS}).
 *
 * <p>고정폭이 아니라 구분자 포맷이라 {@link FixedWidthLayout} 을 쓰지 않는다. 끝 컬럼이 비어도 자리를 지키도록
 * {@code split} 에 음수 한도를 준다 — 기본 {@code split} 은 끝의 빈 컬럼을 버려 컬럼 수가 줄어든다.
 */
@Component
public class KisOverseasParser extends AbstractMasterFileParser {

    private static final int MIN_COLUMNS = 10;

    @Override
    public boolean supports(MasterFile file) {
        return file.getFormat() == MasterFileFormat.KIS_OVERSEAS;
    }

    @Override
    protected List<ParsedRow> parseRows(MasterFile file, byte[] raw, Counters counters) {
        List<ParsedRow> rows = new ArrayList<>();
        for (String line : lines(raw)) {
            String[] cols = line.split("\t", -1);
            if (cols.length < MIN_COLUMNS) {
                counters.skip();
                continue;
            }
            String symbol = cols[4].trim();
            if (symbol.isEmpty()) {
                counters.skip();
                continue;
            }
            String rawNameKr = cols[6].trim();
            String nameEn = cols[7].trim();
            String type = cols[8].trim();
            String currency = cols[9].trim();
            SourceRecord source = new SourceRecord(file.getMarket().name(), symbol, null,
                rawNameKr, nameEn, type, currency, payload(cols));

            // 한글명이 비면 영문명으로 채운다. name_kr 이 NOT NULL 이고 검색 기본 표기라서다.
            String nameKr = rawNameKr.isEmpty() ? nameEn : rawNameKr;
            InstrumentRecord instrument = nameKr.isEmpty() ? null
                : InstrumentRecord.kis(file.getMarket(), symbol, null,
                    emptyToNull(cols[5].trim()), nameKr, emptyToNull(nameEn), securityType(type), currency);
            rows.add(new ParsedRow(source, instrument));
        }
        return rows;
    }

    /** 24컬럼을 이름과 함께. 컬럼이 모자라면 빈 값, 넘치면 {@code column25} … 로 이름 없이라도 남긴다. */
    private static Map<String, String> payload(String[] cols) {
        List<String> names = KisMasterLayouts.OVERSEAS_COLUMNS;
        Map<String, String> payload = new LinkedHashMap<>();
        for (int i = 0; i < Math.max(names.size(), cols.length); i++) {
            String name = i < names.size() ? names.get(i) : "column" + (i + 1);
            payload.put(name, i < cols.length ? cols[i].trim() : "");
        }
        return payload;
    }

    private static StockSecurityType securityType(String code) {
        return switch (code) {
            case "1" -> StockSecurityType.INDEX;
            case "3" -> StockSecurityType.ETF;
            case "4" -> StockSecurityType.WARRANT;
            default -> StockSecurityType.STOCK;
        };
    }
}
