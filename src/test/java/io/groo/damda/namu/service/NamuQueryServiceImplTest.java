package io.groo.damda.namu.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.api.dto.NamuCommonApiDto;
import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuGbStockQuoteApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockQuoteApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.namu.client.NamuJson;
import io.groo.damda.namu.dto.NamuAccountDto;
import io.groo.damda.namu.dto.NamuQuoteDto;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.type.NamuEnvironment;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.service.StockMasterResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 나무 계좌·잔고·환율.
 *
 * <p>국내와 해외는 나무 쪽 엔드포인트도 필드명도 달라, <b>그 차이가 서비스에서 한 모양으로
 * 합쳐지는지</b>를 본다. 환율은 잔고 응답에 얹혀 오는 값이라 계좌가 없으면 못 구한다 —
 * 그때 예외로 터지지 않고 null 로 접히는 것도 함께 지킨다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NamuQueryServiceImplTest {

    private static final long USER = 3L;
    private static final String ACCT = "12345678-01";
    /** 실계좌(acct_type=01). 나무 계좌번호는 11자리다. */
    private static final String LIVE_ACCT = "33333333301";

    @Mock private NamuHttpClient namuHttpClient;
    @Mock private StockMasterRepository stockMasterRepository;
    private final ManualClock clock = new ManualClock(1_000_000L);
    private NamuQueryServiceImpl sut;

    // 설정은 목이 아니라 진짜를 쓴다 — 목이면 TTL·예산이 0 이라 캐시가 죽은 채로 통과한다.
    @BeforeEach
    void setUpService() {
        sut = serviceFor(NamuEnvironment.LIVE);
    }

    private NamuQueryServiceImpl serviceFor(NamuEnvironment environment) {
        NamuProperties properties = new NamuProperties();
        properties.setEnvironment(environment);
        return NamuUpstreamFixture.queryService(namuHttpClient,
            new StockMasterResolver(stockMasterRepository), properties, clock);
    }

    // === 가짜 L1 응답 — 운영과 같은 나무 매퍼로 문서 필드 이름의 맵에서 만든다(레코드 칸이 수십 개라 손으로 못 만든다) ===

    private static final JsonMapper NAMU = NamuJson.configure(JsonMapper.builder()).build();

    /** 칸 이름 · 값 쌍 → 맵. null 값도 싣는다(그 칸이 비어 온 응답). */
    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static <R> R namu(Class<R> type, Object... blocks) {
        Map<String, Object> body = row(blocks);
        body.put("rsp_cd", "00000");
        body.put("rsp_msg", "ok");
        return NAMU.convertValue(body, type);
    }

    /** 국내 현재가 — 예전 시험의 칸 순서(현재가 · 전일종가 · 부호 · 전일대비 · 등락률 · 장 상태) 그대로. */
    private static NamuKrStockQuoteApiDto.CurrentPriceResponse krPrice(String price, String previousClose,
                                                                    String sign, String change, String rate,
                                                                    String marketStatus) {
        return namu(NamuKrStockQuoteApiDto.CurrentPriceResponse.class, "Output_0", row("stck_prpr", price,
            "stck_prdy_clpr", previousClose, "prdy_vrss_sign", sign, "prdy_vrss", change, "prdy_ctrt", rate,
            "market_status", marketStatus));
    }

    /** 해외 현재가 — 현재가 · 기준가 · 부호 · 대비 · 등락률 · 통화 · 원화환산환율 · 시장 구분. */
    private static NamuGbStockQuoteApiDto.CurrentResponse gbPrice(String price, String previousClose, String sign,
                                                               String change, String rate, String currency,
                                                               String fxRate, String marketPeriod) {
        return namu(NamuGbStockQuoteApiDto.CurrentResponse.class, "Output_0", row("trdprc", price,
            "base_prc", previousClose, "netchng_cls", sign, "netchng", change, "pctchng", rate,
            "currency_unit", currency, "currency_prc", fxRate, "marketperiod_cls", marketPeriod));
    }

    private static Map<String, Object> krSummary(String totalAsset, String totalBuy, String totalEval,
                                                 String totalPl, String rate, String deposit, String orderable) {
        return row("tot_aet_amt", totalAsset, "tot_byn_amt", totalBuy, "tot_eal_amt", totalEval,
            "tot_eal_pls", totalPl, "pft_rt", rate, "dca", deposit, "orr_pbl_amt4", orderable);
    }

    private static Map<String, Object> krHolding(String symbol, String name, String qty, String avg, String now,
                                                 String eval, String pl) {
        return row("iem_cd", symbol, "iem_nm", name, "itg_bnc_qty", qty, "phs_pr", avg, "now_pr", now,
            "eal_amt", eval, "eal_pls_amt", pl);
    }

    private static Map<String, Object> gbSummary(String totalAsset, String eval, String pl, String rate) {
        return row("tot_aet_amt", totalAsset, "fc_eal_amt", eval, "fc_eal_pls_amt", pl, "pft_rt", rate);
    }

    private static Map<String, Object> gbHolding(String symbol, String name, String qty, String avg, String now,
                                                 String eval, String pl, String evalKrw, String currency,
                                                 String fxRate, String sellable) {
        return row("iem_cd", symbol, "iem_nm", name, "cns_bse_bnc_qty", qty, "fc_avg_phs_pr", avg,
            "fc_sec_end_pr", now, "fc_eal_amt", eval, "fc_eal_pls_amt", pl, "krw_eal_amt", evalKrw,
            "cur_cd", currency, "tdt_sby_bse_xcg_rt", fxRate, "sll_pbl_qty1", sellable);
    }

    /** L1 요청 레코드 → 문서 이름의 맵(본문 {@code Input_0} 과 같은 모양). */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> asInput(Object request) {
        return NAMU.convertValue(request, Map.class);
    }

    private void givenAccounts(NamuAccountDto.Account... accounts) {
        given(namuHttpClient.call(eq(USER), eq("/n2/acctinfo"), any(), any()))
            .willReturn(namu(NamuCommonApiDto.AcctInfoResponse.class, "Output_0", Arrays.stream(accounts)
                .map(a -> row("acct_no", a.accountNo(), "acct_type", a.accountType())).toList()));
    }

    private void givenKrBalance(Map<String, Object> summary, Map<?, ?>... items) {
        given(namuHttpClient.callPage(eq(USER), eq("/krstock/inquiry/v1/balance"), any(), any(), any()))
            .willReturn(new NamuHttpClient.NamuPage<>(namu(NamuKrStockInquiryApiDto.BalanceResponse.class,
                "Output_0", summary, "Output_1", List.of(items)), null, null));
    }

    private void givenGbBalance(Map<String, Object> summary, Map<?, ?>... items) {
        given(namuHttpClient.callPage(eq(USER), eq("/gbstock/inquiry/v1/balance"), any(), any(), any()))
            .willReturn(new NamuHttpClient.NamuPage<>(namu(NamuGbStockInquiryApiDto.BalanceResponse.class,
                "Output_0", summary, "Output_1", List.of(items)), null, null));
    }

    @Nested
    @DisplayName("시세 다건 — 캐시와 시간 예산")
    class Batch {

        private void givenMaster(String symbol, String country) {
            StockMaster stock = StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
                "KR".equals(country) ? StockMarket.KOSPI : StockMarket.NAS,
                symbol, null, null, symbol, symbol, StockSecurityType.STOCK,
                "KR".equals(country) ? "KRW" : "USD"));
            given(stockMasterRepository.findAllActiveBySymbol(symbol)).willReturn(List.of(stock));
        }

        @Test
        @DisplayName("같은 종목을 다시 물으면 캐시로 답한다 — 자산 화면이 10초마다 폴링한다")
        void secondCallHitsCache() {
            givenMaster("005930", "KR");
            given(namuHttpClient.call(
                    eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any(), any()))
                .willReturn(krPrice("70000", "69500", "2", "500", "0.72", null));

            List<InstrumentRef> refs = List.of(InstrumentRef.of("005930"));
            assertThat(sut.getPrices(USER, refs)).hasSize(1);
            assertThat(sut.getPrices(USER, refs)).hasSize(1);

            // 업스트림은 한 번만 갔다 — 나무엔 다건 시세 API 가 없어 이게 중요하다.
            verify(namuHttpClient, times(1)).call(
                eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any(), any());
        }

        @Test
        @DisplayName("사용자가 다르면 캐시를 공유하지 않는다 — 남의 키로 받은 시세다")
        void cacheIsPerUser() {
            givenMaster("005930", "KR");
            given(namuHttpClient.call(
                    any(Long.class), eq("/krstock/quote/v1/currentPrice"), any(), any(), any()))
                .willReturn(krPrice("70000", "69500", "2", "500", "0.72", null));

            List<InstrumentRef> refs = List.of(InstrumentRef.of("005930"));
            sut.getPrices(USER, refs);
            sut.getPrices(USER + 1, refs);

            verify(namuHttpClient, times(2)).call(
                any(Long.class), eq("/krstock/quote/v1/currentPrice"), any(), any(), any());
        }

        @Test
        @DisplayName("한 종목이 실패해도 나머지는 살린다 — 전체를 접으면 평가가 통째로 멈춘다")
        void oneFailureDoesNotSinkTheBatch() {
            givenMaster("005930", "KR");
            givenMaster("000660", "KR");
            given(namuHttpClient.call(
                    eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any(), any()))
                .willThrow(new IllegalStateException("boom"))
                .willReturn(krPrice("120000", "119000", "2", "1000", "0.84", null));

            assertThat(sut.getPrices(USER,
                List.of(InstrumentRef.of("005930"), InstrumentRef.of("000660")))).hasSize(1);
        }

        @Test
        @DisplayName("마스터에 없는 종목은 건너뛰고 업스트림을 부르지 않는다")
        void unknownSymbolIsSkipped() {
            given(stockMasterRepository.findAllActiveBySymbol("NOPE")).willReturn(List.of());

            assertThat(sut.getPrices(USER, List.of(InstrumentRef.of("NOPE")))).isEmpty();
            verify(namuHttpClient, never()).call(any(Long.class), any(), any(), any(), any());
        }
    }

    @Nested
    @DisplayName("시세 묶음 — 유량 제한을 맞으면 멈추고 지난 값으로 버틴다")
    class RateLimitedBatch {

        private static final String KR_PATH = "/krstock/quote/v1/currentPrice";

        /** 종목별 상류 응답 대본 — 값이 null 이면 429 를 던진다. */
        private final Map<String, Object> script = new java.util.HashMap<>();
        private final List<String> called = new java.util.ArrayList<>();
        private ListAppender<ILoggingEvent> appender;

        @BeforeEach
        void setUp() {
            for (String sym : List.of("A", "B", "C", "D")) {
                StockMaster stock = StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
                    StockMarket.KOSPI, sym, null, null, sym, sym, StockSecurityType.STOCK, "KRW"));
                given(stockMasterRepository.findAllActiveBySymbol(sym)).willReturn(List.of(stock));
            }
            given(namuHttpClient.call(eq(USER), eq(KR_PATH), any(), any(), any()))
                .willAnswer(inv -> {
                    NamuKrStockQuoteApiDto.CurrentPriceRequest input = inv.getArgument(2);
                    String sym = input.iem_cd();
                    called.add(sym);
                    Object r = script.get(sym);
                    if (r instanceof RuntimeException e) {
                        throw e;
                    }
                    return krPrice((String) r, "100", "2", "1", "1.0", "2");
                });
            appender = new ListAppender<>();
            appender.start();
            ((Logger) LoggerFactory.getLogger(NamuQueryServiceImpl.class)).addAppender(appender);
        }

        @org.junit.jupiter.api.AfterEach
        void tearDown() {
            ((Logger) LoggerFactory.getLogger(NamuQueryServiceImpl.class)).detachAppender(appender);
        }

        private List<InstrumentRef> refs(String... symbols) {
            return java.util.Arrays.stream(symbols).map(InstrumentRef::of).toList();
        }

        private List<String> warnings() {
            return appender.list.stream().filter(e -> e.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).toList();
        }

        private void prices(String a, String b, String c, String d) {
            script.put("A", a);
            script.put("B", b);
            script.put("C", c);
            script.put("D", d);
        }

        @Test
        @DisplayName("중간에 429 면 그 묶음의 남은 종목은 상류를 부르지 않는다 — 종목마다 429 를 또 맞던 회귀")
        void stopsCallingAfterRateLimit() {
            prices("101", null, "103", "104");
            script.put("B", io.groo.damda.securities.client.http.BrokerRateLimitException.rejectedUpstream(io.groo.damda.securities.type.SecuritiesBroker.NAMU, new RuntimeException("429")));

            List<NamuQuoteDto.ListQuote> quotes = sut.getListQuotes(USER, refs("A", "B", "C", "D"));

            assertThat(called).containsExactly("A", "B");
            assertThat(quotes).extracting(NamuQuoteDto.ListQuote::symbol).containsExactly("A");
            assertThat(warnings()).singleElement().satisfies(m -> assertThat(m)
                .contains("유량제한").contains("요청=4").contains("신선캐시=0").contains("새로받음=1")
                .contains("지난값=0").contains("빠짐=3"));
        }

        @Test
        @DisplayName("조절기가 자리를 못 줘도(우리가 안 부름) 같은 길 — 남은 종목을 부르지 않는다")
        void selfThrottledAlsoStops() {
            prices("101", "102", "103", "104");
            script.put("A", io.groo.damda.securities.client.http.BrokerRateLimitException.selfThrottled(io.groo.damda.securities.type.SecuritiesBroker.NAMU));

            assertThat(sut.getListQuotes(USER, refs("A", "B", "C"))).isEmpty();
            assertThat(called).containsExactly("A");
        }

        @Test
        @DisplayName("새로 못 받은 종목은 10분 안의 지난 값을 낸다 — 응답 모양은 그대로, 요약에 지난 값 수")
        void servesStaleWithinLimit() {
            prices("101", "102", "103", "104");
            sut.getListQuotes(USER, refs("A", "B", "C"));
            called.clear();

            clock.advance(30_000); // 신선(20초)은 지났고 지난 값 한도(600초) 안
            prices("201", "202", "203", "204");
            script.put("B", io.groo.damda.securities.client.http.BrokerRateLimitException.rejectedUpstream(io.groo.damda.securities.type.SecuritiesBroker.NAMU, new RuntimeException("429")));
            List<NamuQuoteDto.ListQuote> quotes = sut.getListQuotes(USER, refs("A", "B", "C"));

            assertThat(called).containsExactly("A", "B");
            assertThat(quotes).extracting(NamuQuoteDto.ListQuote::symbol).containsExactly("A", "B", "C");
            assertThat(quotes).extracting(q -> q.price().toPlainString()).containsExactly("201", "102", "103");
            assertThat(warnings()).singleElement().satisfies(m -> assertThat(m)
                .contains("요청=3").contains("새로받음=1").contains("지난값=2").contains("빠짐=0"));
        }

        @Test
        @DisplayName("지난 값이 한도(600초)보다 오래됐으면 예전처럼 결과에서 뺀다")
        void dropsTooOldStale() {
            prices("101", "102", "103", "104");
            sut.getListQuotes(USER, refs("A", "B"));

            clock.advance(600_000);
            script.put("A", io.groo.damda.securities.client.http.BrokerRateLimitException.rejectedUpstream(io.groo.damda.securities.type.SecuritiesBroker.NAMU, new RuntimeException("429")));

            assertThat(sut.getListQuotes(USER, refs("A", "B"))).isEmpty();
            assertThat(warnings()).singleElement().satisfies(m -> assertThat(m)
                .contains("지난값=0").contains("빠짐=2"));
        }

        @Test
        @DisplayName("일반 실패(5xx 등)도 지난 값으로 버티지만 묶음은 멈추지 않는다 — 429 만 멈춤 신호다")
        void plainFailureFallsBackWithoutStopping() {
            prices("101", "102", "103", "104");
            sut.getListQuotes(USER, refs("A", "B", "C"));
            called.clear();

            clock.advance(30_000);
            script.put("A", new IllegalStateException("502"));
            List<NamuQuoteDto.ListQuote> quotes = sut.getListQuotes(USER, refs("A", "B", "C"));

            assertThat(called).containsExactly("A", "B", "C");
            assertThat(quotes).hasSize(3);
            assertThat(warnings()).anyMatch(m -> m.contains("실패1") && m.contains("지난값=1"));
        }

        @Test
        @DisplayName("getFreshPrices(스냅샷용)는 지난 값을 쓰지 않는다 — 신선 캐시와 새로 받은 값만")
        void freshPricesNeverUseStale() {
            prices("101", "102", "103", "104");
            sut.getListQuotes(USER, refs("A", "B"));

            clock.advance(10_000); // A · B 모두 아직 신선
            assertThat(sut.getFreshPrices(USER, refs("A", "B"))).hasSize(2);

            clock.advance(20_000); // 이제 둘 다 지난 값
            script.put("A", io.groo.damda.securities.client.http.BrokerRateLimitException.rejectedUpstream(io.groo.damda.securities.type.SecuritiesBroker.NAMU, new RuntimeException("429")));
            assertThat(sut.getFreshPrices(USER, refs("A", "B"))).isEmpty();
            // 같은 상태에서 화면 경로는 지난 값을 낸다.
            assertThat(sut.getPrices(USER, refs("A", "B"))).hasSize(2);
        }

        @Test
        @DisplayName("유량 자리 대기는 남은 시간 예산을 넘지 않는다")
        void passesRemainingBudgetAsMaxWait() {
            prices("101", "102", "103", "104");
            sut.getListQuotes(USER, refs("A"));

            ArgumentCaptor<java.time.Duration> wait = ArgumentCaptor.forClass(java.time.Duration.class);
            verify(namuHttpClient).call(eq(USER), eq(KR_PATH), any(), any(), wait.capture());
            assertThat(wait.getValue()).isPositive().isLessThanOrEqualTo(java.time.Duration.ofMillis(4_000));
        }

        @Test
        @DisplayName("문제가 없던 묶음은 요약을 남기지 않는다")
        void noSummaryWhenClean() {
            prices("101", "102", "103", "104");
            sut.getListQuotes(USER, refs("A", "B"));
            sut.getListQuotes(USER, refs("A", "B")); // 신선 캐시

            assertThat(warnings()).isEmpty();
        }
    }

    @Nested
    @DisplayName("목록 시세 + 장 상태 — /namu/prices (13b-0 줄 8)")
    class ListQuotes {

        private void givenMaster(String symbol, StockMarket market, String currency) {
            StockMaster stock = StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
                market, symbol, null, null, symbol, symbol, StockSecurityType.STOCK, currency));
            given(stockMasterRepository.findAllActiveBySymbol(symbol)).willReturn(List.of(stock));
        }

        @Test
        @DisplayName("국내는 market_status, 미국은 marketperiod_cls 가 장 상태 어휘로 붙고 공용 PriceQuote 는 그대로다")
        void carriesMarketState() {
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            givenMaster("AAPL", StockMarket.NAS, "USD");
            given(namuHttpClient.call(
                    eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any(), any()))
                .willReturn(krPrice("70000", "69500", "2", "500", "0.72", "A"));
            given(namuHttpClient.call(
                    eq(USER), eq("/gbstock/quote/v1/current"), any(), any(), any()))
                .willReturn(gbPrice("185.70", "184.00", "2", "1.70", "0.92", "USD", "1383.50", "3"));

            List<NamuQuoteDto.ListQuote> quotes = sut.getListQuotes(USER,
                List.of(InstrumentRef.of("005930"), InstrumentRef.of("AAPL")));

            assertThat(quotes).extracting(NamuQuoteDto.ListQuote::symbol).containsExactly("005930", "AAPL");
            assertThat(quotes).extracting(NamuQuoteDto.ListQuote::marketState)
                .containsExactly("SINGLE_PRICE", "DAYTIME");
            assertThat(quotes.get(0).price()).isEqualByComparingTo("70000");
            assertThat(quotes.get(0).previousClose()).isEqualByComparingTo("69500");
            assertThat(quotes.get(1).currency()).isEqualTo("USD");
            // 같은 호출을 getPrices 로 하면 캐시에서 PriceQuote 로 답한다(상류는 다시 안 나간다).
            List<PriceQuote> prices = sut.getPrices(USER, List.of(InstrumentRef.of("005930")));
            assertThat(prices).singleElement().satisfies(p -> {
                assertThat(p.symbol()).isEqualTo("005930");
                assertThat(p.previousClose()).isEqualByComparingTo("69500");
            });
            verify(namuHttpClient, times(1)).call(
                eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any(), any());
        }

        @Test
        @DisplayName("모르는 장 상태 코드는 null — 시장 띠가 그 시장을 그리지 않는다")
        void unknownStateIsNull() {
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            given(namuHttpClient.call(
                    eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any(), any()))
                .willReturn(krPrice("70000", "69500", "2", "500", "0.72", "?"));

            assertThat(sut.getListQuotes(USER, List.of(InstrumentRef.of("005930"))))
                .singleElement().extracting(NamuQuoteDto.ListQuote::marketState).isNull();
        }

        @Test
        @DisplayName("캐시 키에 사용자가 들어간다 — 사용자 둘이 같은 종목을 물으면 상류를 두 번 부른다")
        void cacheKeyContainsUser() {
            givenMaster("005930", StockMarket.KOSPI, "KRW");
            given(namuHttpClient.call(
                    any(Long.class), eq("/krstock/quote/v1/currentPrice"), any(), any(), any()))
                .willReturn(krPrice("70000", "69500", "2", "500", "0.72", "1"));

            sut.getListQuotes(USER, List.of(InstrumentRef.of("005930")));
            sut.getListQuotes(USER + 1, List.of(InstrumentRef.of("005930")));

            verify(namuHttpClient, times(2)).call(
                any(Long.class), eq("/krstock/quote/v1/currentPrice"), any(), any(), any());
        }
    }

    @Nested
    @DisplayName("국내 시세 — 거래소 코드")
    class KrMarketCode {

        @BeforeEach
        void givenPrice() {
            given(namuHttpClient.call(
                    eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any()))
                .willReturn(krPrice("70000", "69500", "5", "500", "0.72", null));
        }

        @Test
        @DisplayName("미지정이면 KRX 로 나간다")
        void defaultsToKrx() {
            sut.getKrPrice(USER, "005930", null);

            assertThat(capturedBody()).containsEntry("market_cd", "KRX");
        }

        @Test
        @DisplayName("소문자도 대문자로 맞춰 보낸다 — 나무는 KRX 만 안다")
        void normalizesCase() {
            sut.getKrPrice(USER, "005930", "nxt");

            assertThat(capturedBody()).containsEntry("market_cd", "NXT");
        }

        @Test
        @DisplayName("StockMarket 어휘(KOSPI)를 태우면 400 으로 거절한다 — 예전엔 그 종목만 조용히 비었다")
        void rejectsStockMarketVocabulary() {
            // 이름이 같아서(marketCode) 다음 사람이 실제로 헷갈리는 값이다. 나무는 모르는 값을
            // 받으면 빈 응답을 주고, 화면에는 예외 없이 '—' 만 남는다.
            assertThatThrownBy(() -> sut.getKrPrice(USER, "005930", "KOSPI"))
                .isInstanceOf(InvalidValueException.class);

            verify(namuHttpClient, never()).call(anyLong(), any(), any(), any());
        }

        private Map<String, Object> capturedBody() {
            ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
            verify(namuHttpClient).call(eq(USER), eq("/krstock/quote/v1/currentPrice"),
                body.capture(), any());
            return asInput(body.getValue());
        }
    }

    @Nested
    @DisplayName("시세 — 전일 종가")
    class PreviousClose {

        private void givenKrPrice(NamuKrStockQuoteApiDto.CurrentPriceResponse p) {
            given(namuHttpClient.call(
                    eq(USER), eq("/krstock/quote/v1/currentPrice"), any(), any()))
                .willReturn(p);
        }

        @Test
        @DisplayName("응답의 전일 종가를 그대로 쓴다 — 전일대비로 역산하지 않는다")
        void usesDirectField() {
            // 부호코드를 '하락'(5)으로 줘도 전일 종가 필드가 이기는지 본다.
            givenKrPrice(krPrice("70000", "69500", "5", "500", "0.72", null));

            assertThat(sut.getKrPrice(USER, "005930", "KRX").previousClose())
                .isEqualByComparingTo(new BigDecimal("69500"));
        }

        @Test
        @DisplayName("전일 종가가 비면 전일대비로 역산한다 — 상승(2)이면 현재가에서 뺀다")
        void fallsBackToSignedChange() {
            givenKrPrice(krPrice("70000", "", "2", "500", "0.72", null));

            assertThat(sut.getKrPrice(USER, "005930", "KRX").previousClose())
                .isEqualByComparingTo(new BigDecimal("69500"));
        }

        @Test
        @DisplayName("하락(5)이면 현재가에 더한다")
        void fallbackHandlesDown() {
            givenKrPrice(krPrice("70000", null, "5", "500", "-0.71", null));

            assertThat(sut.getKrPrice(USER, "005930", "KRX").previousClose())
                .isEqualByComparingTo(new BigDecimal("70500"));
        }

        @Test
        @DisplayName("모르는 부호코드면 방향을 찍지 않고 비운다 — 찍었다 틀리면 등락이 뒤집힌다")
        void unknownSignYieldsNull() {
            givenKrPrice(krPrice("70000", null, "9", "500", "0.72", null));

            assertThat(sut.getKrPrice(USER, "005930", "KRX").previousClose()).isNull();
        }

        @Test
        @DisplayName("해외도 base_prc 를 그대로 쓰고 통화를 함께 싣는다")
        void overseasUsesBasePrice() {
            given(namuHttpClient.call(
                    eq(USER), eq("/gbstock/quote/v1/current"), any(), any()))
                .willReturn(gbPrice("185.70", "184.00", "2", "1.70", "0.92", "USD", "1383.50", null));

            PriceQuote q = sut.getGbPrice(USER, "AAPL");

            assertThat(q.currency()).isEqualTo("USD");
            assertThat(q.previousClose()).isEqualByComparingTo(new BigDecimal("184.00"));
        }
    }

    @Nested
    @DisplayName("보유 종목")
    class Holdings {

        @Test
        @DisplayName("국내 — 잔고 요약과 종목별을 한 모양으로 합친다")
        void domestic() {
            givenAccounts(NamuAccountDto.Account.of(ACCT, "01"));
            givenKrBalance(
                krSummary("1000000", "900000", "1000000", "100000", "11.1", "50000", "48000"),
                krHolding("005930", "삼성전자", "10", "65000", "70000", "700000", "50000"));

            NamuAccountDto.Holdings h = sut.getHoldings(USER, null, "KRW");

            assertThat(h.accountNo()).isEqualTo(ACCT);
            assertThat(h.currency()).isEqualTo("KRW");
            assertThat(h.totalEvalAmount()).isEqualTo("1000000");
            assertThat(h.items()).singleElement().satisfies(i -> {
                assertThat(i.symbol()).isEqualTo("005930");
                assertThat(i.name()).isEqualTo("삼성전자");
                assertThat(i.quantity()).isEqualTo("10");
                // 국내 잔고 Output_1 에는 매도가능 칸이 없다.
                assertThat(i.sellableQuantity()).isNull();
            });
            // 13b-0 — 버리던 예수금(dca)과 100% 주문가능금액(orr_pbl_amt4)을 받는다.
            assertThat(h.deposit()).isEqualTo("50000");
            assertThat(h.orderableAmount()).isEqualTo("48000");
        }

        @Test
        @DisplayName("해외 — 한글명이 비면 null 이다. 영문명 칸은 문서(2026-12-03)에 없어 읽지 않는다")
        void overseasBlankNameIsNull() {
            givenAccounts(NamuAccountDto.Account.of(ACCT, "01"));
            givenGbBalance(
                gbSummary("2000000", "1500", "300", "20.0"),
                gbHolding("AAPL", "", "5", "180", "185.7", "928.5", "50", "1284000", "USD", "1383.50", "5"));

            NamuAccountDto.Holdings h = sut.getHoldings(USER, ACCT, "USD");

            assertThat(h.currency()).isEqualTo("USD");
            assertThat(h.items()).singleElement()
                .extracting(NamuAccountDto.HoldingItem::name).isNull();
            // 요약도 종목과 같은 외화 기준이어야 한다 — 원화 합을 섞으면 USD 를 붙여 보여주게 된다.
            assertThat(h.totalEvalAmount()).isEqualTo("1500");
            // 13b-0 — 미국은 매도가능수량(sll_pbl_qty1)을 싣고, 예수금·주문가능 칸은 없다.
            assertThat(h.items().get(0).sellableQuantity()).isEqualTo("5");
            assertThat(h.deposit()).isNull();
            assertThat(h.orderableAmount()).isNull();
        }

        @Test
        @DisplayName("계좌가 없으면 빈 잔고 — 예외로 터뜨리지 않는다")
        void noAccount() {
            givenAccounts();

            NamuAccountDto.Holdings h = sut.getHoldings(USER, null, "KRW");

            assertThat(h.items()).isEmpty();
            assertThat(h.totalEvalAmount()).isEqualTo("0");
        }

    }

    /**
     * <b>이 버그가 난 자리다.</b> 예전 코드는 {@code accounts.get(0)} 으로 첫 계좌를 집었는데,
     * 나무는 계좌구분({@code acct_type})이 그 계좌를 쓸 수 있는 도메인을 정한다
     * (운영 01·02 / 모의투자 03). 실제 사용자 목록이 {@code 03·03·01·03} 순으로 와서
     * 운영 도메인에 모의투자 계좌가 나갔고 {@code rsp_cd=11165} 로 거절당했다.
     * 목록 순서는 우리가 정하는 게 아니므로 순서에 기대지 않는지를 그 실제 순서로 고정한다.
     */
    @Nested
    @DisplayName("계좌 선택 — 환경과 계좌구분")
    class AccountSelection {

        /** 사용자 실측 순서. 모의투자(03)가 앞에 셋, 운영(01)이 세 번째. */
        private void givenRealWorldAccounts() {
            givenAccounts(
                NamuAccountDto.Account.of("11111111103", "03"),
                NamuAccountDto.Account.of("22222222203", "03"),
                NamuAccountDto.Account.of(LIVE_ACCT, "01"),
                NamuAccountDto.Account.of("44444444403", "03"));
        }

        @Test
        @DisplayName("운영 환경 — 목록 앞이 모의투자(03)여도 운영 계좌(01)를 고른다")
        void liveSkipsMockAccountsEvenWhenTheyComeFirst() {
            givenRealWorldAccounts();
            givenKrBalance(null);

            assertThat(sut.getHoldings(USER, null, "KRW").accountNo()).isEqualTo(LIVE_ACCT);
            assertThat(capturedKrBalanceInput()).containsEntry("act_no", LIVE_ACCT);
        }

        @Test
        @DisplayName("모의투자 환경 — 같은 목록에서 모의투자 계좌(03)를 고른다")
        void mockPicksMockAccount() {
            givenRealWorldAccounts();
            givenKrBalance(null);

            assertThat(serviceFor(NamuEnvironment.MOCK).getHoldings(USER, null, "KRW").accountNo())
                .isEqualTo("11111111103");
        }

        @Test
        @DisplayName("운영 환경에 모의투자 계좌만 있으면 원인을 말한다 — 502 로 뭉뚱그리지 않는다")
        void liveWithOnlyMockAccountsFailsWithReason() {
            givenAccounts(NamuAccountDto.Account.of("11111111103", "03"),
                NamuAccountDto.Account.of("22222222203", "03"));

            assertThatThrownBy(() -> sut.getHoldings(USER, null, "KRW"))
                .isInstanceOf(InvalidValueException.class)
                .extracting(e -> ((InvalidValueException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.SECURITIES_ACCOUNT_ENVIRONMENT_UNAVAILABLE);

            verify(namuHttpClient, never()).callPage(anyLong(), eq("/krstock/inquiry/v1/balance"), any(), any(), any());
        }

        @Test
        @DisplayName("모의투자 환경에 운영 계좌만 있어도 같은 이유로 막는다 — 반대 방향도 사고다")
        void mockWithOnlyLiveAccountsFails() {
            givenAccounts(NamuAccountDto.Account.of(LIVE_ACCT, "01"));

            assertThatThrownBy(() -> serviceFor(NamuEnvironment.MOCK).getHoldings(USER, null, "KRW"))
                .isInstanceOf(InvalidValueException.class);
        }

        @Test
        @DisplayName("다른 환경의 계좌를 넘기면 거절한다 — 그냥 태우면 업스트림이 계좌오류로 거절한다")
        void rejectsAccountFromAnotherEnvironment() {
            givenRealWorldAccounts();

            assertThatThrownBy(() -> sut.getHoldings(USER, "11111111103", "KRW"))
                .isInstanceOf(InvalidValueException.class)
                .extracting(e -> ((InvalidValueException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.SECURITIES_ACCOUNT_ENVIRONMENT_MISMATCH);

            verify(namuHttpClient, never()).callPage(anyLong(), eq("/krstock/inquiry/v1/balance"), any(), any(), any());
        }

        @Test
        @DisplayName("내 계좌가 아닌 번호를 넘기면 거절한다")
        void rejectsUnknownAccount() {
            givenRealWorldAccounts();

            assertThatThrownBy(() -> sut.getHoldings(USER, "99999999999", "KRW"))
                .isInstanceOf(InvalidValueException.class)
                .extracting(e -> ((InvalidValueException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.SECURITIES_ACCOUNT_NOT_FOUND);
        }

        @Test
        @DisplayName("같은 환경의 계좌를 넘기면 그대로 쓴다")
        void acceptsAccountOfCurrentEnvironment() {
            givenRealWorldAccounts();
            givenKrBalance(null);

            assertThat(sut.getHoldings(USER, LIVE_ACCT, "KRW").accountNo()).isEqualTo(LIVE_ACCT);
        }

        @Test
        @DisplayName("계좌 목록은 거르지 않고 전부 준다 — 쓸 수 있는지만 usable 로 표시한다")
        void accountListIsNotFiltered() {
            givenRealWorldAccounts();

            assertThat(sut.getAccounts(USER)).hasSize(4)
                .filteredOn(a -> Boolean.TRUE.equals(a.usable()))
                .extracting(NamuAccountDto.Account::accountNo)
                .containsExactly(LIVE_ACCT);

            assertThat(serviceFor(NamuEnvironment.MOCK).getAccounts(USER))
                .filteredOn(a -> Boolean.TRUE.equals(a.usable())).hasSize(3);
        }

        @Test
        @DisplayName("계좌번호는 로그에 전체가 남지 않는다 — 뒤 4자리만")
        void accountNumberNeverReachesLogsInFull() {
            ListAppender<ILoggingEvent> appender = attachAppender();
            try {
                givenRealWorldAccounts();
                givenKrBalance(null);
                sut.getHoldings(USER, null, "KRW");

                assertThatThrownBy(() -> serviceFor(NamuEnvironment.MOCK).getHoldings(USER, LIVE_ACCT, "KRW"))
                    .isInstanceOf(InvalidValueException.class);

                assertThat(appender.list).isNotEmpty();
                assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                    .noneMatch(m -> m.contains(LIVE_ACCT))
                    .noneMatch(m -> m.contains("11111111103"));
            } finally {
                detachAppender(appender);
            }
        }

        @Test
        @DisplayName("마스킹은 뒤 4자리만 남기고, 짧은 값은 통째로 가린다")
        void maskKeepsOnlyLastFour() {
            assertThat(NamuQueryServiceImpl.maskAccountNo("12345678901")).isEqualTo("****8901");
            assertThat(NamuQueryServiceImpl.maskAccountNo("123")).isEqualTo("****");
            assertThat(NamuQueryServiceImpl.maskAccountNo(null)).isEqualTo("(없음)");
            assertThat(NamuQueryServiceImpl.maskAccountNo("  ")).isEqualTo("(없음)");
        }

        private Map<String, Object> capturedKrBalanceInput() {
            ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
            verify(namuHttpClient).callPage(eq(USER), eq("/krstock/inquiry/v1/balance"),
                body.capture(), any(), any());
            return asInput(body.getValue());
        }

        private ListAppender<ILoggingEvent> attachAppender() {
            Logger logger = (Logger) LoggerFactory.getLogger(NamuQueryServiceImpl.class);
            logger.setLevel(Level.DEBUG);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            return appender;
        }

        private void detachAppender(ListAppender<ILoggingEvent> appender) {
            ((Logger) LoggerFactory.getLogger(NamuQueryServiceImpl.class)).detachAppender(appender);
        }
    }

    @Nested
    @DisplayName("환율")
    class Fx {

        /** 시세 폴백 스텁 — 해외 현재가의 {@code currency_prc} 가 2순위 환율이다. */
        private void givenGbQuote(String currencyUnit, String currencyPrc) {
            given(namuHttpClient.call(
                    eq(USER), eq("/gbstock/quote/v1/current"), any(), any()))
                .willReturn(gbPrice("185.70", "184.00", "2", "1.70", "0.92",
                    currencyUnit, currencyPrc, null));
        }

        @Test
        @DisplayName("1순위 — 환율은 종목 행(Output_1)에서 읽는다. 계좌 요약엔 없다")
        void fromHoldingRow() {
            givenAccounts(NamuAccountDto.Account.of(ACCT, "01"));
            givenGbBalance(gbSummary("0", "0", "0", "0"),
                gbHolding("AAPL", "애플", "5", "180", "185.7",
                    "928.5", "28.5", "1284000", "USD", "1383.50", "5"));

            assertThat(sut.getFxRate(USER, "USD")).isEqualByComparingTo(new BigDecimal("1383.50"));

            // 잔고가 줬으면 시세는 안 부른다 — 계좌 평가에 실제 적용된 값이 이긴다.
            then(namuHttpClient).should(never())
                .call(eq(USER), eq("/gbstock/quote/v1/current"), any(), any());
        }

        @Test
        @DisplayName("2순위 — 같은 통화 보유가 없으면 시세의 currency_prc 로 넘어간다")
        void fallsBackWhenCurrencyNotHeld() {
            givenAccounts(NamuAccountDto.Account.of(ACCT, "01"));
            givenGbBalance(gbSummary("0", "0", "0", "0"),
                gbHolding("7203", "도요타", "10", "2000", "2100",
                    "21000", "1000", "200000", "JPY", "9.12", null));
            givenGbQuote("USD", "1381.20");

            assertThat(sut.getFxRate(USER, "USD")).isEqualByComparingTo(new BigDecimal("1381.20"));
        }

        @Test
        @DisplayName("2순위 — 계좌가 없어도 환율을 구한다. 시세는 계좌를 안 탄다")
        void fallsBackWhenNoAccount() {
            givenAccounts();
            givenGbQuote("USD", "1379.00");

            assertThat(sut.getFxRate(USER, "USD")).isEqualByComparingTo(new BigDecimal("1379.00"));
        }

        @Test
        @DisplayName("2순위 — 잔고 조회가 실패해도 시세로 넘어간다")
        void fallsBackWhenBalanceFails() {
            givenAccounts(NamuAccountDto.Account.of(ACCT, "01"));
            willThrow(new IllegalStateException("boom"))
                .given(namuHttpClient).callPage(eq(USER), eq("/gbstock/inquiry/v1/balance"), any(), any(), any());
            givenGbQuote("USD", "1385.75");

            assertThat(sut.getFxRate(USER, "USD")).isEqualByComparingTo(new BigDecimal("1385.75"));
        }

        @Test
        @DisplayName("2순위 — 보유 종목이 없어도 시세로 구한다")
        void fallsBackWhenNoHoldings() {
            givenAccounts(NamuAccountDto.Account.of(ACCT, "01"));
            givenGbBalance(null);
            givenGbQuote("USD", "1380.10");

            assertThat(sut.getFxRate(USER, "USD")).isEqualByComparingTo(new BigDecimal("1380.10"));
        }

        @Test
        @DisplayName("둘 다 못 구하면 null — 그때만 호출부가 외화 평가를 접는다")
        void nullWhenBothPathsFail() {
            givenAccounts();
            // 시세 응답 없음(목 기본값 null).

            assertThat(sut.getFxRate(USER, "USD")).isNull();
        }

        @Test
        @DisplayName("폴백 종목의 통화가 다르면 쓰지 않는다 — 조용히 틀린 환율이 화면에 나간다")
        void nullWhenProbeCurrencyDiffers() {
            givenAccounts();
            givenGbQuote("JPY", "891.50");

            assertThat(sut.getFxRate(USER, "USD")).isNull();
        }
    }

    @Test
    @DisplayName("계좌목록조회는 입력이 없어도 Input_0 봉투를 지킨다")
    void accountsKeepEnvelope() {
        givenAccounts(NamuAccountDto.Account.of(ACCT, "01"));

        assertThat(sut.getAccounts(USER)).hasSize(1);
        verify(namuHttpClient).call(eq(USER), eq("/n2/acctinfo"), eq(Map.of()), any());
    }
}
