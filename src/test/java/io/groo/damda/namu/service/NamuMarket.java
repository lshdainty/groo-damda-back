package io.groo.damda.namu.service;

import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.SecuritiesGateways;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.SecuritiesMarketServiceImpl;
import io.groo.damda.securities.service.cache.SecuritiesQuoteCache;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.support.TestConnections;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.stock.service.StockMasterResolver;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

/**
 * 시험용 — <b>진짜 나무 게이트웨이 + 진짜 공통 캐시 + 진짜 파사드</b>를 나무 하나만 연결한 사용자로 세워 나무 쪽 이름으로
 * 부른다. 시세 · 캔들 · 환율이 나무 서비스에서 게이트웨이 · 공통 캐시로 옮겨 가도 예전 시험이 지키던 동작(캐시 · 429 ·
 * 지난 값 · 사용자 분리)을 그대로 실제 경로로 본다.
 */
record NamuMarket(SecuritiesMarketService market) {

    static NamuMarket of(NamuHttpClient client, NamuProperties properties, StockMasterResolver resolver,
                         SecuritiesCacheProperties cache, Clock clock) {
        NamuSecuritiesGateway gateway = NamuUpstreamFixture.gateway(client, properties, clock);
        SecuritiesGateways gateways = new SecuritiesGateways(List.of(gateway), TestConnections.service(SecuritiesBroker.NAMU));
        return new NamuMarket(new SecuritiesMarketServiceImpl(gateways, new SecuritiesQuoteCache(cache, clock), resolver,
            cache, clock));
    }

    List<PriceQuote> getPrices(Long userRowId, List<InstrumentRef> refs) {
        return market.getPrices(userRowId, refs, SecuritiesBroker.NAMU);
    }

    List<PriceQuote> getFreshPrices(Long userRowId, List<InstrumentRef> refs) {
        return market.getFreshPrices(userRowId, refs, SecuritiesBroker.NAMU);
    }

    CandlePage getCandles(Long userRowId, CandleQuery query) {
        return market.getCandles(userRowId, query, SecuritiesBroker.NAMU);
    }

    BigDecimal fxRate(Long userRowId, String currency) {
        return market.getExchangeRate(userRowId, currency, "KRW", SecuritiesBroker.NAMU).rate();
    }
}
