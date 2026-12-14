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
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.service.AbstractSecuritiesGateway;
import io.groo.damda.securities.service.SecuritiesTimes;
import io.groo.damda.securities.service.cache.PerInstrumentPrices;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 나무증권 게이트웨이(L2) — 나무 L1 API 를 불러 공통 DTO 로 옮긴다. 캐시는 없다(공통 층 몫).
 *
 * <p>4a 에서 덮어쓴 기능: 시세 · 캔들 · 환율 · 장 상태. 나머지는 기본 구현(409)이다.
 *
 * <p><b>국내와 해외가 엔드포인트부터 다르다</b>({@code /krstock} · {@code /gbstock}). 어느 쪽으로 갈지는 파사드가 해석한
 * 종목의 국가가 정한다. 마스터에 없는 종목은 갈래를 정할 수 없어 시세는 건너뛰고 캔들은 400 으로 거절한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NamuSecuritiesGateway extends AbstractSecuritiesGateway {

    /**
     * 주기구분({@code gubun}) — <b>국내와 해외가 같은 주기에 다른 숫자를 쓴다.</b>
     *
     * <pre>
     *   국내 /krstock/quote/v1/period : 1.일 2.주 3.월 4.년 5.분 6.초 7.틱  (주봉 = 2, N1-가 "5년")
     *   해외 /gbstock/quote/v1/period : 1.틱 2.분 3.일 4.주 5.월          (주봉 = 4)
     * </pre>
     *
     * <p>겹치는 숫자가 뜻이 다르다는 게 함정이다 — 해외에 {@code 1} 을 보내면 <b>에러가 아니라 틱 데이터</b>가 오고,
     * 국내에 {@code 3} 을 보내면 월봉이 온다. 둘 다 "차트가 이상하다" 로만 보이고 예외가 안 난다. 그래서 숫자를 코드에
     * 직접 쓰지 않고 이름을 붙여 둔다.
     */
    private static final String KR_GUBUN_DAY = "1";
    private static final String KR_GUBUN_WEEK = "2";
    private static final String KR_GUBUN_MINUTE = "5";
    private static final String GB_GUBUN_DAY = "3";
    private static final String GB_GUBUN_WEEK = "4";
    private static final String GB_GUBUN_MINUTE = "2";

    /**
     * 조회단위({@code xtick}) — 스펙이 <b>선언 길이만큼 0 을 채우라</b>고 본다. 해외 개별종목은 "주기구분 일인경우 0001"
     * (길이 4), 국내는 길이 3 만 적혀 있어 같은 규칙으로 맞춘다({@code 001} = 1분). 국내는 "분/초/틱시 입력" 이라
     * 일봉에는 아예 넣지 않는다. 해외는 필수라 항상 넣는다.
     */
    private static final String KR_XTICK_1MIN = "001";
    private static final String GB_XTICK_1UNIT = "0001";

    /** 해외 필수값 {@code maxavg}(최대이평, 길이 3). 이동평균은 화면이 직접 계산하므로 뜻은 없다. */
    private static final String GB_MAXAVG = "020";

    /**
     * 당일조회 구분 — <b>이름이 비슷한데 뜻이 반대다.</b> 국내 {@code today_cls_code} 0.전체 1.당일만 /
     * 해외 {@code today_cls} 0.종료일 1.당일. 양쪽 다 {@code 0} 을 쓴다 — {@code 1} 을 쓰면 주말 · 휴장일에 "당일"
     * 데이터가 없어 <b>0건이 온다</b>(한국 사용자가 토요일에 미국 차트를 열면 빈 차트).
     */
    private static final String TODAY_CLS_ALL = "0";

    /** 해외 장시간구분 {@code market_cls} — 1.정규장. 프리 · 애프터를 섞으면 봉이 튄다. */
    private static final String GB_MARKET_REGULAR = "1";

    /**
     * 국내 기간별시세의 정규장시세보기여부 {@code view_main_yn} — <b>N(전체장)</b>. 봉 종가를 KRX 공식 종가(= 토스 일봉
     * 종가)와 맞추려는 값이다.
     *
     * <p>#468 이 {@code Y}(정규장만)를 채우자 dev 실계좌에서 지난 종가가 KRX 공식 종가와 어긋났다(삼성전자 12-11 공식
     * 179,500 → 175,900). #469 가 {@code N} 으로 되돌렸다 — 그 전에는 보내지 않았고 그때 종가가 토스와 정확히 같았다.
     */
    static final String KR_VIEW_MAIN_ALL = "N";

    /** 국내 거래소 기본값. NXT 거래 종목도 KRX 로 물으면 정규시장 시세가 온다. */
    private static final String MARKET_KRX = "KRX";

    /** 장 상태를 물을 대표 종목 — 국내 삼성전자, 미국 애플(나무 스펙의 {@code iem_cd} 예시). */
    static final String KR_STATUS_PROBE = "005930";
    static final String US_STATUS_PROBE = "AAPL";

    private static final String KRW = "KRW";
    private static final String USD = "USD";

    /** {@code edate}/{@code end_dt} 와 커서에 쓰는 {@code YYYYMMDD}. */
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    /** 캔들 {@code timestamp} 형식. 오프셋을 반드시 실어 보낸다 — {@link SecuritiesCandle} 참고. */
    private static final DateTimeFormatter CANDLE_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private final NamuKrStockQuoteApi krQuoteApi;
    private final NamuGbStockQuoteApi gbQuoteApi;
    private final NamuGbStockInquiryApi gbInquiryApi;
    private final NamuQueryService namuQueryService;
    private final NamuProperties namuProperties;
    private final Clock clock;

    /** 정렬 · 커서 계산에 쓰는 중간 표현. 문자열 timestamp 로 정렬하면 서머타임 경계에서 어긋난다. */
    private record TimedCandle(OffsetDateTime at, SecuritiesCandle candle) {
    }

    @Override
    public SecuritiesBroker broker() {
        return SecuritiesBroker.NAMU;
    }

    @Override
    public Set<CandleInterval> candleIntervals() {
        return Set.of(CandleInterval.MINUTE_1, CandleInterval.DAY_1, CandleInterval.WEEK_1);
    }

    // === 시세 ===

    /**
     * 종목마다 1콜이다 — 나무엔 다건 시세 API 가 없다. 언제 멈출지(429 · 예산)는 공통 규칙({@link PerInstrumentPrices})을
     * 따른다. 마스터에 없는 종목은 국내 · 해외를 가를 수 없어 상류를 부르지 않고 건너뛴다(실패로 세지 않는다 — 예전과
     * 같다). 금현물은 4c 에서 붙인다.
     */
    @Override
    public PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline) {
        List<ResolvedInstrument> askable = instruments.stream()
            .filter(i -> {
                boolean ok = i.isResolved() && i.kind() == InstrumentKind.STOCK;
                if (!ok) {
                    log.debug("나무 시세 건너뜀 - 마스터에 없거나 아직 못 다루는 종목: market={}, symbol={}, kind={}",
                        i.marketCode(), i.symbol(), i.kind());
                }
                return ok;
            })
            .toList();
        return PerInstrumentPrices.run(askable, deadline, clock, (i, budget) -> fetchQuote(userRowId, i, budget));
    }

    private PriceQuote fetchQuote(Long userRowId, ResolvedInstrument instrument, Duration budget) {
        String symbol = instrument.symbol();
        return instrument.isDomestic()
            ? krQuote(instrument, krQuoteApi.currentPrice(userRowId,
                new NamuKrStockQuoteApiDto.CurrentPriceRequest(MARKET_KRX, symbol), budget).output0())
            : gbQuote(instrument, gbQuoteApi.current(userRowId,
                new NamuGbStockQuoteApiDto.CurrentRequest(symbol), budget).output0());
    }

    private PriceQuote krQuote(ResolvedInstrument i, NamuKrStockQuoteApiDto.CurrentPriceOutput0 p) {
        return p == null ? null : quote(i, p.stck_prpr(), KRW, p.stck_prdy_clpr(), p.prdy_vrss(),
            p.prdy_vrss_sign(), NamuMarketCodes.krState(p.market_status()));
    }

    private PriceQuote gbQuote(ResolvedInstrument i, NamuGbStockQuoteApiDto.CurrentOutput0 p) {
        return p == null ? null : quote(i, p.trdprc(), p.currency_unit(), p.base_prc(), p.netchng(),
            p.netchng_cls(), NamuMarketCodes.gbState(p.marketperiod_cls()));
    }

    /**
     * 나무는 시세 응답에 <b>전일 종가를 그대로</b> 준다 — 국내 {@code stck_prdy_clpr}, 해외 {@code base_prc}. 그걸 쓴다.
     *
     * <p><b>전일대비로 역산하지 않는다.</b> 전일대비는 절대값 + 부호코드로 오는데 그 코드값 정의가 공개 문서 어디에도
     * 없다. 관례대로 찍었다가 틀리면 <b>등락이 통째로 뒤집혀</b> 보인다. 전일 종가가 비어 있을 때만 폴백으로 쓰고,
     * 부호를 모르면 방향을 찍지 않고 비운다.
     */
    private PriceQuote quote(ResolvedInstrument i, BigDecimal price, String currency, BigDecimal previousClose,
                             BigDecimal change, String changeSign, SecuritiesMarketState state) {
        if (price == null) {
            log.warn("나무 시세 파싱 실패 - 현재가가 비었다: symbol={}", i.symbol());
            return null;
        }
        String cur = currency == null || currency.isBlank() ? KRW : currency;
        return new PriceQuote(i.symbol(), price, cur, previousClose(price, previousClose, change, changeSign),
            i.marketCode(), state, SecuritiesTimes.now(clock), false);
    }

    static BigDecimal previousClose(BigDecimal price, BigDecimal previousClose, BigDecimal change, String changeSign) {
        if (previousClose != null && previousClose.signum() > 0) {
            return previousClose;
        }
        // 폴백 — 응답에 전일 종가가 비어 있을 때만.
        BigDecimal signed = signedChange(change, changeSign);
        return signed == null ? null : price.subtract(signed);
    }

    /**
     * 부호코드로 전일대비의 방향을 정한다. <b>이 코드표는 문서에 없다.</b> 한국투자증권 계열 관례(1 상한 · 2 상승 ·
     * 3 보합 · 4 하한 · 5 하락)를 옮긴 가정이라 전일 종가를 직접 못 받았을 때만 쓴다. 모르는 값이면 null.
     */
    private static BigDecimal signedChange(BigDecimal change, String changeSign) {
        if (change == null || changeSign == null) {
            return null;
        }
        return switch (changeSign.trim()) {
            case "1", "2", "3" -> change.abs();
            case "4", "5" -> change.abs().negate();
            default -> null;
        };
    }

    // === 장 상태 ===

    /**
     * 대표 종목(국내 005930 · 미국 AAPL) 현재가에 딸려 오는 장 상태 코드. 나무엔 장 일정 API 가 없다 — 상태만 채우고
     * 세션 칸은 비운다.
     */
    @Override
    public MarketStatus getMarketStatus(Long userRowId, MarketRegion region) {
        SecuritiesMarketState state = region == MarketRegion.KR
            ? NamuMarketCodes.krState(outputOrNull(krQuoteApi.currentPrice(userRowId,
                new NamuKrStockQuoteApiDto.CurrentPriceRequest(MARKET_KRX, KR_STATUS_PROBE)).output0()))
            : NamuMarketCodes.gbState(gbMarketPeriod(gbQuoteApi.current(userRowId,
                new NamuGbStockQuoteApiDto.CurrentRequest(US_STATUS_PROBE)).output0()));
        return new MarketStatus(region, state, null, null, null, null, SecuritiesTimes.now(clock));
    }

    private static String outputOrNull(NamuKrStockQuoteApiDto.CurrentPriceOutput0 p) {
        return p == null ? null : p.market_status();
    }

    private static String gbMarketPeriod(NamuGbStockQuoteApiDto.CurrentOutput0 p) {
        return p == null ? null : p.marketperiod_cls();
    }

    // === 캔들 ===

    /**
     * 캔들 한 페이지. 시간 오름차순. 국내와 해외는 엔드포인트도, 파라미터 이름도, <b>같은 주기를 가리키는 숫자도</b>
     * 다르다. 종목당 1콜이다.
     *
     * @throws InvalidValueException 마스터에 없는 종목({@code SECURITIES_SYMBOL_INVALID}). 시세는 조용히 건너뛰지만
     *         여기는 <b>한 종목을 보러 온 자리</b>라 빈 차트로 얼버무리지 않는다
     */
    @Override
    public CandlePage getCandles(Long userRowId, ResolvedInstrument instrument, CandleQuery query) {
        if (!instrument.isResolved()) {
            log.warn("나무 캔들 - 마스터에 없는 종목: symbol={}", instrument.symbol());
            throw new InvalidValueException(DeskErrorCode.SECURITIES_SYMBOL_INVALID);
        }
        return instrument.isDomestic() ? krCandles(userRowId, instrument, query) : gbCandles(userRowId, instrument, query);
    }

    private CandlePage krCandles(Long userRowId, ResolvedInstrument stock, CandleQuery query) {
        boolean minute = query.interval() == CandleInterval.MINUTE_1;
        ZoneId zone = SecuritiesTimes.zoneOf(stock.countryCode(), stock.currency());

        var input = new NamuKrStockQuoteApiDto.PeriodRequest(
            MARKET_KRX,                         // market_cd
            stock.symbol(),                     // iem_cd
            null,                               // mrkt_div_cls_code
            endDate(query.cursor(), zone),      // edate
            String.valueOf(query.size()),       // array_cnt
            null,                               // maxavg
            krGubun(query.interval()),          // gubun
            minute ? KR_XTICK_1MIN : null,      // xtick — 국내는 "분/초/틱시 입력" 이라 일봉에는 넣지 않는다
            TODAY_CLS_ALL,                      // today_cls_code
            null, null, null, null, null, null, // fake_tick · sur_flag · sur_gb_day_cnt · sur_bf_end_time · out1/out2_scale_change
            KR_VIEW_MAIN_ALL);                  // view_main_yn(필수) N — 종가를 KRX 공식 종가와 맞춘다(상수 주석)

        // 봉은 Output_1 이다. 종가가 stck_prpr(현재가)인 것은 오타가 아니다 — 나무는 봉의 종가를 그 봉 시점의 "현재가" 로 부른다.
        List<NamuKrStockQuoteApiDto.PeriodOutput1> rows =
            NamuResponse.rows(krQuoteApi.period(userRowId, input).output1());

        List<TimedCandle> bars = rows.stream()
            .map(r -> timed(r.bsop_date(), r.bsop_time(), r.stck_oprc(), r.stck_hgpr(), r.stck_lwpr(),
                r.stck_prpr(), r.vol(), zone, KRW, stock.symbol()))
            .filter(Objects::nonNull)
            .sorted(Comparator.comparing(TimedCandle::at))
            .toList();
        return page(bars, rows.size(), query);
    }

    private CandlePage gbCandles(Long userRowId, ResolvedInstrument stock, CandleQuery query) {
        ZoneId zone = SecuritiesTimes.zoneOf(stock.countryCode(), stock.currency());

        // 해외는 8개가 전부 필수다 — 하나만 빠져도 나무가 거절한다.
        var input = new NamuGbStockQuoteApiDto.PeriodRequest(stock.symbol(), endDate(query.cursor(), zone),
            String.valueOf(query.size()), GB_MAXAVG, gbGubun(query.interval()), GB_XTICK_1UNIT, TODAY_CLS_ALL,
            GB_MARKET_REGULAR);

        // trade_date 를 쓰고 bsop_date 는 쓰지 않는다 — 둘 다 오는데 trade_* 만 시각(trade_time)과 짝이 맞는 거래 시점이다.
        List<NamuGbStockQuoteApiDto.PeriodOutput1> rows =
            NamuResponse.rows(gbQuoteApi.period(userRowId, input).output1());

        String currency = stock.currency() == null || stock.currency().isBlank() ? USD : stock.currency();
        List<TimedCandle> bars = rows.stream()
            .map(r -> timed(r.trade_date(), r.trade_time(), NamuMarketCodes.text(r.open_prc()),
                NamuMarketCodes.text(r.high()), NamuMarketCodes.text(r.low()), NamuMarketCodes.text(r.close_prc()),
                NamuMarketCodes.text(r.movolume()), zone, currency, stock.symbol()))
            .filter(Objects::nonNull)
            .sorted(Comparator.comparing(TimedCandle::at))
            .toList();
        return page(bars, rows.size(), query);
    }

    private static String krGubun(CandleInterval interval) {
        return switch (interval) {
            case MINUTE_1 -> KR_GUBUN_MINUTE;
            case WEEK_1 -> KR_GUBUN_WEEK;
            case DAY_1 -> KR_GUBUN_DAY;
        };
    }

    private static String gbGubun(CandleInterval interval) {
        return switch (interval) {
            case MINUTE_1 -> GB_GUBUN_MINUTE;
            case WEEK_1 -> GB_GUBUN_WEEK;
            case DAY_1 -> GB_GUBUN_DAY;
        };
    }

    /**
     * 다음 페이지 커서. <b>나무엔 불투명 커서가 없다</b> — 거슬러 올라가는 수단은 종료일뿐이라 <b>이번 페이지에서 가장
     * 오래된 봉의 하루 전</b>을 돌려준다. <b>분봉은 커서를 주지 않는다</b> — 종료일이 날짜 단위라 하루 안에서 더 과거로 갈
     * 방법이 없다. 요청한 수보다 적게 왔으면 상장 이전까지 다 읽은 것으로 보고 끝낸다.
     */
    private static CandlePage page(List<TimedCandle> bars, int rawRowCount, CandleQuery query) {
        List<SecuritiesCandle> candles = bars.stream().map(TimedCandle::candle).toList();
        if (query.interval() == CandleInterval.MINUTE_1 || bars.isEmpty() || rawRowCount < query.size()) {
            return new CandlePage(candles, null);
        }
        LocalDate oldest = bars.get(0).at().toLocalDate();
        return new CandlePage(candles, YMD.format(oldest.minusDays(1)));
    }

    /**
     * 조회 종료일. 첫 페이지면 거래소 현지 오늘. <b>알아볼 수 없는 커서는 첫 페이지로 되돌린다</b> — 차트를 열어 둔 채
     * 기본 증권사를 바꾸면 화면이 들고 있던 토스 커서가 여기로 넘어온다. 400 으로 거절하면 잘 보던 차트가 에러로 바뀐다.
     */
    private String endDate(String cursor, ZoneId zone) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        if (cursor == null || cursor.isBlank()) {
            return YMD.format(today);
        }
        try {
            return YMD.format(LocalDate.parse(cursor.trim(), YMD));
        } catch (DateTimeException e) {
            log.debug("나무 캔들 - 나무 커서가 아니다. 첫 페이지로 되돌린다: cursor={}", cursor);
            return YMD.format(today);
        }
    }

    /**
     * 봉 한 줄을 공통 모양으로 옮긴다. 날짜나 종가가 없으면 <b>그 봉만</b> 버린다. 시가 · 고가 · 저가가 비면 종가로
     * 채운다 — 그대로 두면 화면이 {@code NaN} 을 받아 캔들 시리즈가 통째로 그려지지 않는다.
     */
    private static TimedCandle timed(String rawDate, String rawTime, String open, String high,
                                     String low, String close, String volume,
                                     ZoneId zone, String currency, String symbol) {
        LocalDate date = candleDate(rawDate);
        String closeText = text(close, null);
        if (date == null || closeText == null) {
            log.debug("나무 캔들 봉 버림 - symbol={}, date={}, close={}", symbol, rawDate, close);
            return null;
        }
        OffsetDateTime at = date.atTime(candleTime(rawTime)).atZone(zone).toOffsetDateTime();
        return new TimedCandle(at, new SecuritiesCandle(
            CANDLE_TIMESTAMP.format(at),
            text(open, closeText), text(high, closeText), text(low, closeText), closeText,
            text(volume, "0"), currency));
    }

    private static String text(String raw, String fallback) {
        return raw == null || raw.isBlank() ? fallback : raw.trim();
    }

    private static LocalDate candleDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim(), YMD);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** {@code HHmmss}. <b>일봉은 시각이 비어 온다</b> — 자정으로 둔다. 자릿수가 모자란 값({@code HHmm})도 0 으로 채운다. */
    private static LocalTime candleTime(String raw) {
        String digits = raw == null ? "" : raw.trim();
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            return LocalTime.MIDNIGHT;
        }
        String padded = (digits + "000000").substring(0, 6);
        try {
            return LocalTime.of(Integer.parseInt(padded.substring(0, 2)),
                Integer.parseInt(padded.substring(2, 4)),
                Integer.parseInt(padded.substring(4, 6)));
        } catch (DateTimeException | NumberFormatException e) {
            return LocalTime.MIDNIGHT;
        }
    }

    // === 환율 ===

    /**
     * 원화 환산 환율. <b>USD → KRW 만 구할 수 있다</b> — 나무 해외 연동이 미국 고정이고, 나무가 주는 건 외화 → 원화
     * 기준환율뿐이다. 그 밖은 상류를 부르지 않고 "못 구했다" 다.
     *
     * <h2>두 경로를 순서대로</h2>
     * <ol>
     *   <li><b>해외 잔고</b>({@code tdt_sby_bse_xcg_rt}) — 그 계좌의 외화 평가에 실제로 적용된 환율이라 잔고 화면과
     *       어긋나지 않는다. 계좌 + USD 보유 종목이 둘 다 있어야 나온다(환율이 종목 행에 실려 온다)</li>
     *   <li><b>해외 현재가</b>({@code currency_prc}) — 종목코드 하나만 있으면 돼 <b>계좌가 없어도</b> 얻는다. 시세 기준
     *       환율이라 1번과 소수점이 다를 수 있어 폴백이다</li>
     * </ol>
     *
     * <p><b>429 면 폴백을 타지 않는다</b> — 곧바로 2순위를 치면 같은 초에 429 를 한 번 더 맞는다(dev 실측 2026-08-28:
     * 두 경로가 30~40ms 간격으로 짝지어 8건). 쉬는 시간은 공통 캐시가 정한다.
     *
     * <p><b>여기서는 던지지 않는다</b> — 자산 평가가 부르는 자리라 예외가 나가면 환율 하나 때문에 평가 전체가 멈춘다.
     *
     * @see <a href="https://www.nhplug.com/llms-full.txt">NH PLUG OpenAPI 전체 스펙</a>
     */
    @Override
    public FxResult getExchangeRate(Long userRowId, String base, String quote) {
        String want = base == null || base.isBlank() ? USD : base.trim().toUpperCase(Locale.ROOT);
        String to = quote == null || quote.isBlank() ? KRW : quote.trim().toUpperCase(Locale.ROOT);
        if (!KRW.equals(to) || !USD.equals(want)) {
            log.debug("나무 환율 조회 불가 - USD→KRW 만 준다: 요청={}→{} (userRowId={})", want, to, userRowId);
            return FxResult.MISSING;
        }

        FxResult fromBalance = fxRateFromBalance(userRowId, want);
        if (fromBalance.rate() != null || fromBalance.rateLimited()) {
            if (fromBalance.rateLimited()) {
                log.warn("나무 환율 - 유량 제한(429). 시세 폴백을 건너뛴다 (userRowId={})", userRowId);
            }
            return fromBalance;
        }
        return fxRateFromQuote(userRowId, want);
    }

    /** 1순위 — 해외 잔고의 당일매매기준환율. */
    private FxResult fxRateFromBalance(Long userRowId, String want) {
        try {
            // 계좌 해석도 try 안이다 — 환경에 맞는 계좌가 없으면 예외가 나는데, 그게 자산 평가 전체를 무너뜨리면 안 된다.
            String account = namuQueryService.resolveAccountNo(userRowId, null);
            if (account == null) {
                log.debug("나무 환율 - 계좌가 없어 잔고 경로를 건너뛴다 (userRowId={})", userRowId);
                return FxResult.MISSING;
            }
            List<NamuGbStockInquiryApiDto.BalanceOutput1> items = NamuResponse.rows(gbInquiryApi.balance(userRowId,
                NamuQueryServiceImpl.usBalanceRequest(account, want), null).body().output1());

            BigDecimal rate = items.stream()
                .filter(h -> want.equalsIgnoreCase(h.cur_cd()))
                .map(NamuGbStockInquiryApiDto.BalanceOutput1::tdt_sby_bse_xcg_rt)
                .filter(r -> r != null && r.signum() > 0)
                .findFirst()
                .orElse(null);
            if (rate == null) {
                log.debug("나무 환율 - 잔고에 {} 보유 종목이 없어 시세 경로로 넘어간다 (userRowId={}, 종목={}건)",
                    want, userRowId, items.size());
            }
            return FxResult.of(rate);
        } catch (BrokerRateLimitException e) {
            // 이 catch 가 RuntimeException 보다 먼저 와야 한다. 아래로 흘리면 429 가 일반 실패로 뭉개져 곧바로 폴백이 나간다.
            return FxResult.RATE_LIMITED;
        } catch (RuntimeException e) {
            log.debug("나무 환율 - 잔고 경로 실패, 시세 경로로 넘어간다 (userRowId={}): {}", userRowId, e.getMessage());
            return FxResult.MISSING;
        }
    }

    /**
     * 2순위 — 해외 현재가의 {@code currency_prc}. 물어볼 종목은 {@code app.namu.fx-probe-symbol}(비면 폴백을 끈다).
     * <b>응답 통화를 반드시 확인한다</b> — 설정된 종목이 미국 상장이 아니게 되면 엉뚱한 통화의 환율을 USD 환율로 쓰게
     * 되는데, 그건 화면에 그럴듯한 숫자로 나가 아무도 못 알아챈다.
     */
    private FxResult fxRateFromQuote(Long userRowId, String want) {
        String probe = namuProperties.getFxProbeSymbol();
        if (probe == null || probe.isBlank()) {
            log.debug("나무 환율 - 시세 폴백이 꺼져 있다(app.namu.fx-probe-symbol 비어 있음) (userRowId={})", userRowId);
            return FxResult.MISSING;
        }
        String symbol = probe.trim();
        try {
            NamuGbStockQuoteApiDto.CurrentOutput0 p = gbQuoteApi.current(userRowId,
                new NamuGbStockQuoteApiDto.CurrentRequest(symbol)).output0();
            if (p == null) {
                log.warn("나무 환율 미확보 - 시세 응답이 비었다 (userRowId={}, 종목={})", userRowId, symbol);
                return FxResult.MISSING;
            }
            if (!want.equalsIgnoreCase(p.currency_unit())) {
                log.warn("나무 환율 미확보 - 폴백 종목의 통화가 다르다: 기대={} 실제={} (userRowId={}, 종목={}). "
                        + "app.namu.fx-probe-symbol 을 미국 상장 종목으로 바꿔라",
                    want, p.currency_unit(), userRowId, symbol);
                return FxResult.MISSING;
            }
            BigDecimal rate = p.currency_prc();
            if (rate == null || rate.signum() <= 0) {
                log.warn("나무 환율 미확보 - 시세의 환율 필드가 비었다 (userRowId={}, 종목={}, currency_prc={})",
                    userRowId, symbol, rate);
                return FxResult.MISSING;
            }
            return FxResult.of(rate);
        } catch (BrokerRateLimitException e) {
            log.warn("나무 환율 조회 실패 - 시세 폴백이 유량 제한에 걸렸다 (userRowId={}, 종목={})", userRowId, symbol);
            return FxResult.RATE_LIMITED;
        } catch (RuntimeException e) {
            log.warn("나무 환율 조회 실패 - 시세 폴백 (userRowId={}, 종목={}): {}", userRowId, symbol, e.getMessage());
            return FxResult.MISSING;
        }
    }
}
