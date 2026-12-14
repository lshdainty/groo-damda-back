package io.groo.damda.toss.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.toss.api.TossAccountApi;
import io.groo.damda.toss.api.TossIndicatorApi;
import io.groo.damda.toss.api.TossMarketApi;
import io.groo.damda.toss.api.TossMarketInfoApi;
import io.groo.damda.toss.api.TossRankingApi;
import io.groo.damda.toss.api.TossStockApi;
import io.groo.damda.toss.api.TossTradingTrendApi;
import io.groo.damda.toss.api.dto.TossAccountApiDto;
import io.groo.damda.toss.api.dto.TossIndicatorApiDto;
import io.groo.damda.toss.api.dto.TossMarketApiDto;
import io.groo.damda.toss.api.dto.TossMarketInfoApiDto;
import io.groo.damda.toss.api.dto.TossRankingApiDto;
import io.groo.damda.toss.api.dto.TossStockApiDto;
import io.groo.damda.toss.api.dto.TossTradingTrendApiDto;
import io.groo.damda.toss.dto.TossAccountDto;
import io.groo.damda.toss.dto.TossIndicatorDto;
import io.groo.damda.toss.dto.TossMarketDto;
import io.groo.damda.toss.dto.TossMarketInfoDto;
import io.groo.damda.toss.dto.TossRankingDto;
import io.groo.damda.toss.dto.TossStockDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Function;

/**
 * {@link TossQueryService} 구현. 토스 L1 API(문서와 1:1 원본 DTO)를 불러 {@code /api/v1/toss/**} 의
 * 응답 DTO({@code toss.dto.*})로 옮긴다.
 *
 * <p><b>응답 모양을 바꾸지 않는다.</b> 이 경로는 웹 · 앱이 지금 쓰고 있어(L3 이전은 PR5 몫) 필드 이름 · 타입 ·
 * null 이 예전과 같아야 한다 — 예전에는 토스 JSON 을 이 DTO 에 바로 역직렬화했고, 지금은 원본 DTO 를 거쳐
 * 같은 이름의 필드만 옮긴다. 원본에만 있는 필드(예: 투자자 동향의 {@code otherCorporation})는 싣지 않는다.
 * 상류가 {@code result} 를 비워 보내면(null) 예전처럼 null 을 그대로 돌려준다.
 */
@Service
@RequiredArgsConstructor
public class TossQueryServiceImpl implements TossQueryService {

    private final TossMarketApi marketApi;
    private final TossStockApi stockApi;
    private final TossRankingApi rankingApi;
    private final TossIndicatorApi indicatorApi;
    private final TossMarketInfoApi marketInfoApi;
    private final TossAccountApi accountApi;
    private final TossTradingTrendApi tradingTrendApi;
    private final StockMasterResolver stockMasterResolver;

    /** 토스 candles count 상한(min:1 max:200). 한 페이지 최대 크기. */
    private static final int TOSS_CANDLE_MAX = 200;

    // === Market Data ===

    @Override
    public TossMarketDto.OrderbookResponse getOrderbook(Long userRowId, String symbol) {
        return toOrderbook(marketApi.getOrderbook(userRowId, symbol));
    }

    @Override
    public List<TossMarketDto.PriceResponse> getPrices(Long userRowId, String symbols) {
        return mapList(marketApi.getPrices(userRowId, symbols),
                p -> new TossMarketDto.PriceResponse(p.symbol(), p.timestamp(), p.lastPrice(), p.currency()));
    }

    @Override
    public List<TossMarketDto.Trade> getTrades(Long userRowId, String symbol, Integer count) {
        return mapList(marketApi.getTrades(userRowId, symbol, count),
                t -> new TossMarketDto.Trade(t.price(), t.volume(), t.timestamp(), t.currency()));
    }

    @Override
    public TossMarketDto.PriceLimitResponse getPriceLimits(Long userRowId, String symbol) {
        TossMarketApiDto.PriceLimitResponse r = marketApi.getPriceLimit(userRowId, symbol);
        return r == null ? null
                : new TossMarketDto.PriceLimitResponse(r.timestamp(), r.upperLimitPrice(), r.lowerLimitPrice(), r.currency());
    }

    @Override
    public CursorResponse<TossMarketDto.Candle> getCandles(Long userRowId, String symbol, String interval, Integer size, String cursor, Boolean adjusted) {
        // 주봉("1w")은 나무 전용(N1-가 "5년") — 토스 상류에 보내면 알 수 없는 오류가 되므로 먼저 거절한다.
        if (interval != null && "1w".equalsIgnoreCase(interval.trim())) {
            throw new InvalidValueException(DeskErrorCode.SECURITIES_INTERVAL_UNSUPPORTED);
        }
        int pageSize = (size == null || size <= 0) ? TOSS_CANDLE_MAX : Math.min(size, TOSS_CANDLE_MAX);
        // 커서 = 직전 페이지의 nextBefore. 토스는 before 파라미터로 더 과거 페이지를 가리킨다.
        String before = (cursor != null && !cursor.isBlank()) ? cursor : null;

        TossMarketApiDto.CandlePageResponse page =
                marketApi.getCandles(userRowId, symbol, interval, pageSize, before, adjusted);

        List<TossMarketDto.Candle> candles = (page == null || page.candles() == null) ? List.of()
                : page.candles().stream().map(c -> new TossMarketDto.Candle(c.timestamp(), c.openPrice(),
                        c.highPrice(), c.lowPrice(), c.closePrice(), c.volume(), c.currency())).toList();
        String nextBefore = page == null ? null : page.nextBefore();
        boolean hasNext = nextBefore != null && !nextBefore.isBlank();
        // 토스 nextBefore -> CursorResponse.meta.nextCursor (forward-only, 시간 역방향). 수동 of 로 트리밍 없이 그대로 매핑.
        return CursorResponse.of(candles, pageSize, hasNext, nextBefore);
    }

    // === Stock Info ===

    @Override
    public List<TossStockDto.StockInfo> getStocks(Long userRowId, String symbols) {
        return mapList(stockApi.getStocks(userRowId, symbols), TossQueryServiceImpl::toStockInfo);
    }

    @Override
    public List<TossStockDto.StockWarning> getStockWarnings(Long userRowId, String symbol) {
        return mapList(stockApi.getStockWarnings(userRowId, symbol),
                w -> new TossStockDto.StockWarning(w.warningType(), w.exchange(), w.startDate(), w.endDate()));
    }

    // === Rankings ===

    @Override
    public TossRankingDto.RankingResponse getRankings(Long userRowId, String type, String marketCountry,
                                                      String duration, Boolean excludeInvestmentCaution, Integer count) {
        TossRankingApiDto.RankingResponse r = rankingApi.getRankings(userRowId, type, marketCountry, duration,
                excludeInvestmentCaution, count);
        return r == null ? null : new TossRankingDto.RankingResponse(r.rankedAt(),
                mapList(r.rankings(), TossQueryServiceImpl::toRankingItem));
    }

    // === Market Indicators ===

    @Override
    public List<TossIndicatorDto.IndicatorPriceResponse> getMarketIndicatorPrices(Long userRowId, String symbols) {
        return mapList(indicatorApi.getMarketIndicatorPrices(userRowId, symbols),
                p -> new TossIndicatorDto.IndicatorPriceResponse(p.symbol(), p.timestamp(), p.lastPrice()));
    }

    @Override
    public CursorResponse<TossIndicatorDto.IndicatorCandle> getMarketIndicatorCandles(Long userRowId, String symbol,
                                                                                      String interval, Integer size, String cursor) {
        int pageSize = (size == null || size <= 0) ? TOSS_CANDLE_MAX : Math.min(size, TOSS_CANDLE_MAX);
        String before = (cursor != null && !cursor.isBlank()) ? cursor : null;

        TossIndicatorApiDto.MarketIndicatorCandlePageResponse page =
                indicatorApi.getMarketIndicatorCandles(userRowId, symbol, interval, pageSize, before);

        List<TossIndicatorDto.IndicatorCandle> candles = (page == null || page.candles() == null) ? List.of()
                : page.candles().stream().map(c -> new TossIndicatorDto.IndicatorCandle(c.timestamp(),
                        c.openPrice(), c.highPrice(), c.lowPrice(), c.closePrice(), c.volume())).toList();
        String nextBefore = page == null ? null : page.nextBefore();
        boolean hasNext = nextBefore != null && !nextBefore.isBlank();
        return CursorResponse.of(candles, pageSize, hasNext, nextBefore);
    }

    // === Market Info ===

    @Override
    public TossMarketInfoDto.ExchangeRateResponse getExchangeRate(Long userRowId, String baseCurrency, String quoteCurrency, String dateTime) {
        TossMarketInfoApiDto.ExchangeRateResponse r =
                marketInfoApi.getExchangeRate(userRowId, baseCurrency, quoteCurrency, dateTime);
        return r == null ? null : new TossMarketInfoDto.ExchangeRateResponse(r.baseCurrency(), r.quoteCurrency(),
                r.rate(), r.midRate(), r.basisPoint(), r.rateChangeType(), r.validFrom(), r.validUntil());
    }

    @Override
    public TossMarketInfoDto.KrMarketCalendarResponse getKrMarketCalendar(Long userRowId, String date) {
        TossMarketInfoApiDto.KrMarketCalendarResponse r = marketInfoApi.getKrMarketCalendar(userRowId, date);
        return r == null ? null : new TossMarketInfoDto.KrMarketCalendarResponse(
                toKrDay(r.today()), toKrDay(r.previousBusinessDay()), toKrDay(r.nextBusinessDay()));
    }

    @Override
    public TossMarketInfoDto.UsMarketCalendarResponse getUsMarketCalendar(Long userRowId, String date) {
        TossMarketInfoApiDto.UsMarketCalendarResponse r = marketInfoApi.getUsMarketCalendar(userRowId, date);
        return r == null ? null : new TossMarketInfoDto.UsMarketCalendarResponse(
                toUsDay(r.today()), toUsDay(r.previousBusinessDay()), toUsDay(r.nextBusinessDay()));
    }

    // === Account / Asset ===

    @Override
    public List<TossAccountDto.Account> getAccounts(Long userRowId) {
        // 계좌목록은 키 주인 본인 계좌 → 사용자 개인 토큰(계좌 헤더 없음)
        return mapList(accountApi.getAccounts(userRowId),
                a -> new TossAccountDto.Account(a.accountNo(), a.accountSeq(), a.accountType()));
    }

    @Override
    public TossAccountDto.HoldingsOverview getHoldings(Long userRowId, Long accountSeq, String symbol) {
        // 보유주식은 본인 계좌 → 사용자 개인 토큰 + X-Tossinvest-Account
        return toHoldings(accountApi.getHoldings(userRowId, accountSeq, symbol));
    }

    // === 13b-0 · 투자자별 · 주문 가능 · 수수료 ===

    /** 토스 investor-trading count 상한. */
    private static final int TOSS_INVESTOR_MAX = 100;

    @Override
    public List<InvestorTradingDay> getInvestorTrading(Long userRowId, String symbol, Integer count) {
        // 국내 종목만 지원한다 — 토스는 다른 시장을 400 unsupported-market 으로 답하고 그게 502 가 된다.
        // 나무와 같은 판정으로 마스터 국가가 KR 이 아니면 상류를 부르지 않고 빈 목록을 돌려준다.
        StockMaster master = stockMasterResolver.resolve((StockMarket) null, symbol).orElse(null);
        if (master != null && !"KR".equals(master.getCountryCode())) {
            return List.of();
        }
        Integer capped = (count != null && count > 0) ? Math.min(count, TOSS_INVESTOR_MAX) : null;
        TossTradingTrendApiDto.StockInvestorTradingResponse res =
                tradingTrendApi.getStockInvestorTrading(userRowId, symbol, capped, null);
        if (res == null || res.records() == null) {
            return List.of();
        }
        return res.records().stream()
                .map(r -> new InvestorTradingDay(r.date(),
                        r.individual() == null ? null : r.individual().netBuyVolume(),
                        r.foreigner() == null ? null : r.foreigner().netBuyVolume(),
                        r.institution() == null ? null : r.institution().netBuyVolume()))
                .toList();
    }

    @Override
    public TossAccountDto.BuyingPower getBuyingPower(Long userRowId, Long accountSeq, String currency) {
        if (!"KRW".equals(currency) && !"USD".equals(currency)) {
            throw new InvalidValueException(DeskErrorCode.INVALID_PARAMETER_VALUE);
        }
        TossAccountApiDto.BuyingPowerResponse r = accountApi.getBuyingPower(userRowId, accountSeq, currency);
        return r == null ? null : new TossAccountDto.BuyingPower(r.currency(), r.cashBuyingPower());
    }

    @Override
    public List<TossAccountDto.Commission> getCommissions(Long userRowId, Long accountSeq) {
        return mapList(accountApi.getCommissions(userRowId, accountSeq),
                c -> new TossAccountDto.Commission(c.marketCountry(), c.commissionRate(), c.startDate(), c.endDate()));
    }

    // === 원본 → 응답 DTO 옮기기 (같은 이름 필드만, null 은 null 로) ===

    /** 목록이 null 이면 null 그대로 — 예전에도 {@code result} 가 비면 null 이 나갔다. */
    private static <A, B> List<B> mapList(List<A> source, Function<A, B> f) {
        return source == null ? null : source.stream().map(a -> a == null ? null : f.apply(a)).toList();
    }

    private static TossMarketDto.OrderbookResponse toOrderbook(TossMarketApiDto.OrderbookResponse r) {
        if (r == null) {
            return null;
        }
        Function<TossMarketApiDto.OrderbookEntry, TossMarketDto.OrderbookEntry> entry =
                e -> new TossMarketDto.OrderbookEntry(e.price(), e.volume());
        return new TossMarketDto.OrderbookResponse(r.timestamp(), r.currency(),
                mapList(r.asks(), entry), mapList(r.bids(), entry));
    }

    private static TossStockDto.StockInfo toStockInfo(TossStockApiDto.StockInfo s) {
        TossStockApiDto.KrMarketDetail d = s.koreanMarketDetail();
        TossStockDto.KrMarketDetail detail = d == null ? null : new TossStockDto.KrMarketDetail(
                d.liquidationTrading(), d.nxtSupported(), d.krxTradingSuspended(), d.nxtTradingSuspended());
        return new TossStockDto.StockInfo(s.symbol(), s.name(), s.englishName(), s.isinCode(), s.market(),
                s.securityType(), s.isCommonShare(), s.status(), s.currency(), s.listDate(), s.delistDate(),
                s.sharesOutstanding(), s.leverageFactor(), detail);
    }

    private static TossRankingDto.RankingItem toRankingItem(TossRankingApiDto.RankingItem i) {
        TossRankingApiDto.RankingPrice p = i.price();
        return new TossRankingDto.RankingItem(i.rank(), i.symbol(), i.currency(),
                p == null ? null : new TossRankingDto.RankingPrice(p.lastPrice(), p.basePrice(), p.changeRate()),
                i.tradingVolume(), i.tradingAmount());
    }

    private static TossMarketInfoDto.KrMarketDay toKrDay(TossMarketInfoApiDto.KrMarketDay d) {
        if (d == null) {
            return null;
        }
        TossMarketInfoApiDto.IntegratedHour h = d.integrated();
        TossMarketInfoDto.IntegratedHour hour = h == null ? null : new TossMarketInfoDto.IntegratedHour(
                h.preMarket() == null ? null : new TossMarketInfoDto.PreMarketSession(h.preMarket().startTime(),
                        h.preMarket().singlePriceAuctionStartTime(), h.preMarket().endTime()),
                h.regularMarket() == null ? null : new TossMarketInfoDto.RegularMarketSession(
                        h.regularMarket().startTime(), h.regularMarket().singlePriceAuctionStartTime(),
                        h.regularMarket().endTime()),
                h.afterMarket() == null ? null : new TossMarketInfoDto.AfterMarketSession(h.afterMarket().startTime(),
                        h.afterMarket().singlePriceAuctionEndTime(), h.afterMarket().endTime()));
        return new TossMarketInfoDto.KrMarketDay(d.date(), hour);
    }

    /** 문서는 미국 세션 넷을 스키마 넷으로 나눴지만 모양(startTime · endTime)이 같다 — 응답은 예전처럼 하나로. */
    private static TossMarketInfoDto.UsMarketDay toUsDay(TossMarketInfoApiDto.UsMarketDay d) {
        if (d == null) {
            return null;
        }
        return new TossMarketInfoDto.UsMarketDay(d.date(),
                d.dayMarket() == null ? null : usSession(d.dayMarket().startTime(), d.dayMarket().endTime()),
                d.preMarket() == null ? null : usSession(d.preMarket().startTime(), d.preMarket().endTime()),
                d.regularMarket() == null ? null : usSession(d.regularMarket().startTime(), d.regularMarket().endTime()),
                d.afterMarket() == null ? null : usSession(d.afterMarket().startTime(), d.afterMarket().endTime()));
    }

    private static TossMarketInfoDto.UsSession usSession(String startTime, String endTime) {
        return new TossMarketInfoDto.UsSession(startTime, endTime);
    }

    private static TossAccountDto.HoldingsOverview toHoldings(TossAccountApiDto.HoldingsOverview o) {
        if (o == null) {
            return null;
        }
        TossAccountApiDto.OverviewMarketValue mv = o.marketValue();
        TossAccountApiDto.OverviewProfitLoss pl = o.profitLoss();
        TossAccountApiDto.OverviewDailyProfitLoss dpl = o.dailyProfitLoss();
        return new TossAccountDto.HoldingsOverview(
                price(o.totalPurchaseAmount()),
                mv == null ? null : new TossAccountDto.OverviewMarketValue(price(mv.amount()), price(mv.amountAfterCost())),
                pl == null ? null : new TossAccountDto.OverviewProfitLoss(price(pl.amount()), price(pl.amountAfterCost()),
                        pl.rate(), pl.rateAfterCost()),
                dpl == null ? null : new TossAccountDto.OverviewDailyProfitLoss(price(dpl.amount()), dpl.rate()),
                mapList(o.items(), TossQueryServiceImpl::toHoldingsItem));
    }

    private static TossAccountDto.Price price(TossAccountApiDto.Price p) {
        return p == null ? null : new TossAccountDto.Price(p.krw(), p.usd());
    }

    private static TossAccountDto.HoldingsItem toHoldingsItem(TossAccountApiDto.HoldingsItem i) {
        TossAccountApiDto.MarketValue mv = i.marketValue();
        TossAccountApiDto.ProfitLoss pl = i.profitLoss();
        TossAccountApiDto.DailyProfitLoss dpl = i.dailyProfitLoss();
        TossAccountApiDto.Cost cost = i.cost();
        return new TossAccountDto.HoldingsItem(i.symbol(), i.name(), i.marketCountry(), i.currency(), i.quantity(),
                i.lastPrice(), i.averagePurchasePrice(),
                mv == null ? null : new TossAccountDto.MarketValue(mv.purchaseAmount(), mv.amount(), mv.amountAfterCost()),
                pl == null ? null : new TossAccountDto.ProfitLoss(pl.amount(), pl.amountAfterCost(), pl.rate(),
                        pl.rateAfterCost()),
                dpl == null ? null : new TossAccountDto.DailyProfitLoss(dpl.amount(), dpl.rate()),
                cost == null ? null : new TossAccountDto.Cost(cost.commission(), cost.tax()));
    }
}
