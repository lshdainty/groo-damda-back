package io.groo.damda.support.stock;

import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.domain.StockMasterValues;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;

/** 테스트용 종목 마스터 행 — 운영과 같은 {@link StockMaster#derive} 로 만든다. 거래소 · 한글명 출처 · NH 칸은 비운다. */
public final class StockMasterFixtures {

    private StockMasterFixtures() {}

    public static StockMaster stock(StockMarket market, String symbol, String standardCode, String nameKr, String nameEn,
                                    StockSecurityType securityType, String currency) {
        return StockMaster.derive(new StockMasterValues(market, symbol, standardCode, nameKr, null, nameEn,
            securityType, currency, null, null, null));
    }
}
