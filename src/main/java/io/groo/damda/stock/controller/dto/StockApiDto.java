package io.groo.damda.stock.controller.dto;

import io.groo.damda.stock.service.dto.StockServiceDto;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;

public class StockApiDto {

    /** 종목 검색 결과 1건 */
    public record StockResponse(
        Long rowId,
        String countryCode,
        StockMarket marketCode,
        /**
         * 거래소 — 미국은 NASDAQ · NYSE · NYSE_AMERICAN · CBOE · OTC · TXSE, 그 밖은 {@code marketCode} 와 같은 값.
         * 아직 못 채운 행은 null(다음 동기화가 채운다).
         */
        String exchangeCode,
        String symbol,
        String standardCode,
        String nameKr,
        String nameEn,
        StockSecurityType securityType,
        String currency
    ) {
        public static StockResponse from(StockServiceDto.StockInfo info) {
            return new StockResponse(
                info.rowId(),
                info.countryCode(),
                info.marketCode(),
                info.exchangeCode(),
                info.symbol(),
                info.standardCode(),
                info.nameKr(),
                info.nameEn(),
                info.securityType(),
                info.currency()
            );
        }
    }
}
