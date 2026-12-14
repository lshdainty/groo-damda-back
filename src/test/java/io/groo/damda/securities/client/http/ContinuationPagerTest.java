package io.groo.damda.securities.client.http;

import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.namu.client.dto.NamuPagedEnvelope;
import io.groo.damda.namu.dto.NamuAccountDto;
import io.groo.damda.securities.client.BrokerTokenManager;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.ratelimit.TestRateLimiters;
import io.groo.damda.securities.config.NamuHttpClientConfig;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.toss.api.dto.TossHistoryApiDto;
import io.groo.damda.toss.api.dto.TossMarketApiDto;
import io.groo.damda.toss.api.dto.TossTradingTrendApiDto;
import io.groo.damda.toss.support.TossUpstreamFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * L0 연속조회 반복기 — 증권사별 표 3종(나무 {@code cts} 헤더 · 토스 {@code cursor} · 토스 {@code before}/{@code until})을
 * 실제 호출 경로로 따라가 보고, 멈추는 규칙(끝 · 같은 표 · 최대 쪽 · 중간 유량 제한)을 잠근다.
 */
@DisplayName("ContinuationPager — 연속조회 반복기")
class ContinuationPagerTest {

    private static final long USER = TossUpstreamFixture.USER;
    private static final long ACCT = 7L;

    @Nested
    @DisplayName("표 3종")
    class Kinds {

        @Test
        @DisplayName("토스 cursor — nextCursor + hasNext 를 따라 거래내역을 끝까지 모은다")
        void tossCursor() {
            TossUpstreamFixture f = new TossUpstreamFixture();
            String base = TossUpstreamFixture.BASE + "/api/v1/transactions?limit=1";
            f.server.expect(requestTo(base)).andRespond(json("""
                {"result":{"transactions":[%s],"nextCursor":"c1","hasNext":true}}""".formatted(tx("BUY"))));
            f.server.expect(requestTo(base.replace("?limit=1", "?cursor=c1&limit=1"))).andRespond(json("""
                {"result":{"transactions":[%s],"nextCursor":"c2","hasNext":false}}""".formatted(tx("SELL"))));

            ContinuationPager.Collected<TossHistoryApiDto.Transaction> all = ContinuationPager.collect((String cursor) -> {
                TossHistoryApiDto.PaginatedTransactionResponse p =
                    f.historyApi.getTransactions(USER, ACCT, null, null, null, cursor, 1);
                return new ContinuationPager.Page<>(p.transactions(),
                    ContinuationPager.nextCursor(p.nextCursor(), p.hasNext()));
            }, 10);

            assertThat(all.items()).extracting(TossHistoryApiDto.Transaction::transactionType).containsExactly("BUY", "SELL");
            assertThat(all.pages()).isEqualTo(2);
            assertThat(all.truncated()).isFalse();   // hasNext=false 면 nextCursor 가 있어도 끝이다
            f.server.verify();
        }

        @Test
        @DisplayName("토스 before — 캔들 nextBefore 를 따라 과거 쪽으로 모은다")
        void tossBefore() {
            TossUpstreamFixture f = new TossUpstreamFixture();
            String base = TossUpstreamFixture.BASE + "/api/v1/candles?symbol=005930&interval=1d&count=1";
            f.server.expect(requestTo(base)).andRespond(json(candles("t2", "\"b1\"")));
            f.server.expect(requestTo(base + "&before=b1")).andRespond(json(candles("t1", "null")));

            ContinuationPager.Collected<TossMarketApiDto.Candle> all = ContinuationPager.collect((String before) -> {
                TossMarketApiDto.CandlePageResponse p = f.marketApi.getCandles(USER, "005930", "1d", 1, before, null);
                return new ContinuationPager.Page<>(p.candles(), ContinuationPager.nextToken(p.nextBefore()));
            }, 10);

            assertThat(all.items()).extracting(TossMarketApiDto.Candle::timestamp).containsExactly("t2", "t1");
            f.server.verify();
        }

        @Test
        @DisplayName("토스 until — 매매 동향 nextUntil 을 따라 모은다 · 빈 문자열은 끝")
        void tossUntil() {
            TossUpstreamFixture f = new TossUpstreamFixture();
            String base = TossUpstreamFixture.BASE + "/api/v1/stocks/005930/investor-trading";
            f.server.expect(requestTo(base)).andRespond(json(investor("2026-10-02", "\"2026-10-01\"")));
            f.server.expect(requestTo(base + "?until=2026-10-01")).andRespond(json(investor("2026-10-01", "\"\"")));

            ContinuationPager.Collected<TossTradingTrendApiDto.StockInvestorTradingRecord> all =
                ContinuationPager.collect((String until) -> {
                    TossTradingTrendApiDto.StockInvestorTradingResponse p =
                        f.tradingTrendApi.getStockInvestorTrading(USER, "005930", null, until);
                    return new ContinuationPager.Page<>(p.records(), ContinuationPager.nextToken(p.nextUntil()));
                }, 10);

            assertThat(all.items()).extracting(TossTradingTrendApiDto.StockInvestorTradingRecord::date)
                .containsExactly("2026-10-02", "2026-10-01");
            assertThat(all.truncated()).isFalse();
            f.server.verify();
        }

        @Test
        @DisplayName("나무 cts — 응답 헤더 cts · cts_flag=Y 를 다음 요청 헤더에 싣고, N 이면 끝")
        void namuCts() {
            NamuProperties props = new NamuProperties();
            props.setBaseUrl("https://api.nhplug.com:8443");
            RestTemplate rt = new NamuHttpClientConfig().namuRestTemplate(props);
            MockRestServiceServer server = MockRestServiceServer.createServer(rt);
            BrokerTokenManagers managers = mock(BrokerTokenManagers.class);
            BrokerTokenManager manager = mock(BrokerTokenManager.class);
            given(managers.of(SecuritiesBroker.NAMU)).willReturn(manager);
            given(manager.authHeaders(USER)).willReturn(new HttpHeaders());
            NamuHttpClient namu = new NamuHttpClient(rt, managers, props, TestRateLimiters.unlimited());
            ParameterizedTypeReference<NamuPagedEnvelope<NamuAccountDto.GbBalanceSummary, NamuAccountDto.GbHolding>>
                type = new ParameterizedTypeReference<>() {
                };

            String url = "https://api.nhplug.com:8443/gbstock/inquiry/v1/balance";
            HttpHeaders more = new HttpHeaders();
            more.set("cts", "K1");
            more.set("cts_flag", "Y");
            HttpHeaders end = new HttpHeaders();
            end.set("cts", "K2");
            end.set("cts_flag", "N");
            server.expect(requestTo(url)).andExpect(headerDoesNotExist("cts"))
                .andRespond(withSuccess(balance("AAPL"), MediaType.APPLICATION_JSON).headers(more));
            server.expect(requestTo(url)).andExpect(header("cts", "K1")).andExpect(header("cts_flag", "Y"))
                .andRespond(withSuccess(balance("MSFT"), MediaType.APPLICATION_JSON).headers(end));

            ContinuationPager.Collected<NamuAccountDto.GbHolding> all = ContinuationPager.collect((NamuHttpClient.Continuation c) -> {
                NamuHttpClient.NamuPage<NamuPagedEnvelope<NamuAccountDto.GbBalanceSummary, NamuAccountDto.GbHolding>> p =
                    namu.exchangePage(USER, "/gbstock/inquiry/v1/balance", Map.of("act_no", "1"), type,
                        c == null ? null : c.cts(), c == null ? null : c.ctsFlag());
                return new ContinuationPager.Page<>(p.body().items(), p.next());
            }, 10);

            assertThat(all.items()).extracting(NamuAccountDto.GbHolding::symbol).containsExactly("AAPL", "MSFT");
            server.verify();
        }
    }

    @Nested
    @DisplayName("멈추는 규칙")
    class Rules {

        /** 쪽 번호를 표로 쓰는 가짜 상류 — 표 n 이면 줄 하나(n)와 다음 표 n+1. */
        private ContinuationPager.Page<Integer, Integer> endless(Integer token) {
            int page = token == null ? 1 : token;
            return new ContinuationPager.Page<>(List.of(page), page + 1);
        }

        @Test
        @DisplayName("최대 쪽 수에 닿으면 멈추고 잘렸다고 알린다")
        void maxPagesTruncates() {
            ContinuationPager.Collected<Integer> all = ContinuationPager.collect(this::endless, 3);

            assertThat(all.items()).containsExactly(1, 2, 3);
            assertThat(all.truncated()).isTrue();
        }

        @Test
        @DisplayName("최대 쪽 수가 1 미만이면 1 쪽만 읽는다")
        void maxPagesAtLeastOne() {
            assertThat(ContinuationPager.collect(this::endless, 0).items()).containsExactly(1);
        }

        @Test
        @DisplayName("상류가 같은 표를 되돌려주면 끝으로 본다 — 무한히 같은 쪽을 받지 않는다")
        void sameTokenStops() {
            List<String> seen = new ArrayList<>();
            ContinuationPager.Collected<String> all = ContinuationPager.collect((String t) -> {
                seen.add(String.valueOf(t));
                return new ContinuationPager.Page<>(List.of("x"), "same");
            }, 10);

            assertThat(seen).containsExactly("null", "same");
            assertThat(all.pages()).isEqualTo(2);
            assertThat(all.truncated()).isFalse();
        }

        @Test
        @DisplayName("둘째 쪽부터 유량 제한이면 모은 데까지 내고 잘렸다고 알린다")
        void rateLimitMidwayTruncates() {
            ContinuationPager.Collected<Integer> all = ContinuationPager.collect((Integer t) -> {
                if (t != null && t == 3) {
                    throw BrokerRateLimitException.selfThrottled(SecuritiesBroker.TOSS);
                }
                return endless(t);
            }, 10);

            assertThat(all.items()).containsExactly(1, 2);
            assertThat(all.pages()).isEqualTo(2);
            assertThat(all.truncated()).isTrue();
        }

        @Test
        @DisplayName("첫 쪽에서 유량 제한이면 그대로 던진다 — 보여 줄 게 없다")
        void rateLimitOnFirstPageThrows() {
            assertThatThrownBy(() -> ContinuationPager.collect((Integer t) -> {
                throw BrokerRateLimitException.selfThrottled(SecuritiesBroker.NAMU);
            }, 10)).isInstanceOf(BrokerRateLimitException.class);
        }

        @Test
        @DisplayName("표 정리 — 빈 문자열은 끝, hasNext=false 면 커서가 있어도 끝, 쪽 줄이 null 이면 빈 목록")
        void tokenHelpers() {
            assertThat(ContinuationPager.nextToken(" ")).isNull();
            assertThat(ContinuationPager.nextToken("a")).isEqualTo("a");
            assertThat(ContinuationPager.nextCursor("c", false)).isNull();
            assertThat(ContinuationPager.nextCursor("c", null)).isNull();
            assertThat(ContinuationPager.nextCursor("c", true)).isEqualTo("c");
            assertThat(new ContinuationPager.Page<String, String>(null, null).items()).isEmpty();
            assertThat(new NamuHttpClient.NamuPage<>(null, "K", "N").next()).isNull();
            assertThat(new NamuHttpClient.NamuPage<>(null, " ", "Y").next()).isNull();
            assertThat(new NamuHttpClient.NamuPage<>(null, "K", "y").next())
                .isEqualTo(new NamuHttpClient.Continuation("K", "y"));
        }
    }

    private static org.springframework.test.web.client.ResponseCreator json(String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }

    private static String tx(String type) {
        return """
            {"transactionType":"%s","marketCountry":"KR","currency":"KRW","symbol":"005930","assetClass":"STOCK",
             "isinCode":null,"quantity":"1","filledPrice":"1","amount":"1","commission":"0","tax":"0","netAmount":"1",
             "exchangeRate":null,"settlementDate":"2026-01-02","settled":true,"transactionTime":null,"isCancellation":false}
            """.formatted(type);
    }

    private static String candles(String ts, String nextBefore) {
        return """
            {"result":{"candles":[{"timestamp":"%s","openPrice":"1","highPrice":"1","lowPrice":"1","closePrice":"1",
             "volume":"1","currency":"KRW"}],"nextBefore":%s}}""".formatted(ts, nextBefore);
    }

    private static String investor(String date, String nextUntil) {
        return """
            {"result":{"nextUntil":%s,"records":[{"date":"%s","individual":null,
             "foreigner":{"buyVolume":"1","sellVolume":"1","netBuyVolume":"0"},
             "institution":{"buyVolume":"1","sellVolume":"1","netBuyVolume":"0","breakdown":null}}]}}"""
            .formatted(nextUntil, date);
    }

    private static String balance(String symbol) {
        return """
            {"rsp_cd":"00000","rsp_msg":"ok",
             "Output_0":{"tot_aet_amt":"1","fc_eal_amt":"1","fc_eal_pls_amt":"0","pft_rt":"0"},
             "Output_1":[{"iem_cd":"%s","iem_nm":"x","cns_bse_bnc_qty":"1","cur_cd":"USD"}]}""".formatted(symbol);
    }
}
