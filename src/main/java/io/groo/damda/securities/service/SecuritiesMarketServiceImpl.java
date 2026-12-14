package io.groo.damda.securities.service;

import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.cache.ExpiringCache;
import io.groo.damda.securities.service.cache.SecuritiesQuoteCache;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.service.StockMasterResolver.MarketSymbol;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@link SecuritiesMarketService} 구현 — 해석 · 선택 · 캐시.
 *
 * <p>캐시 넷(시세 · 캔들 · 환율 · 장 상태)의 키는 모두 <b>증권사 · 사용자</b>로 시작한다. 사용자마다 자기 키로 받은
 * 값이고, 탭마다 그 증권사 값을 보여야 하기 때문이다.
 */
@Slf4j
@Service
public class SecuritiesMarketServiceImpl implements SecuritiesMarketService {

    /** 환율 캐시가 담는 값 — 못 구했다는 사실도 기억한다(negative caching). */
    private record CachedFx(FxResult result, String asOf) {
    }

    /** 환율 · 장 상태 캐시 상한. 키가 사용자 × 증권사 × (통화쌍 · 시장)이라 저절로 유계지만 안전판으로 둔다. */
    private static final int SMALL_CACHE_MAX_ENTRIES = 10_000;

    private final SecuritiesGateways gateways;
    private final SecuritiesQuoteCache quoteCache;
    private final StockMasterResolver stockMasterResolver;
    private final SecuritiesCacheProperties properties;
    private final Clock clock;
    private final ExpiringCache<CandlePage> candleCache;
    private final ExpiringCache<CachedFx> fxCache;
    private final ExpiringCache<MarketStatus> marketStatusCache;

    public SecuritiesMarketServiceImpl(SecuritiesGateways gateways, SecuritiesQuoteCache quoteCache,
                                       StockMasterResolver stockMasterResolver,
                                       SecuritiesCacheProperties properties, Clock clock) {
        this.gateways = gateways;
        this.quoteCache = quoteCache;
        this.stockMasterResolver = stockMasterResolver;
        this.properties = properties;
        this.clock = clock;
        this.candleCache = new ExpiringCache<>("캔들", properties.getCandleMaxEntries(), clock);
        this.fxCache = new ExpiringCache<>("환율", SMALL_CACHE_MAX_ENTRIES, clock);
        this.marketStatusCache = new ExpiringCache<>("장 상태", SMALL_CACHE_MAX_ENTRIES, clock);
    }

    @Override
    public SecuritiesBroker valuationBroker(Long userRowId) {
        return gateways.select(userRowId, SecuritiesCapability.PRICES, null,
            g -> g.capabilities().contains(SecuritiesCapability.EXCHANGE_RATE),
            DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED).broker();
    }

    @Override
    public List<PriceQuote> getPrices(Long userRowId, List<InstrumentRef> refs, SecuritiesBroker broker) {
        return prices(userRowId, refs, broker, true);
    }

    @Override
    public List<PriceQuote> getFreshPrices(Long userRowId, List<InstrumentRef> refs, SecuritiesBroker broker) {
        return prices(userRowId, refs, broker, false);
    }

    private List<PriceQuote> prices(Long userRowId, List<InstrumentRef> refs, SecuritiesBroker broker,
                                    boolean allowStale) {
        if (refs == null || refs.isEmpty()) {
            return List.of();
        }
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.PRICES, broker);
        return quoteCache.load(gateway, userRowId, resolve(refs), allowStale).quotes();
    }

    @Override
    public ExchangeRate getExchangeRate(Long userRowId, String base, String quote, SecuritiesBroker broker) {
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.EXCHANGE_RATE, broker);
        String key = gateway.broker() + ":" + userRowId + ":" + upper(base) + ":" + upper(quote);
        CachedFx cached = fxCache.get(key);
        if (cached == null) {
            // 증권사가 던지면(토스 키 만료 등) 담지 않고 그대로 올린다 — 안내가 사라지면 사용자가 고칠 수 없다.
            FxResult result = gateway.getExchangeRate(userRowId, base, quote);
            cached = new CachedFx(result, result.rate() == null ? null : SecuritiesTimes.now(clock));
            fxCache.put(key, cached, fxTtlMillis(result));
        }
        return new ExchangeRate(base, quote, cached.result().rate(), cached.asOf());
    }

    /**
     * 환율을 기억할 시간. 성공은 설정값과 증권사가 알려 준 유효 기간 중 짧은 쪽, 실패는 짧게, 429 는 길게 —
     * 429 는 "지금 너무 많이 부른다" 라 곧 다시 치면 원인을 재현한다.
     */
    private long fxTtlMillis(FxResult result) {
        if (result.rate() != null) {
            long ttl = properties.getFxTtlSeconds() * 1000L;
            return result.validFor() == null ? ttl : Math.min(ttl, result.validFor().toMillis());
        }
        return (result.rateLimited() ? properties.getFxRateLimitTtlSeconds() : properties.getFxFailureTtlSeconds())
            * 1000L;
    }

    @Override
    public CandlePage getCandles(Long userRowId, CandleQuery query, SecuritiesBroker broker) {
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.CANDLES, broker,
            g -> g.candleIntervals().contains(query.interval()), DeskErrorCode.SECURITIES_INTERVAL_UNSUPPORTED);
        ResolvedInstrument instrument = resolve(List.of(InstrumentRef.of(query.symbol()))).get(0);

        String key = gateway.broker() + ":" + userRowId + ":" + instrument.marketCode() + ":" + instrument.symbol()
            + ":" + query.interval().getCode() + ":" + query.size() + ":" + (query.cursor() == null ? "" : query.cursor())
            + ":" + query.adjusted();
        CandlePage hit = candleCache.get(key);
        if (hit != null) {
            return hit;
        }
        CandlePage page = gateway.getCandles(userRowId, instrument, query);
        candleCache.put(key, page, properties.getCandleTtlSeconds() * 1000L);
        return page;
    }

    @Override
    public MarketStatus getMarketStatus(Long userRowId, MarketRegion region, SecuritiesBroker broker) {
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.MARKET_STATUS, broker);
        String key = gateway.broker() + ":" + userRowId + ":" + region;
        MarketStatus hit = marketStatusCache.get(key);
        if (hit != null) {
            return hit;
        }
        MarketStatus status = gateway.getMarketStatus(userRowId, region);
        marketStatusCache.put(key, status, properties.getMarketStatusTtlSeconds() * 1000L);
        return status;
    }

    /**
     * 종목 마스터 해석 — <b>질의 1회</b>로 전부 푼다(종목마다 부르면 보유 수만큼 질의가 나간다). 시장을 알면 그 시장,
     * 모르면 {@code StockMasterResolver} 우선순위로 하나를 고른다. 마스터에 없으면 버리지 않고 미해석으로 넘긴다 —
     * 토스는 심볼만으로 시세를 준다.
     */
    private List<ResolvedInstrument> resolve(List<InstrumentRef> refs) {
        List<MarketSymbol> keys = refs.stream()
            .map(r -> new MarketSymbol(r.marketCode(), r.symbol()))
            .toList();
        Map<MarketSymbol, StockMaster> resolved = stockMasterResolver.resolveAll(keys);
        List<ResolvedInstrument> instruments = new ArrayList<>(keys.size());
        for (MarketSymbol key : keys) {
            StockMaster stock = resolved.get(key);
            instruments.add(stock == null
                ? ResolvedInstrument.unresolved(key.symbol())
                : new ResolvedInstrument(stock.getMarketCode().name(), stock.getSymbol(), stock.getCountryCode(),
                    stock.getCurrency(), InstrumentKind.STOCK));
        }
        return instruments;
    }

    private static String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
