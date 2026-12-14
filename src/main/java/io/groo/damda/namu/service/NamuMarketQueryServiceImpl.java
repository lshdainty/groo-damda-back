package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.api.NamuGbStockInquiryApi;
import io.groo.damda.namu.api.NamuGbStockQuoteApi;
import io.groo.damda.namu.api.NamuKrStockQuoteApi;
import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuGbStockQuoteApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockQuoteApiDto;
import io.groo.damda.namu.client.dto.NamuResponse;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.namu.dto.NamuQuoteDto;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.SecuritiesTimes;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.toss.dto.TossMarketDto;
import io.groo.damda.toss.dto.TossStockDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link NamuMarketQueryService} 구현.
 *
 * <p><b>모든 칸 null 허용</b> — 문서에만 있는 칸은 실제 응답에서 비어 올 수 있다(사용자 기준 "문서대로
 * 구현하고 나중에 테스트하며 고친다"). 상류는 L1 원본 봉투({@code namu.api.dto})로 받고 — 칸이 빠지면 null 이고,
 * 숫자 칸을 못 읽어도 그 칸만 null 이다({@code NamuJson}) — 값 없는 칸은 null 로 내린다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NamuMarketQueryServiceImpl implements NamuMarketQueryService {

    /** 상세는 UNT — VI 발동 칸({@code Output_2.vi_type_code})이 UNT 조회 때만 온다. */
    private static final String MARKET_UNT = "UNT";
    private static final String MARKET_KRX = "KRX";
    private static final String KRW = "KRW";
    private static final String USD = "USD";

    private static final int DEFAULT_EXECUTION_COUNT = 20;
    private static final int MAX_EXECUTION_COUNT = 50;
    private static final int DEFAULT_INVESTOR_COUNT = 5;
    private static final int MAX_INVESTOR_COUNT = 100;
    private static final int ORDERBOOK_LEVELS = 10;

    /** 문서가 억원 단위라 한 시가총액을 원으로 바꿀 때 곱한다. */
    private static final BigDecimal EOK = BigDecimal.valueOf(100_000_000L);

    /** EPS 는 하루에 한 번 바뀌는 값이라 6시간(설정) — 실패는 이 시간만큼 기억한다(재시도 폭주 방지). */
    private static final long EPS_FAILURE_TTL_MILLIS = 60_000L;

    private static final DateTimeFormatter ISO_OFFSET = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    private final NamuKrStockQuoteApi krQuoteApi;
    private final NamuGbStockQuoteApi gbQuoteApi;
    private final NamuGbStockInquiryApi gbInquiryApi;
    private final StockMasterResolver stockMasterResolver;
    private final NamuProperties namuProperties;
    /** 상세 · 시간외 캐시는 나무 시세 신선 기간을 같이 쓴다 — 상세 캐시를 공통 층으로 올리는 일은 4b 몫이다. */
    private final SecuritiesCacheProperties cacheProperties;
    private final NamuQueryService namuQueryService;
    private final Clock clock;

    /** 상세 캐시 — 키 {@code userRowId:KR|GB:symbol}. 사용자끼리 나누지 않는다. */
    private final Map<String, Cached<NamuQuoteDto.Detail>> detailCache = new ConcurrentHashMap<>();
    /** 국내 EPS 캐시 — 키 {@code userRowId:symbol}. 값이 null 이면 "못 구했다" 를 기억한다. */
    private final Map<String, Cached<String>> epsCache = new ConcurrentHashMap<>();
    private final Map<String, Cached<NamuQuoteDto.AfterHours>> afterHoursCache = new ConcurrentHashMap<>();

    private record Cached<T>(T value, long expiresAtMillis) {
        boolean isFresh(long now) {
            return now < expiresAtMillis;
        }
    }

    // === 상세 ===

    @Override
    public NamuQuoteDto.Detail getKrQuote(Long userRowId, String rawSymbol) {
        String symbol = requireSymbol(rawSymbol);
        String key = userRowId + ":KR:" + symbol;
        NamuQuoteDto.Detail hit = freshDetail(key);
        if (hit != null) {
            return hit;
        }
        StockMaster master = master(symbol);
        NamuQuoteDto.Detail detail = master != null && master.getSecurityType() == StockSecurityType.ETF
            ? krEtfDetail(userRowId, symbol)
            : krStockDetail(userRowId, symbol);
        putDetail(key, detail);
        return detail;
    }

    @Override
    public NamuQuoteDto.Detail getGbQuote(Long userRowId, String rawSymbol) {
        String symbol = requireSymbol(rawSymbol);
        String key = userRowId + ":GB:" + symbol;
        NamuQuoteDto.Detail hit = freshDetail(key);
        if (hit != null) {
            return hit;
        }
        NamuGbStockQuoteApiDto.CurrentOutput0 m = gbQuoteApi.current(userRowId,
            new NamuGbStockQuoteApiDto.CurrentRequest(symbol)).output0();
        NamuQuoteDto.Detail detail = m == null ? emptyDetail(symbol, USD, List.of(), null, null) : gbDetail(symbol, m);
        putDetail(key, detail);
        return detail;
    }

    private NamuQuoteDto.Detail gbDetail(String symbol, NamuGbStockQuoteApiDto.CurrentOutput0 m) {
        String currency = orDefault(NamuMarketCodes.blankToNull(m.currency_unit()), USD);
        String price = NamuMarketCodes.nonZero(m.trdprc());
        String marketPeriod = NamuMarketCodes.blankToNull(m.marketperiod_cls());
        String session = NamuMarketCodes.gbExtendedSession(marketPeriod);
        String afterPrice = NamuMarketCodes.nonZero(m.pf_trdprc());
        NamuQuoteDto.ExtendedSession extended = session != null && afterPrice != null
            ? new NamuQuoteDto.ExtendedSession(session, afterPrice,
                NamuMarketCodes.text(m.pf_pctchng()), NamuMarketCodes.blankToNull(m.pf_netchng_cls()))
            : null;

        return new NamuQuoteDto.Detail(
            orDefault(NamuMarketCodes.blankToNull(m.iem_cd()), symbol),
            NamuMarketCodes.blankToNull(m.iem_nm()),
            currency,
            price,
            previousClose(price, m.base_prc(), m.netchng(), m.netchng_cls()),
            NamuMarketCodes.nonZero(m.open_prc()),
            NamuMarketCodes.nonZero(m.high()),
            NamuMarketCodes.nonZero(m.low()),
            NamuMarketCodes.text(m.acvol()),
            NamuMarketCodes.nonZero(m.uplimit()),
            NamuMarketCodes.nonZero(m.lolimit()),
            orderbook(
                Arrays.asList(m.best_ask1(), m.best_ask2(), m.best_ask3(), m.best_ask4(), m.best_ask5(),
                    m.best_ask6(), m.best_ask7(), m.best_ask8(), m.best_ask9(), m.best_ask10()),
                Arrays.asList(m.best_asiz1(), m.best_asiz2(), m.best_asiz3(), m.best_asiz4(), m.best_asiz5(),
                    m.best_asiz6(), m.best_asiz7(), m.best_asiz8(), m.best_asiz9(), m.best_asiz10()),
                Arrays.asList(m.best_bid1(), m.best_bid2(), m.best_bid3(), m.best_bid4(), m.best_bid5(),
                    m.best_bid6(), m.best_bid7(), m.best_bid8(), m.best_bid9(), m.best_bid10()),
                Arrays.asList(m.best_bsiz1(), m.best_bsiz2(), m.best_bsiz3(), m.best_bsiz4(), m.best_bsiz5(),
                    m.best_bsiz6(), m.best_bsiz7(), m.best_bsiz8(), m.best_bsiz9(), m.best_bsiz10()),
                currency, NamuMarketCodes.blankToNull(m.quote_time()), zoneOf("US")),
            List.of(),
            NamuMarketCodes.gbMarketState(marketPeriod),
            NamuMarketCodes.blankToNull(m.industry_name()),
            NamuMarketCodes.text(m.list_amt()),
            null,
            NamuMarketCodes.text(m.list_num()),
            NamuMarketCodes.text(m.per_prc()),
            null,
            NamuMarketCodes.text(m.eps_prc()),
            NamuMarketCodes.nonZero(m.w52high_prc()),
            NamuMarketCodes.nonZero(m.w52low_prc()),
            null,
            extended,
            null);
    }

    private NamuQuoteDto.Detail krStockDetail(Long userRowId, String symbol) {
        var res = krQuoteApi.currentPrice(userRowId, new NamuKrStockQuoteApiDto.CurrentPriceRequest(MARKET_UNT, symbol));
        NamuKrStockQuoteApiDto.CurrentPriceOutput0 m = res.output0();
        // EPS 는 currentPrice 다음에 이어서(한 요청 안 직렬) — 한꺼번에 몰리지 않게.
        String eps = krEps(userRowId, symbol);
        String vi = res.output2() == null ? null : res.output2().vi_type_code();
        if (m == null) {
            return emptyDetail(symbol, KRW, NamuMarketCodes.krWarnings(null, null, null, null, vi), eps, null);
        }
        String price = NamuMarketCodes.nonZero(m.stck_prpr());

        return new NamuQuoteDto.Detail(
            orDefault(NamuMarketCodes.blankToNull(m.iem_cd()), symbol),
            NamuMarketCodes.blankToNull(m.iem_nm()),
            KRW,
            price,
            previousClose(price, m.stck_prdy_clpr(), m.prdy_vrss(), m.prdy_vrss_sign()),
            NamuMarketCodes.nonZero(m.stck_oprc()),
            NamuMarketCodes.nonZero(m.stck_hgpr()),
            NamuMarketCodes.nonZero(m.stck_lwpr()),
            NamuMarketCodes.text(m.acml_vol()),
            NamuMarketCodes.nonZero(m.stck_mxpr()),
            NamuMarketCodes.nonZero(m.stck_llam()),
            orderbook(
                Arrays.asList(m.askp1(), m.askp2(), m.askp3(), m.askp4(), m.askp5(),
                    m.askp6(), m.askp7(), m.askp8(), m.askp9(), m.askp10()),
                Arrays.asList(m.askp_rsqn1(), m.askp_rsqn2(), m.askp_rsqn3(), m.askp_rsqn4(), m.askp_rsqn5(),
                    m.askp_rsqn6(), m.askp_rsqn7(), m.askp_rsqn8(), m.askp_rsqn9(), m.askp_rsqn10()),
                Arrays.asList(m.bidp1(), m.bidp2(), m.bidp3(), m.bidp4(), m.bidp5(),
                    m.bidp6(), m.bidp7(), m.bidp8(), m.bidp9(), m.bidp10()),
                Arrays.asList(m.bidp_rsqn1(), m.bidp_rsqn2(), m.bidp_rsqn3(), m.bidp_rsqn4(), m.bidp_rsqn5(),
                    m.bidp_rsqn6(), m.bidp_rsqn7(), m.bidp_rsqn8(), m.bidp_rsqn9(), m.bidp_rsqn10()),
                KRW, NamuMarketCodes.blankToNull(m.hoga_bsop_hour()), zoneOf("KR")),
            NamuMarketCodes.krWarnings(m.invt_epmd_yn(), m.mrkt_alrm_code(), m.short_over_code(), m.sltr_yn(), vi),
            NamuMarketCodes.krMarketState(NamuMarketCodes.blankToNull(m.market_status())),
            NamuMarketCodes.blankToNull(m.bstp_kor_isnm()),
            marketCapWon(m.hts_avls()),
            NamuMarketCodes.blankToNull(m.stck_lstn_date()),
            NamuMarketCodes.text(m.lstn_stcn_unit0()),
            NamuMarketCodes.text(m.per()),
            NamuMarketCodes.text(m.pbr()),
            eps,
            NamuMarketCodes.nonZero(m.w52_hgpr()),
            NamuMarketCodes.nonZero(m.w52_lwpr()),
            NamuMarketCodes.text(m.for_rate()),
            null,
            null);
    }

    /** ETF 는 {@code etfCurrent} 하나로 현재가 · 시고저 · 상하한가 · 호가 · NAV 를 받는다. */
    private NamuQuoteDto.Detail krEtfDetail(Long userRowId, String symbol) {
        var res = krQuoteApi.etfCurrent(userRowId, new NamuKrStockQuoteApiDto.EtfCurrentRequest(symbol));
        NamuKrStockQuoteApiDto.EtfCurrentOutput0 m = res.output0();
        NamuKrStockQuoteApiDto.EtfCurrentOutput3 nav = res.output3();

        NamuQuoteDto.Etf etf = nav == null ? null : new NamuQuoteDto.Etf(
            NamuMarketCodes.text(nav.itmt_last_nav()),
            NamuMarketCodes.text(nav.nav_vrss()),
            NamuMarketCodes.blankToNull(nav.nav_sign()),
            NamuMarketCodes.text(nav.dprt()),
            NamuMarketCodes.blankToNull(nav.dprt_sign()),
            NamuMarketCodes.text(nav.trc_errt()),
            NamuMarketCodes.text(nav.totvalue()),
            NamuMarketCodes.text(nav.cnfg_cnt()));
        if (m == null) {
            return emptyDetail(symbol, KRW, List.of(), null, etf);
        }
        String price = NamuMarketCodes.nonZero(m.stck_prpr());

        return new NamuQuoteDto.Detail(
            orDefault(NamuMarketCodes.blankToNull(m.iem_cd()), symbol),
            NamuMarketCodes.blankToNull(m.iem_nm()),
            KRW,
            price,
            previousClose(price, m.prdy_clpr(), m.prdy_vrss(), m.prdy_vrss_sign()),
            NamuMarketCodes.nonZero(m.stck_oprc()),
            NamuMarketCodes.nonZero(m.stck_hgpr()),
            NamuMarketCodes.nonZero(m.stck_lwpr()),
            NamuMarketCodes.text(m.acml_vol()),
            NamuMarketCodes.nonZero(m.stck_mxpr()),
            NamuMarketCodes.nonZero(m.stck_llam()),
            orderbook(
                Arrays.asList(m.askp1(), m.askp2(), m.askp3(), m.askp4(), m.askp5(),
                    m.askp6(), m.askp7(), m.askp8(), m.askp9(), m.askp10()),
                Arrays.asList(m.askp_rsqn1(), m.askp_rsqn2(), m.askp_rsqn3(), m.askp_rsqn4(), m.askp_rsqn5(),
                    m.askp_rsqn6(), m.askp_rsqn7(), m.askp_rsqn8(), m.askp_rsqn9(), m.askp_rsqn10()),
                Arrays.asList(m.bidp1(), m.bidp2(), m.bidp3(), m.bidp4(), m.bidp5(),
                    m.bidp6(), m.bidp7(), m.bidp8(), m.bidp9(), m.bidp10()),
                Arrays.asList(m.bidp_rsqn1(), m.bidp_rsqn2(), m.bidp_rsqn3(), m.bidp_rsqn4(), m.bidp_rsqn5(),
                    m.bidp_rsqn6(), m.bidp_rsqn7(), m.bidp_rsqn8(), m.bidp_rsqn9(), m.bidp_rsqn10()),
                KRW, NamuMarketCodes.blankToNull(m.bsop_hour()), zoneOf("KR")),
            List.of(),
            null,
            NamuMarketCodes.blankToNull(m.bstp_kor_isnm()),
            marketCapWon(m.hts_avls()),
            NamuMarketCodes.blankToNull(m.lstn_date()),
            NamuMarketCodes.text(m.lstn_stcn()),
            null, null, null, null, null,
            NamuMarketCodes.text(m.for_rate()),
            null,
            etf);
    }

    /**
     * 시세 블록({@code Output_0})이 안 온 상세 — 예전엔 빈 맵으로 읽어 시세 칸이 모두 null 이고 종목코드만 요청값으로
     * 남았다(경고 · EPS · ETF 는 다른 블록 · 호출에서 와서 남는다). 같은 모양을 낸다.
     */
    private static NamuQuoteDto.Detail emptyDetail(String symbol, String currency,
                                                   List<TossStockDto.StockWarning> warnings, String eps,
                                                   NamuQuoteDto.Etf etf) {
        return new NamuQuoteDto.Detail(symbol, null, currency, null, null, null, null, null, null, null, null,
            null, warnings, null, null, null, null, null, null, null, eps, null, null, null, null, etf);
    }

    /**
     * 국내 EPS — {@code period}(gubun 1 · 1건) 머리({@code Output_0})의 {@code eps}. 예전엔 문서가 "명세는 배열 · 예시는
     * 객체" 라 경고한 자리라 느슨하게 읽었다 — 지금 문서는 객체이고, 원소 하나짜리 배열로 와도 나무 매퍼가 풀어 읽는다
     * ({@code NamuJson}). 실패 · 없음 → null(상세 전체를 실패시키지 않는다).
     */
    private String krEps(Long userRowId, String symbol) {
        String key = userRowId + ":" + symbol;
        long now = System.currentTimeMillis();
        Cached<String> hit = epsCache.get(key);
        if (hit != null && hit.isFresh(now)) {
            return hit.value();
        }
        String eps = null;
        long ttl = EPS_FAILURE_TTL_MILLIS;
        try {
            var input = new NamuKrStockQuoteApiDto.PeriodRequest(
                MARKET_KRX,                                                  // market_cd
                symbol,                                                      // iem_cd
                null,                                                        // mrkt_div_cls_code
                YMD.format(LocalDate.now(clock.withZone(zoneOf("KR")))),     // edate
                "1",                                                         // array_cnt
                null,                                                        // maxavg
                "1",                                                         // gubun 일
                null,                                                        // xtick
                "0",                                                         // today_cls_code 전체조회
                null, null, null, null, null, null,
                NamuSecuritiesGateway.KR_VIEW_MAIN_ALL);                      // view_main_yn(필수) N — 캔들과 같은 기준(#468 전엔 비워 보냈다)
            NamuKrStockQuoteApiDto.PeriodOutput0 head = krQuoteApi.period(userRowId, input).output0();
            eps = head == null ? null : NamuMarketCodes.blankToNull(head.eps());
            ttl = eps == null ? EPS_FAILURE_TTL_MILLIS : namuProperties.getEpsCacheTtlSeconds() * 1000L;
        } catch (BrokerRateLimitException e) {
            log.warn("나무 EPS 조회 건너뜀 - 유량 제한(429): userRowId={}", userRowId);
        } catch (RuntimeException e) {
            log.warn("나무 EPS 조회 실패 - 상세는 EPS 없이 내린다: userRowId={}, symbol={}: {}",
                userRowId, symbol, e.getMessage());
        }
        evictExpired(epsCache);
        epsCache.put(key, new Cached<>(eps, System.currentTimeMillis() + ttl));
        return eps;
    }

    private NamuQuoteDto.Detail freshDetail(String key) {
        Cached<NamuQuoteDto.Detail> hit = detailCache.get(key);
        return hit != null && hit.isFresh(System.currentTimeMillis()) ? hit.value() : null;
    }

    private void putDetail(String key, NamuQuoteDto.Detail detail) {
        long ttl = cacheProperties.getNamuQuoteFreshSeconds() * 1000L;
        if (ttl > 0) {
            evictExpired(detailCache);
            detailCache.put(key, new Cached<>(detail, System.currentTimeMillis() + ttl));
        }
    }

    /** 키가 (사용자 × 종목)이라 유계지만, 사용자가 종목을 훑으면 늘기만 하므로 넘치면 만료분을 걷는다. */
    private static <T> void evictExpired(Map<String, Cached<T>> cache) {
        if (cache.size() >= 2_000) {
            long now = System.currentTimeMillis();
            cache.entrySet().removeIf(e -> !e.getValue().isFresh(now));
        }
    }

    // === 체결 ===

    @Override
    public List<TossMarketDto.Trade> getKrExecutions(Long userRowId, String rawSymbol, Integer count) {
        String symbol = requireSymbol(rawSymbol);
        int n = clamp(count, DEFAULT_EXECUTION_COUNT, MAX_EXECUTION_COUNT);
        // view_main_yn(필수) N.전체장 — #468 전에도 N 을 보냈다. 기간별시세와 같은 기준(NamuSecuritiesGateway.KR_VIEW_MAIN_ALL).
        var input = new NamuKrStockQuoteApiDto.CurrentExecutionRequest(MARKET_UNT, symbol, String.valueOf(n),
            NamuSecuritiesGateway.KR_VIEW_MAIN_ALL);
        List<NamuKrStockQuoteApiDto.CurrentExecutionOutput0> rows =
            NamuResponse.rows(krQuoteApi.currentExecution(userRowId, input).output0());
        ZoneId zone = zoneOf("KR");
        return rows.stream()
            .map(r -> new TossMarketDto.Trade(NamuMarketCodes.nonZero(r.stck_prpr()),
                NamuMarketCodes.text(r.cntg_vol()), isoTime(zone, r.bsop_hour()), KRW))
            .sorted(NEWEST_FIRST)
            .limit(n)
            .toList();
    }

    @Override
    public List<TossMarketDto.Trade> getGbExecutions(Long userRowId, String rawSymbol, Integer count) {
        String symbol = requireSymbol(rawSymbol);
        int n = clamp(count, DEFAULT_EXECUTION_COUNT, MAX_EXECUTION_COUNT);
        var input = new NamuGbStockQuoteApiDto.ExecutionTrendRequest("1", BigDecimal.valueOf(n), symbol);
        List<NamuGbStockQuoteApiDto.ExecutionTrendOutput0> rows =
            NamuResponse.rows(gbQuoteApi.executionTrend(userRowId, input).output0());
        StockMaster master = master(symbol);
        // 문서에 시간대가 없다 — 캔들과 같은 가정(거래소 현지 시각).
        ZoneId zone = master == null ? zoneOf("US") : zoneOf(master.getCountryCode());
        String currency = master == null || master.getCurrency() == null || master.getCurrency().isBlank()
            ? USD : master.getCurrency();
        return rows.stream()
            .map(r -> new TossMarketDto.Trade(NamuMarketCodes.nonZero(r.trdprc()),
                NamuMarketCodes.text(r.fill_size()), isoDateTime(zone, r.trade_date(), r.trade_time()), currency))
            .sorted(NEWEST_FIRST)
            .limit(n)
            .toList();
    }

    private static final Comparator<TossMarketDto.Trade> NEWEST_FIRST =
        Comparator.comparing(TossMarketDto.Trade::timestamp, Comparator.nullsLast(Comparator.reverseOrder()));

    // === 투자자별 ===

    @Override
    public List<InvestorTradingDay> getKrInvestors(Long userRowId, String rawSymbol, Integer count) {
        String symbol = requireSymbol(rawSymbol);
        StockMaster master = master(symbol);
        if (master != null && !"KR".equals(master.getCountryCode())) {
            return List.of();
        }
        int n = clamp(count, DEFAULT_INVESTOR_COUNT, MAX_INVESTOR_COUNT);
        var input = new NamuKrStockQuoteApiDto.CurrentInvestorRequest(MARKET_KRX, symbol, String.valueOf(n));
        return NamuResponse.rows(krQuoteApi.currentInvestor(userRowId, input).output0()).stream()
            .map(r -> new InvestorTradingDay(isoDate(r.bsop_date1()), NamuMarketCodes.text(r.person()),
                NamuMarketCodes.text(r.frgn_ntby_qty()), NamuMarketCodes.text(r.gigwan())))
            .filter(d -> d.date() != null)
            .sorted(Comparator.comparing(InvestorTradingDay::date).reversed())
            .limit(n)
            .toList();
    }

    // === ETF · 시간외 ===

    @Override
    public List<NamuQuoteDto.EtfComponent> getEtfComponents(Long userRowId, String rawSymbol) {
        String symbol = requireSymbol(rawSymbol);
        // 비중(%)은 vol 칸이다 — 이름이 거래량 같지만 이 API 의 문서 한글명이 "비중" 이다.
        return NamuResponse.rows(krQuoteApi.etfComponents(userRowId,
                new NamuKrStockQuoteApiDto.EtfComponentsRequest(symbol)).output0()).stream()
            .sorted(Comparator.comparing(NamuKrStockQuoteApiDto.EtfComponentsOutput0::vol,
                Comparator.nullsLast(Comparator.reverseOrder())))
            .map(r -> new NamuQuoteDto.EtfComponent(NamuMarketCodes.blankToNull(r.iem_cd()),
                NamuMarketCodes.blankToNull(r.iem_nm()), NamuMarketCodes.text(r.vol()),
                NamuMarketCodes.nonZero(r.stck_prpr()), NamuMarketCodes.text(r.prdy_ctrt()),
                NamuMarketCodes.blankToNull(r.prdy_vrss_sign())))
            .toList();
    }

    @Override
    public NamuQuoteDto.AfterHours getKrAfterHours(Long userRowId, String rawSymbol) {
        String symbol = requireSymbol(rawSymbol);
        String key = userRowId + ":" + symbol;
        Cached<NamuQuoteDto.AfterHours> hit = afterHoursCache.get(key);
        if (hit != null && hit.isFresh(System.currentTimeMillis())) {
            return hit.value();
        }
        NamuKrStockQuoteApiDto.AfterHoursCurrentOutput0 row = krQuoteApi.afterHoursCurrent(userRowId,
            new NamuKrStockQuoteApiDto.AfterHoursCurrentRequest(symbol)).output0();
        String price = row == null ? null : NamuMarketCodes.nonZero(row.ovtm_untp_prpr());
        NamuQuoteDto.AfterHours value = price == null ? NamuQuoteDto.AfterHours.empty()
            : new NamuQuoteDto.AfterHours(price, NamuMarketCodes.text(row.ovtm_prdy_vrss()),
                NamuMarketCodes.text(row.ovtm_prdy_ctrt()), NamuMarketCodes.blankToNull(row.prdy_vrss_sign()),
                NamuMarketCodes.blankToNull(row.ovtm_cntg_hour()));
        long ttl = cacheProperties.getNamuQuoteFreshSeconds() * 1000L;
        if (ttl > 0) {
            evictExpired(afterHoursCache);
            afterHoursCache.put(key, new Cached<>(value, System.currentTimeMillis() + ttl));
        }
        return value;
    }

    // === 증거금 ===

    @Override
    public NamuQuoteDto.Margin getMargin(Long userRowId) {
        String account = namuQueryService.resolveAccountNo(userRowId, null);
        if (account == null) {
            return NamuQuoteDto.Margin.empty();
        }
        // 통화별 배열이라 한 쪽이면 충분하다(연속조회 API 지만 통화 수만큼만 온다) — 예전과 같이 첫 쪽만 읽는다.
        var res = gbInquiryApi.margin(userRowId, new NamuGbStockInquiryApiDto.MarginRequest(account), null).body();
        return NamuResponse.rows(res.output0()).stream()
            .filter(r -> USD.equalsIgnoreCase(r.cur_cd()))
            .findFirst()
            .map(r -> new NamuQuoteDto.Margin(USD, NamuMarketCodes.text(r.fc_dca()),
                NamuMarketCodes.text(r.fc_drn_pbl_amt()),
                NamuMarketCodes.nonZero(r.sby_bse_xcg_rt())))
            .orElseGet(NamuQuoteDto.Margin::empty);
    }

    // === 보조 ===

    /** 빈 종목은 상류에 보내지 않고 400 으로 거절한다(상류의 "입력하세요" 가 502 로 둔갑하지 않게). */
    private static String requireSymbol(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidValueException(DeskErrorCode.SECURITIES_SYMBOL_INVALID);
        }
        return raw.trim();
    }

    private StockMaster master(String symbol) {
        return stockMasterResolver.resolve((StockMarket) null, symbol).orElse(null);
    }

    private static ZoneId zoneOf(String countryCode) {
        // 모르는 국가는 미국으로 본다 — 나무 해외 연동이 미국 고정이라 실제로 들어올 수 있는 건 그쪽뿐이다.
        return SecuritiesTimes.zoneOf(countryCode, "USD");
    }

    private static int clamp(Integer count, int fallback, int max) {
        if (count == null || count <= 0) {
            return fallback;
        }
        return Math.min(count, max);
    }

    private static String orDefault(String value, String fallback) {
        return value == null ? fallback : value;
    }

    /** 문서의 억원 시가총액을 원으로 — 단위가 문서에 없는 칸이라 억으로 읽는다(T: dev 응답으로 확인 대기). */
    private static String marketCapWon(BigDecimal eok) {
        return eok == null || eok.signum() <= 0 ? null : eok.multiply(EOK).toBigInteger().toString();
    }

    private static String previousClose(String price, BigDecimal previous, BigDecimal change, String sign) {
        BigDecimal p = NamuMarketCodes.decimal(price);
        if (p == null) {
            return NamuMarketCodes.nonZero(previous);
        }
        BigDecimal prev = NamuSecuritiesGateway.previousClose(p, previous, change, sign);
        return prev == null ? null : prev.toPlainString();
    }

    /**
     * 호가 10단 — 가격이 비었거나 0 인 단계는 건너뛴다. 단계가 하나도 없으면 null(그 구역을 그리지 않는다).
     * 가격 · 잔량은 문서의 1~10단 칸을 순서대로 받는다.
     *
     * <p>시각을 못 읽으면 호가가 있어도 timestamp 는 null 이다. 시각은 호가가 있을 때만 만든다 — 예전과 같이
     * 호가가 없으면 시각도 계산하지 않는다.
     */
    private TossMarketDto.OrderbookResponse orderbook(List<BigDecimal> askPrices, List<BigDecimal> askSizes,
                                                      List<BigDecimal> bidPrices, List<BigDecimal> bidSizes,
                                                      String currency, String rawTime, ZoneId zone) {
        List<TossMarketDto.OrderbookEntry> asks = levels(askPrices, askSizes);
        List<TossMarketDto.OrderbookEntry> bids = levels(bidPrices, bidSizes);
        if (asks.isEmpty() && bids.isEmpty()) {
            return null;
        }
        return new TossMarketDto.OrderbookResponse(isoTime(zone, rawTime), currency, asks, bids);
    }

    private static List<TossMarketDto.OrderbookEntry> levels(List<BigDecimal> prices, List<BigDecimal> sizes) {
        List<TossMarketDto.OrderbookEntry> out = new ArrayList<>();
        for (int i = 0; i < ORDERBOOK_LEVELS; i++) {
            String price = NamuMarketCodes.nonZero(prices.get(i));
            if (price != null) {
                out.add(new TossMarketDto.OrderbookEntry(price, NamuMarketCodes.text(sizes.get(i))));
            }
        }
        return out;
    }

    /** {@code HH:mm:ss} · {@code HHmmss} · {@code HHmm} → 오늘(그 거래소 날짜) 시각의 ISO-8601. 못 읽으면 null. */
    private String isoTime(ZoneId zone, String raw) {
        return isoDateTime(zone, null, raw);
    }

    private String isoDateTime(ZoneId zone, String rawDate, String rawTime) {
        LocalTime time = parseTime(rawTime);
        if (time == null) {
            return null;
        }
        LocalDate date = parseDate(rawDate);
        if (date == null) {
            date = LocalDate.now(clock.withZone(zone));
        }
        return ISO_OFFSET.format(date.atTime(time).atZone(zone));
    }

    private static LocalTime parseTime(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() < 4) {
            return null;
        }
        String padded = (digits + "000000").substring(0, 6);
        try {
            return LocalTime.of(Integer.parseInt(padded.substring(0, 2)),
                Integer.parseInt(padded.substring(2, 4)), Integer.parseInt(padded.substring(4, 6)));
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim(), YMD);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String isoDate(String raw) {
        LocalDate d = parseDate(raw);
        return d == null ? null : d.toString();
    }

}
