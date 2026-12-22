package io.groo.damda.stock.client.parser;

import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterFileFormat;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * NH 해외 주식({@code m_gtsstock.mst}) — 166바이트 고정 레코드.
 *
 * <p>거래소 15곳이 한 파일에 있고 {@code sStockCode} 로 갈린다. 오프셋은
 * {@link NhMasterLayouts#OVERSEAS} 가 {@code .h} 대로 들고 있다.
 *
 * <p><b>해외는 NH 가 넓다.</b> KIS 에 없는 거래소가 5곳(독일 GER · 영국 LSE · 호주 ASX ·
 * 인도네시아 JKT · 미국 장외 BTQ/PNK) 13,858종목이다. 두 소스를 어떻게 한 상장으로 묶는지는
 * 대사({@code ListingPlanner})가 정한다 — 파서는 거래소를 가리지 않고 전 행을 원천으로 옮긴다.
 *
 * <p>{@code sDecimalPoint} 는 KIS 가 안 주는 값이다 — 가격 표시 자릿수(미국 4 / 중국 2 / 일본 0~1)라
 * 없으면 화면이 반올림을 틀린다. 원천 payload 에 남고 대사가 꺼내 쓴다.
 */
@Component
public class NhOverseasParser extends AbstractMasterFileParser {

    @Override
    public boolean supports(MasterFile file) {
        return file.getFormat() == MasterFileFormat.NH_OVERSEAS;
    }

    @Override
    protected List<SourceRecord> parseRows(MasterFile file, byte[] raw, Counters counters) {
        FixedWidthLayout layout = NhMasterLayouts.OVERSEAS;
        List<SourceRecord> rows = new ArrayList<>();

        for (byte[] record : records(file, raw, layout.recordSize())) {
            Map<String, String> fields = NhMasterLayouts.payloadOf(layout, record);
            String symbol = fields.get("sSymbol").trim();
            String exchange = fields.get("sStockCode").trim();
            if (symbol.isEmpty() || exchange.isEmpty()) {
                counters.skip();
                continue;
            }
            rows.add(new SourceRecord(exchange, symbol, fields.get("sStandardCode"),
                fields.get("sKorName").trim(), fields.get("sEngName").trim(), fields.get("gIssue"),
                fields.get("gPayMoney"), fields));
        }
        return rows;
    }
}
