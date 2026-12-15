package io.groo.damda.stock.service;

import io.groo.damda.stock.client.parser.MasterPayloadKeys;
import io.groo.damda.stock.repository.StockMasterSourceRepository.SourceRow;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 새 동기화 경로가 쓰는 원천 한 행의 값 — payload 에서 필요한 칸만 꺼내 두고 payload 문자열은 버린다
 * (수만 행의 JSON 을 파생이 끝날 때까지 들고 있지 않으려고).
 *
 * @param priceDecimals KIS 해외 {@code float position} · NH 해외 {@code sDecimalPoint}. 없거나 숫자가 아니면 null
 * @param nxtTradable   NH 국내 {@code nxt_yn}. 그 밖은 null
 */
record SourceFact(
    Long rowId,
    MasterFile file,
    String sourceMarket,
    String matchSymbol,
    String standardCode,
    String nameKr,
    String nameEn,
    String sourceType,
    String currency,
    Integer priceDecimals,
    Boolean nxtTradable,
    Long stockMasterRowId,
    SourceMatchStatus matchStatus
) {

    static SourceFact of(SourceRow row, ObjectMapper json) {
        Integer decimals = null;
        Boolean nxt = null;
        switch (row.masterFile().getFormat()) {
            case KIS_OVERSEAS -> decimals = toInt(field(json, row.payload(), MasterPayloadKeys.KIS_OVERSEAS_FLOAT_POSITION));
            case NH_OVERSEAS -> decimals = toInt(field(json, row.payload(), MasterPayloadKeys.NH_OVERSEAS_DECIMAL_POINT));
            case NH_DOMESTIC_STOCK -> {
                String raw = field(json, row.payload(), MasterPayloadKeys.NH_DOMESTIC_NXT);
                nxt = raw == null ? null : "Y".equals(raw);
            }
            default -> {
                // KIS 국내 · 지수는 payload 에서 더 꺼낼 칸이 없다.
            }
        }
        return new SourceFact(row.rowId(), row.masterFile(), row.sourceMarket(), row.matchSymbol(),
            blankToNull(row.standardCode()), blankToNull(row.nameKr()), blankToNull(row.nameEn()),
            blankToNull(row.sourceType()), blankToNull(row.currency()), decimals, nxt,
            row.stockMasterRowId(), row.matchStatus());
    }

    MasterSource source() {
        return file.getSource();
    }

    boolean isKis() {
        return file.getSource() == MasterSource.KIS;
    }

    private static String field(ObjectMapper json, String payload, String key) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        JsonNode node = json.readTree(payload).get(key);
        return node == null || node.isNull() ? null : blankToNull(node.asString());
    }

    private static Integer toInt(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
