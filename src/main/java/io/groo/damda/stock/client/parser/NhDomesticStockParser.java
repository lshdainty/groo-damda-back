package io.groo.damda.stock.client.parser;

import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterFileFormat;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * NH 국내 주식({@code m_new_stock.mst}) — 237바이트 고정 레코드.
 *
 * <p>파일 하나에 코스피·코스닥·ETN 이 섞여 있고 {@code sMarket}(1/4/A)으로 갈린다.
 * 오프셋은 {@link NhMasterLayouts#DOMESTIC_STOCK} 이 {@code .h} 대로 들고 있다.
 *
 * <p><b>여기서 얻는 건 종목이 아니라 필드다.</b> 국내는 KIS 가 상위집합이라(정규화 후 교집합
 * 4,301 = NH 전량, KIS 만 195건) NH 로 종목 수를 늘릴 일이 없다. 대신 KIS 가 안 주는
 * {@code nxt_yn}(NXT 거래 가능 여부)이 여기 있고, 그게 나무 국내시세 호출의
 * {@code market_cd}(KRX/NXT/UNT)를 정하는 유일한 근거다.
 *
 * <p>원천 레코드에는 {@code .h} 의 39필드 전부(LF 종단자만 빼고)를 담는다. 시장구분이 1/4/A 가 아닌 행도
 * 원천에는 남는다 — 상장으로 묶지 않는 것은 대사({@code ListingPlanner})가 정한다.
 */
@Component
public class NhDomesticStockParser extends AbstractMasterFileParser {

    @Override
    public boolean supports(MasterFile file) {
        return file.getFormat() == MasterFileFormat.NH_DOMESTIC_STOCK;
    }

    @Override
    protected List<SourceRecord> parseRows(MasterFile file, byte[] raw, Counters counters) {
        FixedWidthLayout layout = NhMasterLayouts.DOMESTIC_STOCK;
        List<SourceRecord> rows = new ArrayList<>();

        for (byte[] record : records(file, raw, layout.recordSize())) {
            Map<String, String> fields = NhMasterLayouts.payloadOf(layout, record);
            String symbol = fields.get("sCode").trim();
            if (symbol.isEmpty()) {
                counters.skip();
                continue;
            }
            String marketFlag = fields.get("sMarket");
            // 종목명 선두 1바이트는 지수 마커(* KOSPI200 / # 코스닥150)다. 붙은 채로 두면 검색이 안 맞는다.
            String nameKr = stripIndexMarker(fields.get("sKorName"));
            String nameEn = stripIndexMarker(fields.get("sEngName"));
            rows.add(new SourceRecord(marketFlag, symbol, null, nameKr, nameEn, null, "KRW", fields));
        }
        return rows;
    }
}
