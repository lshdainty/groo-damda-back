package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 종목 기본 정보.
 *
 * @param marketCap  시가총액 — 거래 통화 기준 문자열
 * @param warnings   투자 경고. 없으면 빈 목록
 */
@Schema(name = "SecuritiesInstrumentInfo")
public record InstrumentInfo(
        String symbol,
        String marketCode,
        /** stock_master 거래소 — 미국은 NASDAQ · NYSE …, 그 밖은 시장코드와 같은 값. 모르면 null. */
        String exchangeCode,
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
