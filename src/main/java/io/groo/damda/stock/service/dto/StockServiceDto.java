package io.groo.damda.stock.service.dto;

import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;

public class StockServiceDto {

    /** 종목 검색 결과 1건 */
    public record StockInfo(
        Long rowId,
        String countryCode,
        StockMarket marketCode,
        String exchangeCode,
        String symbol,
        String standardCode,
        String nameKr,
        String nameEn,
        StockSecurityType securityType,
        String currency
    ) {
        public static StockInfo from(StockMaster stock) {
            return new StockInfo(
                stock.getRowId(),
                stock.getCountryCode(),
                stock.getMarketCode(),
                stock.getExchangeCode(),
                stock.getSymbol(),
                stock.getStandardCode(),
                stock.getNameKr(),
                stock.getNameEn(),
                stock.getSecurityType(),
                stock.getCurrency()
            );
        }
    }
}
