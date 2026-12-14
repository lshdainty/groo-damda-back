package io.groo.damda.toss.service;

import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.AbstractSecuritiesGateway;
import io.groo.damda.securities.service.SecuritiesTimes;
import io.groo.damda.securities.service.cache.ExpiringCache;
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
 * <p>4a 에서 덮어쓴 기능: 시세 · 캔들 · 환율 · 장 상태. 나머지는 기본 구현(409)이다.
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
    private final Clock clock;
    private final ExpiringCache<PreviousClose> previousCloseCache;

    public TossSecuritiesGateway(TossMarketApi marketApi, TossMarketInfoApi marketInfoApi,
                                 SecuritiesCacheProperties cacheProperties, Clock clock) {
        this.marketApi = marketApi;
        this.marketInfoApi = marketInfoApi;
        this.clock = clock;
        this.previousCloseCache = new ExpiringCache<>("토스 전일 종가", cacheProperties.getPreviousCloseMaxEntries(), clock);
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
                instrument.marketCode(), null, asOf, false));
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
