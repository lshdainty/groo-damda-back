package io.groo.damda.toss.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.EntityNotFoundException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.http.ContinuationPager;
import io.groo.damda.securities.service.SecuritiesNumbers;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.Holding;
import io.groo.damda.securities.service.dto.HoldingSummary;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.InstrumentWarning;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.Orderbook;
import io.groo.damda.securities.service.dto.OrderbookLevel;
import io.groo.damda.securities.service.dto.QuoteBundle;
import io.groo.damda.securities.service.dto.QuoteDetail;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.SecuritiesTrade;
import io.groo.damda.securities.service.dto.SecuritiesTransaction;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.SecuritiesOrderGroup;
import io.groo.damda.securities.type.SecuritiesOrderSide;
import io.groo.damda.securities.type.SecuritiesOrderStatus;
import io.groo.damda.securities.type.SecuritiesTransactionKind;
import io.groo.damda.toss.api.TossAccountApi;
import io.groo.damda.toss.api.TossHistoryApi;
import io.groo.damda.toss.api.TossStockApi;
import io.groo.damda.toss.api.TossTradingTrendApi;
import io.groo.damda.toss.api.dto.TossAccountApiDto;
import io.groo.damda.toss.api.dto.TossHistoryApiDto;
import io.groo.damda.toss.api.dto.TossStockApiDto;
import io.groo.damda.toss.api.dto.TossTradingTrendApiDto;
import java.util.LinkedHashMap;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.AbstractSecuritiesGateway;
import io.groo.damda.securities.service.SecuritiesTimes;
import io.groo.damda.securities.service.cache.ExpiringCache;
import io.groo.damda.securities.service.cache.SecuritiesAccountCache;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.service.dto.SecuritiesCandle;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesMarketState;
import io.groo.damda.toss.api.TossMarketApi;
import io.groo.damda.toss.api.TossMarketInfoApi;
import io.groo.damda.toss.api.dto.TossMarketApiDto;
import io.groo.damda.toss.api.dto.TossMarketInfoApiDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 토스증권 게이트웨이(L2) — 토스 L1 API 를 불러 공통 DTO 로 옮긴다. 시세 캐시는 공통 층 몫이다.
 *
 * <p>덮어쓴 기능: 시세 · 캔들 · 환율 · 장 상태(4a), 상세 · 호가 · 체결 · 투자자 · 종목 정보 · 계좌 · 보유 · 예수금 ·
 * 거래내역 · 주문 조회(4b). <b>기간 실현손익은 토스 API 에 없어</b> 기본 구현(409)이다.
 *
 * <h2>수익률은 ×100 해서 낸다</h2>
 * 토스 보유 응답의 {@code profitLoss.rate} · {@code dailyProfitLoss.rate} 는 <b>소수비율</b>이다 — openapi.json
 * (v1.2.32) 스키마 설명이 "손익률. 소수비율 (0.1077 = 10.77%)" 이고 예시값도 {@code "0.1077"} 이다. 공통 DTO 는 % 문자열이라
 * 소수점을 두 자리 옮긴다({@link SecuritiesNumbers#ratioToPercent}).
 *
 * <h2>전일 종가를 서버가 채운다</h2>
 * 토스 시세 응답엔 전일 종가가 없다. 예전엔 화면이 종목마다 캔들을 따로 불러 채웠다(웹 {@code usePrevClose(s)} ·
 * 앱 {@code prevCloseProvider}) — 종목 수만큼 차트 콜이 화면마다 나갔다. 이제 서버가 일봉을 <b>사용자 × 시장 × 종목 ×
 * 시장 날짜</b> 단위로 기억해 {@code previousClose} 를 넣는다. 그래서 차트 콜은 종목당 하루 1번이다(날이 바뀌면 다시).
 * 화면 쪽 호출을 지우는 일은 PR5 몫이다.
 */
@Slf4j
@Component
public class TossSecuritiesGateway extends AbstractSecuritiesGateway {

    /** 전일 종가를 고를 일봉 수 — 오늘 봉 · 어제 봉 + 여유 하나. 웹이 쓰던 값과 같다. */
    private static final int PREVIOUS_CLOSE_BARS = 3;

    /** 전일 종가 항목 유지 시간. 키에 시장 날짜가 들어가 날이 바뀌면 새 키를 쓴다 — 이건 걷어 낼 시점일 뿐이다. */
    private static final long PREVIOUS_CLOSE_KEEP_MILLIS = Duration.ofHours(36).toMillis();

    /** 전일 종가를 담는 값 — "못 구했다(상장 첫날)" 도 그날은 기억한다. */
    private record PreviousClose(BigDecimal value) {
    }

    /** 한 시세 묶음 안에서 차트 그룹이 유량 제한에 걸렸는가 — 걸리면 남은 종목의 일봉은 부르지 않는다. */
    private static final class ChartState {
        boolean rateLimited;
    }

    /** 장 상태 계산용 세션 한 칸. */
    private record Session(SecuritiesMarketState state, OffsetDateTime start, OffsetDateTime end) {
        boolean contains(OffsetDateTime now) {
            return start != null && end != null && !now.isBefore(start) && now.isBefore(end);
        }
    }

    /** 장 일정 하루 — 날짜 · 정규장 · 세션들. */
    private record Day(String date, String regularOpen, String regularClose, List<Session> sessions) {
    }

    private final TossMarketApi marketApi;
    private final TossMarketInfoApi marketInfoApi;
    private final TossStockApi stockApi;
    private final TossTradingTrendApi tradingTrendApi;
    private final TossAccountApi accountApi;
    private final TossHistoryApi historyApi;
    private final Clock clock;
    private final ExpiringCache<PreviousClose> previousCloseCache;
    private final SecuritiesAccountCache accountCache;

    public TossSecuritiesGateway(TossMarketApi marketApi, TossMarketInfoApi marketInfoApi, TossStockApi stockApi,
                                 TossTradingTrendApi tradingTrendApi, TossAccountApi accountApi,
                                 TossHistoryApi historyApi, SecuritiesCacheProperties cacheProperties,
                                 SecuritiesAccountCache accountCache, Clock clock) {
        this.marketApi = marketApi;
        this.marketInfoApi = marketInfoApi;
        this.stockApi = stockApi;
        this.tradingTrendApi = tradingTrendApi;
        this.accountApi = accountApi;
        this.historyApi = historyApi;
        this.clock = clock;
        this.previousCloseCache = new ExpiringCache<>("토스 전일 종가", cacheProperties.getPreviousCloseMaxEntries(), clock);
        this.accountCache = accountCache;
    }

    @Override
    public SecuritiesBroker broker() {
        return SecuritiesBroker.TOSS;
    }

    /** 주봉은 없다(토스 캔들 API 가 {@code 1m · 1d} 만 받는다). */
    @Override
    public Set<CandleInterval> candleIntervals() {
        return Set.of(CandleInterval.MINUTE_1, CandleInterval.DAY_1);
    }

    // === 시세 ===

    /**
     * 다건 1콜이다(토스 상한 200). 마스터에 없는 종목도 심볼로 묻는다 — 토스는 심볼만으로 시세를 주고, 예전에도 해석
     * 없이 물었다. 유량 제한이면 묶음 전체가 못 받은 것으로 알린다.
     */
    @Override
    public PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline) {
        List<ResolvedInstrument> askable = instruments.stream()
            .filter(i -> i.symbol() != null && !i.symbol().isBlank() && i.kind() == InstrumentKind.STOCK)
            .toList();
        if (askable.isEmpty()) {
            return PriceBatch.of(List.of());
        }
        String symbols = askable.stream().map(ResolvedInstrument::symbol).distinct().collect(Collectors.joining(","));
        List<TossMarketApiDto.PriceResponse> responses;
        try {
            responses = marketApi.getPrices(userRowId, symbols);
        } catch (BrokerRateLimitException e) {
            return new PriceBatch(List.of(), true, false, 0);
        }
        Map<String, TossMarketApiDto.PriceResponse> bySymbol = new HashMap<>();
        if (responses != null) {
            responses.stream().filter(Objects::nonNull).filter(r -> r.symbol() != null)
                .forEach(r -> bySymbol.putIfAbsent(upper(r.symbol()), r));
        }

        String asOf = SecuritiesTimes.now(clock);
        ChartState chart = new ChartState();
        List<PriceQuote> quotes = new ArrayList<>();
        int failed = 0;
        for (ResolvedInstrument instrument : askable) {
            TossMarketApiDto.PriceResponse r = bySymbol.get(upper(instrument.symbol()));
            BigDecimal price = r == null ? null : parse(r.lastPrice());
            if (price == null) {
                failed++;
                continue;
            }
            BigDecimal previousClose = previousClose(userRowId, instrument, r.currency(), deadline, chart);
            quotes.add(new PriceQuote(instrument.symbol(), price, r.currency(), previousClose,
                instrument.marketCode(), instrument.exchangeCode(), null, asOf, false));
        }
        return new PriceBatch(quotes, false, false, failed);
    }

    /**
     * 전일 종가 — 일봉 몇 개에서 <b>그 시장의 오늘이 아닌 가장 최근 봉</b>의 종가. 웹 {@code prevCloseOf} 와 같은 규칙이다:
     * 토스 캔들은 최신순이지만 순서를 가정하지 않고 시각으로 정렬하고, "오늘" 은 그 시장의 날짜로 가른다(한국 날짜로
     * 가르면 한국 새벽 · 미국 장중에 오늘 봉을 전일로 집는다). 봉이 전부 오늘 봉이면(상장 첫날) null — 오늘 봉으로 등락을
     * 지어내지 않는다.
     *
     * <p>차트 그룹이 유량 제한에 걸리면 이 묶음의 남은 종목은 일봉을 부르지 않는다(가격은 그대로 낸다). 예산이 지나도
     * 부르지 않는다. 어느 쪽이든 기억하지 않아 다음 조회가 다시 묻는다.
     */
    private BigDecimal previousClose(Long userRowId, ResolvedInstrument instrument, String currency,
                                     Deadline deadline, ChartState chart) {
        ZoneId zone = SecuritiesTimes.zoneOf(instrument.countryCode(), currency);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        String key = userRowId + ":" + instrument.marketCode() + ":" + upper(instrument.symbol()) + ":" + today;
        PreviousClose hit = previousCloseCache.get(key);
        if (hit != null) {
            return hit.value();
        }
        if (chart.rateLimited || deadline.passed(clock)) {
            return null;
        }
        try {
            TossMarketApiDto.CandlePageResponse page = marketApi.getCandles(userRowId, instrument.symbol(),
                CandleInterval.DAY_1.getCode(), PREVIOUS_CLOSE_BARS, null, null);
            BigDecimal value = previousCloseOf(page == null ? null : page.candles(), zone, today);
            previousCloseCache.put(key, new PreviousClose(value), PREVIOUS_CLOSE_KEEP_MILLIS);
            return value;
        } catch (BrokerRateLimitException e) {
            chart.rateLimited = true;
            return null;
        } catch (RuntimeException e) {
            log.debug("토스 전일 종가 - 일봉 조회 실패 symbol={}: {}", instrument.symbol(), e.getMessage());
            return null;
        }
    }

    static BigDecimal previousCloseOf(List<TossMarketApiDto.Candle> candles, ZoneId zone, LocalDate today) {
        if (candles == null) {
            return null;
        }
        return candles.stream()
            .filter(Objects::nonNull)
            .map(c -> {
                OffsetDateTime at = parseTime(c.timestamp());
                return at == null ? null : Map.entry(at, c);
            })
            .filter(Objects::nonNull)
            .sorted(Map.Entry.<OffsetDateTime, TossMarketApiDto.Candle>comparingByKey(Comparator.reverseOrder()))
            .filter(e -> !e.getKey().atZoneSameInstant(zone).toLocalDate().equals(today))
            .map(e -> parse(e.getValue().closePrice()))
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
    }

    // === 캔들 ===

    /**
     * 캔들 한 페이지. 커서는 <b>토스가 준 값을 그대로 통과시킨다</b>({@code nextBefore}) — 우리가 해석하면 토스가 형식을
     * 바꾸는 날 조용히 깨진다. 봉 순서도 토스가 준 그대로다(옛 {@code /toss/candles} 와 같은 모양).
     */
    @Override
    public CandlePage getCandles(Long userRowId, ResolvedInstrument instrument, CandleQuery query) {
        TossMarketApiDto.CandlePageResponse page = marketApi.getCandles(userRowId, instrument.symbol(),
            query.interval().getCode(), query.size(), query.cursor(), query.adjusted());
        List<SecuritiesCandle> candles = page == null || page.candles() == null ? List.of()
            : page.candles().stream().filter(Objects::nonNull)
                .map(c -> new SecuritiesCandle(c.timestamp(), c.openPrice(), c.highPrice(), c.lowPrice(),
                    c.closePrice(), c.volume(), c.currency()))
                .toList();
        return new CandlePage(candles, page == null ? null : page.nextBefore());
    }

    // === 환율 ===

    /**
     * 환율. 토스 환율은 짧게 유효하다({@code validFrom ~ validUntil}, 문서 예시 1분) — 그 끝까지만 기억하게
     * {@code validFor} 를 싣는다. 유량 제한이면 "쉬어라" 로 알리고, 다른 실패(키 만료 등)는 그대로 올린다 — 안내가
     * 사라지면 사용자가 고칠 수 없다.
     */
    @Override
    public FxResult getExchangeRate(Long userRowId, String base, String quote) {
        try {
            TossMarketInfoApiDto.ExchangeRateResponse r = marketInfoApi.getExchangeRate(userRowId, base, quote, null);
            if (r == null) {
                return FxResult.MISSING;
            }
            OffsetDateTime until = parseTime(r.validUntil());
            Duration validFor = until == null ? null : Duration.between(clock.instant(), until.toInstant());
            return FxResult.of(parse(r.rate()), validFor == null || validFor.isNegative() ? null : validFor);
        } catch (BrokerRateLimitException e) {
            return FxResult.RATE_LIMITED;
        }
    }

    // === 장 상태 ===

    /**
     * 장 상태 — 토스는 상태를 주지 않고 장 일정(세션 시각)을 준다. 지금 시각이 어느 세션 안인지로 서버가 계산한다.
     *
     * <p>전 거래일 · 오늘 · 다음 거래일의 세션을 모두 본다. 미국 장은 한국 날짜로 이틀에 걸쳐 있어(정규장 22:30 → 05:00)
     * "오늘" 하나만 보면 한국 새벽의 미국 장중을 놓친다. 어느 세션에도 없으면 오늘 첫 세션 전은 {@code BEFORE_OPEN},
     * 그 밖(장 뒤 · 휴장)은 {@code CLOSED} 다.
     */
    @Override
    public MarketStatus getMarketStatus(Long userRowId, MarketRegion region) {
        List<Day> days;
        String next;
        if (region == MarketRegion.KR) {
            TossMarketInfoApiDto.KrMarketCalendarResponse r = marketInfoApi.getKrMarketCalendar(userRowId, null);
            days = r == null ? List.of() : List.of(krDay(r.previousBusinessDay()), krDay(r.today()), krDay(r.nextBusinessDay()));
            next = r == null || r.nextBusinessDay() == null ? null : r.nextBusinessDay().date();
        } else {
            TossMarketInfoApiDto.UsMarketCalendarResponse r = marketInfoApi.getUsMarketCalendar(userRowId, null);
            days = r == null ? List.of() : List.of(usDay(r.previousBusinessDay()), usDay(r.today()), usDay(r.nextBusinessDay()));
            next = r == null || r.nextBusinessDay() == null ? null : r.nextBusinessDay().date();
        }
        return statusAt(region, days, next, OffsetDateTime.now(clock));
    }

    private MarketStatus statusAt(MarketRegion region, List<Day> days, String nextBusinessDay, OffsetDateTime now) {
        String asOf = SecuritiesTimes.format(now.toInstant());
        for (Day day : days) {
            if (day == null) {
                continue;
            }
            for (Session s : day.sessions()) {
                if (s.contains(now)) {
                    return new MarketStatus(region, s.state(), day.date(), day.regularOpen(), day.regularClose(),
                        nextBusinessDay, asOf);
                }
            }
        }
        Day today = days.size() > 1 ? days.get(1) : null;
        if (today == null) {
            return new MarketStatus(region, null, null, null, null, nextBusinessDay, asOf);
        }
        boolean beforeFirst = today.sessions().stream()
            .map(Session::start).filter(Objects::nonNull)
            .min(Comparator.naturalOrder())
            .map(now::isBefore)
            .orElse(false);
        return new MarketStatus(region, beforeFirst ? SecuritiesMarketState.BEFORE_OPEN : SecuritiesMarketState.CLOSED,
            today.date(), today.regularOpen(), today.regularClose(), nextBusinessDay, asOf);
    }

    /**
     * 국내 하루. 단일가(동시호가) 구간을 따로 뗀다 — 프리 끝 · 정규장 끝의 {@code singlePriceAuctionStartTime} 부터,
     * 애프터 앞의 {@code singlePriceAuctionEndTime} 까지. 휴장이면 {@code integrated} 가 null 이라 세션이 없다.
     */
    private static Day krDay(TossMarketInfoApiDto.KrMarketDay d) {
        if (d == null) {
            return null;
        }
        List<Session> sessions = new ArrayList<>();
        TossMarketInfoApiDto.IntegratedHour h = d.integrated();
        String regularOpen = null;
        String regularClose = null;
        if (h != null) {
            if (h.preMarket() != null) {
                split(sessions, SecuritiesMarketState.PRE, h.preMarket().startTime(),
                    h.preMarket().singlePriceAuctionStartTime(), h.preMarket().endTime());
            }
            if (h.regularMarket() != null) {
                split(sessions, SecuritiesMarketState.REGULAR, h.regularMarket().startTime(),
                    h.regularMarket().singlePriceAuctionStartTime(), h.regularMarket().endTime());
                regularOpen = h.regularMarket().startTime();
                regularClose = h.regularMarket().endTime();
            }
            if (h.afterMarket() != null) {
                OffsetDateTime start = parseTime(h.afterMarket().startTime());
                OffsetDateTime auctionEnd = parseTime(h.afterMarket().singlePriceAuctionEndTime());
                OffsetDateTime end = parseTime(h.afterMarket().endTime());
                if (auctionEnd != null) {
                    sessions.add(new Session(SecuritiesMarketState.SINGLE_PRICE, start, auctionEnd));
                }
                sessions.add(new Session(SecuritiesMarketState.AFTER, auctionEnd != null ? auctionEnd : start, end));
            }
        }
        return new Day(d.date(), regularOpen, regularClose, sessions);
    }

    /** 세션 하나를 본 구간 + 끝의 단일가 구간으로 나눈다(단일가 시각이 없으면 통째로 본 구간). */
    private static void split(List<Session> sessions, SecuritiesMarketState state, String start, String auctionStart,
                              String end) {
        OffsetDateTime s = parseTime(start);
        OffsetDateTime a = parseTime(auctionStart);
        OffsetDateTime e = parseTime(end);
        if (a == null) {
            sessions.add(new Session(state, s, e));
            return;
        }
        sessions.add(new Session(state, s, a));
        sessions.add(new Session(SecuritiesMarketState.SINGLE_PRICE, a, e));
    }

    private static Day usDay(TossMarketInfoApiDto.UsMarketDay d) {
        if (d == null) {
            return null;
        }
        List<Session> sessions = new ArrayList<>();
        if (d.dayMarket() != null) {
            sessions.add(session(SecuritiesMarketState.DAYTIME, d.dayMarket().startTime(), d.dayMarket().endTime()));
        }
        if (d.preMarket() != null) {
            sessions.add(session(SecuritiesMarketState.PRE, d.preMarket().startTime(), d.preMarket().endTime()));
        }
        if (d.regularMarket() != null) {
            sessions.add(session(SecuritiesMarketState.REGULAR, d.regularMarket().startTime(), d.regularMarket().endTime()));
        }
        if (d.afterMarket() != null) {
            sessions.add(session(SecuritiesMarketState.AFTER, d.afterMarket().startTime(), d.afterMarket().endTime()));
        }
        return new Day(d.date(),
            d.regularMarket() == null ? null : d.regularMarket().startTime(),
            d.regularMarket() == null ? null : d.regularMarket().endTime(), sessions);
    }

    private static Session session(SecuritiesMarketState state, String start, String end) {
        return new Session(state, parseTime(start), parseTime(end));
    }

    // === 상세 · 호가 · 체결 · 투자자 · 종목 정보(4b) ===

    /** 토스 체결 조회 상한(문서 50). */
    private static final int TRADES_MAX = 50;
    /** 토스 투자자별 매매동향 상한(문서 100). */
    private static final int INVESTOR_MAX = 100;
    /** 토스 거래내역 · 주문 목록 한 페이지 상한(문서 100). */
    private static final int HISTORY_PAGE_MAX = 100;

    /**
     * 상세 시세 — 현재가({@code getPrices}) + 상하한가({@code getPriceLimit}) + 전일 종가(시세와 같은 일봉 캐시). 토스 시세엔
     * 이름 · 시고저 · 거래량 · 장 상태가 없어 그 칸은 null 이다. 호가는 따로 받는 API 라 묶음에 싣지 않는다.
     */
    @Override
    public QuoteBundle getQuote(Long userRowId, ResolvedInstrument instrument) {
        String symbol = instrument.symbol();
        List<TossMarketApiDto.PriceResponse> prices = marketApi.getPrices(userRowId, symbol);
        TossMarketApiDto.PriceResponse p = prices == null ? null : prices.stream()
            .filter(Objects::nonNull)
            .filter(r -> r.symbol() != null && upper(r.symbol()).equals(upper(symbol)))
            .findFirst().orElse(null);
        TossMarketApiDto.PriceLimitResponse limit = marketApi.getPriceLimit(userRowId, symbol);
        String currency = p != null && p.currency() != null ? p.currency()
            : limit != null && limit.currency() != null ? limit.currency() : instrument.currency();
        BigDecimal price = p == null ? null : parse(p.lastPrice());
        BigDecimal previousClose = price == null ? null : previousClose(userRowId, instrument, currency,
            new Deadline(Long.MAX_VALUE), new ChartState());
        QuoteDetail quote = new QuoteDetail(symbol, instrument.marketCode(), instrument.exchangeCode(), null, currency,
            SecuritiesNumbers.text(price), SecuritiesNumbers.text(previousClose), null, null, null, null,
            limit == null ? null : limit.upperLimitPrice(), limit == null ? null : limit.lowerLimitPrice(),
            null, SecuritiesTimes.now(clock), false);
        return new QuoteBundle(quote, null);
    }

    @Override
    public Orderbook getOrderbook(Long userRowId, ResolvedInstrument instrument) {
        TossMarketApiDto.OrderbookResponse r = marketApi.getOrderbook(userRowId, instrument.symbol());
        if (r == null) {
            return null;
        }
        return new Orderbook(r.timestamp(), r.currency(), levels(r.asks()), levels(r.bids()));
    }

    private static List<OrderbookLevel> levels(List<TossMarketApiDto.OrderbookEntry> entries) {
        return entries == null ? List.of() : entries.stream().filter(Objects::nonNull)
            .map(e -> new OrderbookLevel(e.price(), e.volume())).toList();
    }

    /** 최근 체결 — 토스가 준 순서(최신이 먼저) 그대로. 0 이하면 {@code count} 를 싣지 않아 토스 기본 건수다. */
    @Override
    public List<SecuritiesTrade> getTrades(Long userRowId, ResolvedInstrument instrument, int count) {
        List<TossMarketApiDto.Trade> trades = marketApi.getTrades(userRowId, instrument.symbol(),
            count <= 0 ? null : Math.min(count, TRADES_MAX));
        return trades == null ? List.of() : trades.stream().filter(Objects::nonNull)
            .map(t -> new SecuritiesTrade(t.price(), t.volume(), t.timestamp(), t.currency())).toList();
    }

    /**
     * 투자자별 매매동향(순매수 주). <b>국내 종목만</b> — 토스는 다른 시장을 400 으로 답하고 그게 502 가 된다. 마스터가
     * 해외라고 하면 상류를 부르지 않는다. 마스터에 없으면 국내로 보고 부른다(예전과 같다).
     */
    @Override
    public List<InvestorTradingDay> getInvestorTrading(Long userRowId, ResolvedInstrument instrument, int count) {
        if (instrument.isResolved() && !instrument.isDomestic()) {
            return List.of();
        }
        TossTradingTrendApiDto.StockInvestorTradingResponse res = tradingTrendApi.getStockInvestorTrading(userRowId,
            instrument.symbol(), count <= 0 ? null : Math.min(count, INVESTOR_MAX), null);
        if (res == null || res.records() == null) {
            return List.of();
        }
        return res.records().stream().filter(Objects::nonNull)
            .map(r -> new InvestorTradingDay(r.date(),
                r.individual() == null ? null : r.individual().netBuyVolume(),
                r.foreigner() == null ? null : r.foreigner().netBuyVolume(),
                r.institution() == null ? null : r.institution().netBuyVolume()))
            .toList();
    }

    /**
     * 종목 기본 정보 — 다건 1콜({@code getStocks}) + 종목마다 매수 유의사항({@code getStockWarnings}). 토스엔 업종 ·
     * 시가총액이 없어 null 이다. 거래정지는 국내 종목의 {@code krxTradingSuspended} 다(해외는 null — 모르는 것을 "정상"
     * 으로 말하지 않는다).
     */
    @Override
    public List<InstrumentInfo> getInstrumentInfo(Long userRowId, List<ResolvedInstrument> instruments) {
        Map<String, ResolvedInstrument> bySymbol = new LinkedHashMap<>();
        instruments.stream().filter(i -> i.symbol() != null && !i.symbol().isBlank())
            .forEach(i -> bySymbol.putIfAbsent(upper(i.symbol()), i));
        if (bySymbol.isEmpty()) {
            return List.of();
        }
        String symbols = bySymbol.values().stream().map(ResolvedInstrument::symbol).collect(Collectors.joining(","));
        List<TossStockApiDto.StockInfo> stocks = stockApi.getStocks(userRowId, symbols);
        if (stocks == null) {
            return List.of();
        }
        List<InstrumentInfo> infos = new ArrayList<>();
        for (TossStockApiDto.StockInfo s : stocks) {
            if (s == null || s.symbol() == null) {
                continue;
            }
            ResolvedInstrument asked = bySymbol.get(upper(s.symbol()));
            List<TossStockApiDto.StockWarning> warnings = stockApi.getStockWarnings(userRowId, s.symbol());
            TossStockApiDto.KrMarketDetail kr = s.koreanMarketDetail();
            infos.add(new InstrumentInfo(asked == null ? s.symbol() : asked.symbol(),
                asked == null ? null : asked.marketCode(), asked == null ? null : asked.exchangeCode(), s.name(), s.securityType(), s.currency(), null,
                s.listDate(), s.sharesOutstanding(), null, kr == null ? null : kr.krxTradingSuspended(),
                warnings == null ? List.of() : warnings.stream().filter(Objects::nonNull)
                    .map(w -> new InstrumentWarning(w.warningType(), w.exchange(), w.startDate(), w.endDate()))
                    .toList()));
        }
        return infos;
    }

    // === 계좌 · 보유 · 예수금 · 거래내역 · 주문(4b) ===

    /**
     * 계좌 목록. 이후 조회의 {@code accountId} 는 {@code accountSeq} 를 문자열로 바꾼 것이다.
     *
     * <p>공통 계좌 목록 캐시를 지난다 — 토스 ACCOUNT 그룹은 초당 1건이라, 기본 계좌를 정하려는 목록 조회가 한 화면에서
     * 셋 겹치면 셋째가 자리를 못 얻어 502 가 났다. {@link #resolveAccountSeq} 도 이 메서드를 쓴다.
     */
    @Override
    public List<SecuritiesAccount> getAccounts(Long userRowId) {
        return accountCache.load(SecuritiesBroker.TOSS, userRowId, () -> fetchAccounts(userRowId));
    }

    private List<SecuritiesAccount> fetchAccounts(Long userRowId) {
        List<TossAccountApiDto.Account> accounts = accountApi.getAccounts(userRowId);
        return accounts == null ? List.of() : accounts.stream().filter(Objects::nonNull)
            .map(a -> new SecuritiesAccount(SecuritiesBroker.TOSS,
                a.accountSeq() == null ? null : String.valueOf(a.accountSeq()), a.accountNo(), a.accountType(), null))
            .toList();
    }

    /**
     * 조회에 쓸 {@code accountSeq}. 주면 숫자인지만 본다 — 남의 계좌인지는 토스가 본인 키로 가린다(목록을 한 번 더
     * 부르지 않는다). 안 주면 첫 계좌(캐시된 목록에서), 계좌가 없으면 null.
     */
    Long resolveAccountSeq(Long userRowId, String accountId) {
        if (accountId != null && !accountId.isBlank()) {
            try {
                return Long.parseLong(accountId.trim());
            } catch (NumberFormatException e) {
                throw new InvalidValueException(DeskErrorCode.SECURITIES_ACCOUNT_NOT_FOUND, e);
            }
        }
        // accountId 는 fetchAccounts 가 accountSeq(Long)를 문자열로 바꾼 것이라 다시 숫자로 읽힌다.
        return getAccounts(userRowId).stream()
            .map(SecuritiesAccount::accountId)
            .filter(Objects::nonNull)
            .findFirst().map(Long::parseLong).orElse(null);
    }

    /**
     * 보유 전체. 종목은 거래 통화 기준, 통화별 요약은 토스의 통화별 합(krw · usd)이다. 요약의 수익률은 토스가 통화별로
     * 주지 않아(토스의 {@code rate} 는 원화 환산 전체 기준) 그 통화의 손익 ÷ 매입으로 서버가 계산한다.
     */
    @Override
    public HoldingsOverview getHoldings(Long userRowId, String accountId) {
        Long seq = resolveAccountSeq(userRowId, accountId);
        String asOf = SecuritiesTimes.now(clock);
        if (seq == null) {
            return new HoldingsOverview(SecuritiesBroker.TOSS, null, List.of(), List.of(), null, asOf);
        }
        TossAccountApiDto.HoldingsOverview o = accountApi.getHoldings(userRowId, seq, null);
        List<Holding> items = o == null || o.items() == null ? List.of() : o.items().stream()
            .filter(Objects::nonNull).map(TossSecuritiesGateway::holding).toList();
        List<HoldingSummary> byCurrency = new ArrayList<>();
        if (o != null) {
            for (String currency : items.stream().map(Holding::currency).filter(Objects::nonNull).distinct().toList()) {
                byCurrency.add(summary(o, currency, (int) items.stream().filter(h -> currency.equals(h.currency())).count()));
            }
        }
        return new HoldingsOverview(SecuritiesBroker.TOSS, String.valueOf(seq), items, byCurrency, null, asOf);
    }

    private static Holding holding(TossAccountApiDto.HoldingsItem i) {
        TossAccountApiDto.MarketValue mv = i.marketValue();
        TossAccountApiDto.ProfitLoss pl = i.profitLoss();
        TossAccountApiDto.DailyProfitLoss dpl = i.dailyProfitLoss();
        TossAccountApiDto.Cost cost = i.cost();
        return new Holding(i.symbol(), null, i.name(), InstrumentKind.STOCK, i.currency(), i.quantity(), null,
            i.averagePurchasePrice(), i.lastPrice(),
            mv == null ? null : mv.purchaseAmount(), mv == null ? null : mv.amount(),
            pl == null ? null : pl.amount(), pl == null ? null : SecuritiesNumbers.ratioToPercent(pl.rate()),
            dpl == null ? null : dpl.amount(), dpl == null ? null : SecuritiesNumbers.ratioToPercent(dpl.rate()),
            cost == null ? null : cost.commission(), cost == null ? null : cost.tax());
    }

    /** 토스 요약의 통화별 합 하나. 일간 수익률은 전일 평가(평가 - 일간 손익) 대비다. */
    private static HoldingSummary summary(TossAccountApiDto.HoldingsOverview o, String currency, int count) {
        String purchase = pick(o.totalPurchaseAmount(), currency);
        String eval = o.marketValue() == null ? null : pick(o.marketValue().amount(), currency);
        String profit = o.profitLoss() == null ? null : pick(o.profitLoss().amount(), currency);
        String daily = o.dailyProfitLoss() == null ? null : pick(o.dailyProfitLoss().amount(), currency);
        BigDecimal dailyValue = SecuritiesNumbers.decimal(daily);
        return new HoldingSummary(currency, purchase, eval, profit,
            SecuritiesNumbers.percent(SecuritiesNumbers.decimal(profit), SecuritiesNumbers.decimal(purchase)),
            daily,
            SecuritiesNumbers.percent(dailyValue,
                SecuritiesNumbers.minus(SecuritiesNumbers.decimal(eval), dailyValue)),
            count);
    }

    private static String pick(TossAccountApiDto.Price price, String currency) {
        if (price == null) {
            return null;
        }
        return switch (currency) {
            case "KRW" -> price.krw();
            case "USD" -> price.usd();
            default -> null;
        };
    }

    /**
     * 예수금 — 토스는 매수 가능 금액(현금 기반)만 준다. 그래서 {@code orderable} 만 차고 나머지는 null 이다.
     * 통화는 {@code KRW} · {@code USD} 만 받는다.
     */
    @Override
    public CashBalance getCash(Long userRowId, String accountId, String currency) {
        String cur = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        if (!"KRW".equals(cur) && !"USD".equals(cur)) {
            throw new InvalidValueException(DeskErrorCode.SECURITIES_CURRENCY_UNSUPPORTED);
        }
        Long seq = resolveAccountSeq(userRowId, accountId);
        String asOf = SecuritiesTimes.now(clock);
        if (seq == null) {
            return new CashBalance(SecuritiesBroker.TOSS, null, cur, null, null, null, null, asOf);
        }
        TossAccountApiDto.BuyingPowerResponse r = accountApi.getBuyingPower(userRowId, seq, cur);
        return new CashBalance(SecuritiesBroker.TOSS, String.valueOf(seq),
            r == null || r.currency() == null ? cur : r.currency(), null, null,
            r == null ? null : r.cashBuyingPower(), null, asOf);
    }

    /**
     * 거래내역 한 페이지 — 커서는 토스가 준 {@code nextCursor} 를 그대로 통과시킨다. 기간은 결제일 기준이다(토스 문서).
     * 거래일은 토스가 주지 않아 처리 시각({@code transactionTime})의 날짜를 쓴다 — 미결제는 그것도 없어 null 이다.
     */
    @Override
    public CursorResponse<SecuritiesTransaction> getTransactions(Long userRowId, TransactionQuery query) {
        int size = pageSize(query.size());
        Long seq = resolveAccountSeq(userRowId, query.accountId());
        if (seq == null) {
            return CursorResponse.of(List.of(), size, false, (String) null);
        }
        TossHistoryApiDto.PaginatedTransactionResponse page = historyApi.getTransactions(userRowId, seq, null,
            isoDate(query.from()), isoDate(query.to()), query.cursor(), size);
        List<SecuritiesTransaction> items = page == null || page.transactions() == null ? List.of()
            : page.transactions().stream().filter(Objects::nonNull).map(TossSecuritiesGateway::transaction).toList();
        String next = page == null ? null : ContinuationPager.nextCursor(page.nextCursor(), page.hasNext());
        return CursorResponse.of(items, size, next != null, next);
    }

    private static SecuritiesTransaction transaction(TossHistoryApiDto.Transaction t) {
        OffsetDateTime at = parseTime(t.transactionTime());
        boolean cancellation = Boolean.TRUE.equals(t.isCancellation());
        // 취소 내역은 원거래를 되돌리는 줄이다 — 매수 · 매도로 두면 손익을 두 번 센다. 원문에 취소 표시를 남기고 OTHER.
        return new SecuritiesTransaction(at == null ? null : at.toLocalDate().toString(), t.settlementDate(),
            cancellation ? SecuritiesTransactionKind.OTHER : transactionKind(t.transactionType()),
            cancellation ? t.transactionType() + ":CANCELLATION" : t.transactionType(),
            t.symbol(), null, t.currency(), t.quantity(), t.filledPrice(), t.amount(), t.commission(), t.tax(),
            t.netAmount(), t.exchangeRate(), t.settled());
    }

    /**
     * 토스 {@code transactionType}(openapi.json v1.2.32 {@code TransactionType} enum 11개) → 공통 종류. 문서가 "unknown
     * enum 값을 허용하라" 고 하므로 모르는 값은 {@link SecuritiesTransactionKind#OTHER} 다.
     */
    static SecuritiesTransactionKind transactionKind(String raw) {
        if (raw == null) {
            return SecuritiesTransactionKind.OTHER;
        }
        return switch (raw.trim()) {
            case "BUY" -> SecuritiesTransactionKind.BUY;
            case "SELL" -> SecuritiesTransactionKind.SELL;
            case "SECURITIES_TRANSFER_IN" -> SecuritiesTransactionKind.TRANSFER_IN;
            case "SECURITIES_TRANSFER_OUT" -> SecuritiesTransactionKind.TRANSFER_OUT;
            case "DEPOSIT" -> SecuritiesTransactionKind.DEPOSIT;
            case "WITHDRAWAL" -> SecuritiesTransactionKind.WITHDRAWAL;
            case "EXCHANGE_IN" -> SecuritiesTransactionKind.FX_IN;
            case "EXCHANGE_OUT" -> SecuritiesTransactionKind.FX_OUT;
            case "DIVIDEND" -> SecuritiesTransactionKind.DIVIDEND;
            case "INTEREST" -> SecuritiesTransactionKind.INTEREST;
            case "FEE" -> SecuritiesTransactionKind.FEE;
            default -> SecuritiesTransactionKind.OTHER;
        };
    }

    /**
     * 주문 목록 한 페이지. 토스는 {@code status}(OPEN · CLOSED)가 필수다. 묶음을 안 주면 <b>첫 페이지에 OPEN 전부 +
     * CLOSED 첫 페이지</b>를 싣고 다음 페이지부터는 CLOSED 만 따라간다 — OPEN 은 토스가 페이지 없이 전부 주고 커서를
     * 무시하기 때문이다. 커서는 CLOSED 의 {@code nextCursor} 를 그대로 통과시킨다.
     */
    @Override
    public CursorResponse<SecuritiesOrder> getOrders(Long userRowId, String accountId, OrderQuery query) {
        int size = pageSize(query.size());
        Long seq = resolveAccountSeq(userRowId, accountId);
        if (seq == null) {
            return CursorResponse.of(List.of(), size, false, (String) null);
        }
        String from = isoDate(query.from());
        String to = isoDate(query.to());
        List<SecuritiesOrder> items = new ArrayList<>();
        String next = null;
        boolean wantOpen = query.status() != SecuritiesOrderGroup.CLOSED && query.cursor() == null;
        boolean wantClosed = query.status() != SecuritiesOrderGroup.OPEN;
        if (wantOpen) {
            TossHistoryApiDto.PaginatedOrderResponse open = historyApi.getOrders(userRowId, seq,
                SecuritiesOrderGroup.OPEN.name(), null, from, to, null, null);
            items.addAll(orders(open));
        }
        if (wantClosed) {
            TossHistoryApiDto.PaginatedOrderResponse closed = historyApi.getOrders(userRowId, seq,
                SecuritiesOrderGroup.CLOSED.name(), null, from, to, query.cursor(), size);
            items.addAll(orders(closed));
            next = closed == null ? null : ContinuationPager.nextCursor(closed.nextCursor(), closed.hasNext());
        }
        return CursorResponse.of(items, size, next != null, next);
    }

    @Override
    public SecuritiesOrder getOrder(Long userRowId, String accountId, String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new EntityNotFoundException(DeskErrorCode.SECURITIES_ORDER_NOT_FOUND);
        }
        Long seq = resolveAccountSeq(userRowId, accountId);
        if (seq == null) {
            throw new EntityNotFoundException(DeskErrorCode.SECURITIES_ORDER_NOT_FOUND);
        }
        TossHistoryApiDto.Order o = historyApi.getOrder(userRowId, seq, orderId.trim());
        if (o == null) {
            throw new EntityNotFoundException(DeskErrorCode.SECURITIES_ORDER_NOT_FOUND);
        }
        return order(o);
    }

    private static List<SecuritiesOrder> orders(TossHistoryApiDto.PaginatedOrderResponse page) {
        return page == null || page.orders() == null ? List.of()
            : page.orders().stream().filter(Objects::nonNull).map(TossSecuritiesGateway::order).toList();
    }

    private static SecuritiesOrder order(TossHistoryApiDto.Order o) {
        TossHistoryApiDto.OrderExecution e = o.execution();
        return new SecuritiesOrder(o.orderId(), o.orderedAt(), o.symbol(), null, o.currency(), side(o.side()),
            o.orderType(), orderStatus(o.status()), o.status(), o.quantity(), o.price(),
            e == null ? null : e.filledQuantity(), e == null ? null : e.averageFilledPrice(),
            e == null ? null : e.filledAmount(), e == null ? null : e.commission(), e == null ? null : e.tax(),
            e == null ? null : e.filledAt(), o.canceledAt());
    }

    private static SecuritiesOrderSide side(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.trim()) {
            case "BUY" -> SecuritiesOrderSide.BUY;
            case "SELL" -> SecuritiesOrderSide.SELL;
            default -> null;
        };
    }

    /** 토스 {@code OrderStatus} → 공통. 정정 · 취소 대기는 아직 살아 있는 주문이라 PENDING 이다. */
    static SecuritiesOrderStatus orderStatus(String raw) {
        if (raw == null) {
            return SecuritiesOrderStatus.OTHER;
        }
        return switch (raw.trim()) {
            case "PENDING", "PENDING_CANCEL", "PENDING_REPLACE" -> SecuritiesOrderStatus.PENDING;
            case "PARTIAL_FILLED" -> SecuritiesOrderStatus.PARTIAL_FILLED;
            case "FILLED" -> SecuritiesOrderStatus.FILLED;
            case "CANCELED" -> SecuritiesOrderStatus.CANCELED;
            case "REPLACED" -> SecuritiesOrderStatus.REPLACED;
            case "REJECTED" -> SecuritiesOrderStatus.REJECTED;
            default -> SecuritiesOrderStatus.OTHER;
        };
    }

    private static int pageSize(int size) {
        return size <= 0 ? HISTORY_PAGE_MAX : Math.min(size, HISTORY_PAGE_MAX);
    }

    private static String isoDate(LocalDate date) {
        return date == null ? null : date.toString();
    }

    // === 공용 ===

    private static OffsetDateTime parseTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim());
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** 토스는 가격을 문자열로 준다. 형식이 어긋나면 그 값만 버린다. */
    private static BigDecimal parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("토스 숫자 파싱 실패: {}", raw);
            return null;
        }
    }

    private static String upper(String symbol) {
        return symbol.trim().toUpperCase(Locale.ROOT);
    }
}
