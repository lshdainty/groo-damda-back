package io.groo.damda.securities.service;

import io.groo.core.exception.ExternalServiceException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.cache.ExpiringCache;
import io.groo.damda.securities.service.cache.SecuritiesQuoteCache;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.Orderbook;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.QuoteBundle;
import io.groo.damda.securities.service.dto.SecuritiesTrade;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.service.StockMasterResolver.MarketSymbol;
import io.groo.damda.stock.type.StockMarket;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@link SecuritiesMarketService} 구현 — 해석 · 선택 · 캐시.
 *
 * <p>캐시 여섯(시세 · 캔들 · 환율 · 장 상태 · 상세 묶음 · 종목 정보)의 키는 모두 <b>증권사 · 사용자</b>로 시작한다.
 * 사용자마다 자기 키로 받은 값이고, 탭마다 그 증권사 값을 보여야 하기 때문이다.
 *
 * <p>상세 묶음 캐시는 옛 나무 서비스 안의 상세 캐시 맵을 옮긴 것이다 — 옛 {@code /namu/kr|gb/quote} 도 여기를 지나 한
 * 벌만 남는다.
 *
 * <h2>금현물(4c)</h2>
 * 종목 마스터 시장이 {@code KRX_GOLD} 면 {@link InstrumentKind#GOLD} 로 푼다. 시세 묶음은 종류로 나눠 <b>금은 금을 주는
 * 증권사</b>({@code SecuritiesGateway#instrumentKinds()})로 보낸다 — 고르는 규칙은 주식과 같고(지정하면 그 증권사만,
 * 아니면 기본 → 다른 연결), 조건만 하나 더 붙는다. 캐시 · 유량 조절기도 주식과 같은 길이다. 상세 · 호가 · 캔들 ·
 * 체결 · 투자자 같은 한 종목 조회는 금을 아직 받지 않아 409({@code SECURITIES_FEATURE_UNSUPPORTED})로 끊는다 —
 * 그대로 두면 금 종목코드가 주식 API 로 나간다.
 */
@Slf4j
@Service
public class SecuritiesMarketServiceImpl implements SecuritiesMarketService {

    /** 환율 캐시가 담는 값 — 못 구했다는 사실도 기억한다(negative caching). */
    private record CachedFx(FxResult result, String asOf) {
    }

    /** 상세 묶음과 받은 시각 — 신선(20초)과 지난 값(10분)을 한 항목으로 가른다. */
    private record CachedBundle(QuoteBundle bundle, long fetchedAtMillis) {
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
    private final ExpiringCache<CachedBundle> quoteDetailCache;
    private final ExpiringCache<InstrumentInfo> instrumentInfoCache;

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
        this.quoteDetailCache = new ExpiringCache<>("종목 상세", properties.getQuoteDetailMaxEntries(), clock);
        this.instrumentInfoCache = new ExpiringCache<>("종목 정보", properties.getInstrumentInfoMaxEntries(), clock);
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

    /**
     * 종류별로 나눠 묻는다. 주식은 예전 그대로(고르기 실패는 그대로 던진다). 금은 금을 주는 증권사로 — 못 고르면
     * (연결 없음 403 · 금을 주는 연결이 없음 409) <b>주식이 같이 있으면 금만 빼고</b> 낸다. 금 하나 때문에 같은
     * 묶음의 주식 시세까지 잃으면 안 된다. 금만 물었으면 주식과 같은 오류를 그대로 올린다 — 화면이 "증권사를
     * 연결하세요" · "연결한 증권사에서는 볼 수 없어요" 를 가를 수 있게.
     */
    private List<PriceQuote> prices(Long userRowId, List<InstrumentRef> refs, SecuritiesBroker broker,
                                    boolean allowStale) {
        if (refs == null || refs.isEmpty()) {
            return List.of();
        }
        List<ResolvedInstrument> stocks = new ArrayList<>();
        List<ResolvedInstrument> golds = new ArrayList<>();
        for (ResolvedInstrument i : resolve(refs)) {
            (i.kind() == InstrumentKind.GOLD ? golds : stocks).add(i);
        }
        List<PriceQuote> quotes = new ArrayList<>();
        if (!stocks.isEmpty()) {
            SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.PRICES, broker);
            quotes.addAll(quoteCache.load(gateway, userRowId, stocks, allowStale).quotes());
        }
        if (!golds.isEmpty()) {
            SecuritiesGateway gateway;
            try {
                gateway = gateways.select(userRowId, SecuritiesCapability.PRICES, broker,
                    g -> g.instrumentKinds().contains(InstrumentKind.GOLD), DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
            } catch (InvalidValueException | ExternalServiceException e) {
                if (stocks.isEmpty()) {
                    throw e;
                }
                log.debug("금현물 시세 - 금을 주는 증권사가 없어 금만 뺀다: userRowId={}, broker={}, 금 {}종목",
                    userRowId, broker, golds.size());
                return quotes;
            }
            quotes.addAll(quoteCache.load(gateway, userRowId, golds, allowStale).quotes());
        }
        return quotes;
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
        ResolvedInstrument instrument = resolveOne(InstrumentRef.of(query.symbol()));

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

    // === 4b — 종목 ===

    @Override
    public QuoteBundle getQuote(Long userRowId, InstrumentRef ref, SecuritiesBroker broker) {
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.QUOTE, broker);
        ResolvedInstrument instrument = resolveOne(ref);
        String key = instrumentKey(gateway.broker(), userRowId, instrument.marketCode(), instrument.symbol());
        long freshMillis = properties.getQuoteDetailFreshSeconds() * 1000L;
        long staleMillis = properties.getQuoteStaleMaxSeconds() * 1000L;
        CachedBundle hit = quoteDetailCache.get(key);
        if (hit != null && clock.millis() - hit.fetchedAtMillis() < freshMillis) {
            return hit.bundle();
        }
        QuoteBundle bundle;
        try {
            bundle = gateway.getQuote(userRowId, instrument);
        } catch (RuntimeException e) {
            // 지난 값이라도 있으면 낸다(상세만 — 호가는 지나면 뜻이 없다). 없으면 던진다 — 삼키면 "키를 다시 연결하세요" 같은
            // 안내가 사라진다.
            if (hit != null && clock.millis() - hit.fetchedAtMillis() < staleMillis) {
                log.warn("종목 상세 - 새로 못 받아 지난 값을 낸다: broker={}, symbol={}: {}",
                    gateway.broker(), instrument.symbol(), e.getMessage());
                return hit.bundle().asStale();
            }
            throw e;
        }
        quoteDetailCache.put(key, new CachedBundle(bundle, clock.millis()), Math.max(freshMillis, staleMillis));
        if (bundle.info() != null) {
            // 같은 응답에 딸려 온 종목 정보 — 종목 정보 경로가 같은 API 를 다시 부르지 않게 채운다(경고도 이때 새로 바뀐다).
            instrumentInfoCache.put(key, bundle.info(), properties.getInstrumentInfoTtlSeconds() * 1000L);
        }
        return bundle;
    }

    @Override
    public Orderbook getOrderbook(Long userRowId, InstrumentRef ref, SecuritiesBroker broker) {
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.ORDERBOOK, broker);
        ResolvedInstrument instrument = resolveOne(ref);
        String key = instrumentKey(gateway.broker(), userRowId, instrument.marketCode(), instrument.symbol());
        CachedBundle hit = quoteDetailCache.get(key);
        if (hit != null && hit.bundle().orderbook() != null
                && clock.millis() - hit.fetchedAtMillis() < properties.getQuoteDetailFreshSeconds() * 1000L) {
            return hit.bundle().orderbook();
        }
        return gateway.getOrderbook(userRowId, instrument);
    }

    @Override
    public List<SecuritiesTrade> getTrades(Long userRowId, InstrumentRef ref, int count, SecuritiesBroker broker) {
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.TRADES, broker);
        return gateway.getTrades(userRowId, resolveOne(ref), count);
    }

    @Override
    public List<InvestorTradingDay> getInvestorTrading(Long userRowId, InstrumentRef ref, int count,
                                                       SecuritiesBroker broker) {
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.INVESTOR_TRADING, broker);
        return gateway.getInvestorTrading(userRowId, resolveOne(ref), count);
    }

    /**
     * 종목 정보 — 캐시에 없는 것만 한 번에 묻는다(토스 다건 1콜 · 나무 종목당 상세 1콜). 결과는 증권사가 돌려준 종목의
     * 시장 · 코드로 캐시에 맞춰 넣는다.
     */
    @Override
    public List<InstrumentInfo> getInstruments(Long userRowId, List<InstrumentRef> refs, SecuritiesBroker broker) {
        if (refs == null || refs.isEmpty()) {
            return List.of();
        }
        SecuritiesGateway gateway = gateways.select(userRowId, SecuritiesCapability.INSTRUMENT_INFO, broker);
        Map<String, ResolvedInstrument> byKey = new LinkedHashMap<>();
        for (ResolvedInstrument i : resolve(refs)) {
            // 금현물은 종목 정보가 없다(시세만 붙였다) — 묶음에서 빠진다(못 받은 종목과 같다).
            if (i.symbol() != null && !i.symbol().isBlank() && i.kind() != InstrumentKind.GOLD) {
                byKey.putIfAbsent(instrumentKey(gateway.broker(), userRowId, i.marketCode(), i.symbol()), i);
            }
        }
        Map<String, InstrumentInfo> found = new LinkedHashMap<>();
        List<ResolvedInstrument> misses = new ArrayList<>();
        byKey.forEach((key, instrument) -> {
            InstrumentInfo hit = instrumentInfoCache.get(key);
            if (hit != null) {
                found.put(key, hit);
            } else {
                misses.add(instrument);
            }
        });
        if (!misses.isEmpty()) {
            long ttl = properties.getInstrumentInfoTtlSeconds() * 1000L;
            for (InstrumentInfo info : gateway.getInstrumentInfo(userRowId, misses)) {
                String key = instrumentKey(gateway.broker(), userRowId, info.marketCode(), info.symbol());
                if (byKey.containsKey(key)) {
                    instrumentInfoCache.put(key, info, ttl);
                    found.put(key, info);
                }
            }
        }
        return byKey.keySet().stream().filter(found::containsKey).map(found::get).toList();
    }

    private static String instrumentKey(SecuritiesBroker broker, Long userRowId, String marketCode, String symbol) {
        return broker + ":" + userRowId + ":" + (marketCode == null ? "" : marketCode) + ":" + upper(symbol);
    }

    /**
     * 한 종목 조회용 해석. 금현물이면 409 — 상세 · 호가 · 캔들 · 체결 · 투자자는 금을 아직 받지 않는다(시세만 붙였다).
     */
    private ResolvedInstrument resolveOne(InstrumentRef ref) {
        return requireStock(resolve(List.of(ref)).get(0));
    }

    private static ResolvedInstrument requireStock(ResolvedInstrument instrument) {
        if (instrument.kind() == InstrumentKind.GOLD) {
            throw new InvalidValueException(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
        }
        return instrument;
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
                    stock.getCurrency(), kindOf(stock.getMarketCode()),
                    stock.getSecurityType() == null ? null : stock.getSecurityType().name(),
                    stock.getExchangeCode()));
        }
        return instruments;
    }

    /** 종목 종류는 시장이 정한다 — KRX 금시장이면 금현물, 나머지는 주식. */
    static InstrumentKind kindOf(StockMarket market) {
        return market == StockMarket.KRX_GOLD ? InstrumentKind.GOLD : InstrumentKind.STOCK;
    }

    private static String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
