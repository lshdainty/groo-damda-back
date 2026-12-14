package io.groo.damda.securities.service.dto;

import java.util.List;

/**
 * 종목 기본 정보(4b).
 *
 * @param marketCap  시가총액 — 거래 통화 기준 문자열
 * @param warnings   투자 경고. 없으면 빈 목록
 */
public record InstrumentInfo(
        String symbol,
        String marketCode,
        String name,
        String securityType,
        String currency,
        String sector,
        String listingDate,
        String sharesOutstanding,
        String marketCap,
        Boolean tradingSuspended,
        List<InstrumentWarning> warnings
) {

    public InstrumentInfo {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
