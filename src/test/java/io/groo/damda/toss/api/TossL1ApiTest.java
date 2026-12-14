package io.groo.damda.toss.api;

import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.support.TossUpstreamFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.groo.damda.toss.client.TossRateLimitGroup.ACCOUNT;
import static io.groo.damda.toss.client.TossRateLimitGroup.ASSET;
import static io.groo.damda.toss.client.TossRateLimitGroup.CONDITIONAL_ORDER_HISTORY;
import static io.groo.damda.toss.client.TossRateLimitGroup.MARKET_DATA;
import static io.groo.damda.toss.client.TossRateLimitGroup.MARKET_DATA_CHART;
import static io.groo.damda.toss.client.TossRateLimitGroup.MARKET_INDICATOR;
import static io.groo.damda.toss.client.TossRateLimitGroup.MARKET_INDICATOR_CHART;
import static io.groo.damda.toss.client.TossRateLimitGroup.MARKET_INFO;
import static io.groo.damda.toss.client.TossRateLimitGroup.ORDER_HISTORY;
import static io.groo.damda.toss.client.TossRateLimitGroup.ORDER_INFO;
import static io.groo.damda.toss.client.TossRateLimitGroup.RANKING;
import static io.groo.damda.toss.client.TossRateLimitGroup.SECTOR;
import static io.groo.damda.toss.client.TossRateLimitGroup.SECTOR_RANKING;
import static io.groo.damda.toss.client.TossRateLimitGroup.STOCK;
import static io.groo.damda.toss.client.TossRateLimitGroup.STOCK_ALL;
import static io.groo.damda.toss.client.TossRateLimitGroup.STOCK_TRADING_TREND;
import static io.groo.damda.toss.client.TossRateLimitGroup.TRANSACTION;
import static io.groo.damda.toss.support.TossUpstreamFixture.BASE;
import static io.groo.damda.toss.support.TossUpstreamFixture.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 토스 L1 — API 36개를 <b>문서의 200 응답 예시 전부</b>로 태운다(가짜 상류, 실제 키 아님).
 *
 * <p>API 마다 셋을 본다.
 * <ol>
 *   <li><b>요청</b> — 메서드 · 경로 · 쿼리(문서 이름 그대로, null 은 생략) · 인증 헤더 · 계좌 헤더(있어야 할 때만).</li>
 *   <li><b>원본 DTO 파싱</b> — 받은 레코드를 다시 JSON 으로 쓴 것이 문서 예시의 {@code result} 와 같아야 한다
 *       (null 칸은 양쪽에서 걷고 비교). 레코드가 문서 필드를 하나라도 빠뜨리거나 이름 · 타입을 틀리면 여기서 깨진다.</li>
 *   <li><b>유량 그룹</b> — 문서 표기의 그룹 조절기만 지났는지.</li>
 * </ol>
 * 고정 응답은 {@code src/test/resources/toss/l1/<operationId>.json}(openapi.json v1.2.32 의 examples 그대로)이다.
 */
@DisplayName("토스 L1 API — 문서 예시 고정 응답")
class TossL1ApiTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** API 한 건의 기대 — operationId · 그룹 · 기대 URL(경로+쿼리) · 계좌 헤더 · 부르는 법. */
    private record Case(String operationId, TossRateLimitGroup group, String url, Long accountSeq,
                        Function<TossUpstreamFixture, Object> call) {
    }

    private static final long ACCT = 7L;

    private static List<Case> cases() {
        return List.of(
            // 시세
            new Case("getOrderbook", MARKET_DATA, "/api/v1/orderbook?symbol=005930", null,
                f -> f.marketApi.getOrderbook(USER, "005930")),
            new Case("getPrices", MARKET_DATA, "/api/v1/prices?symbols=005930%2CAAPL", null,
                f -> f.marketApi.getPrices(USER, "005930,AAPL")),
            new Case("getTrades", MARKET_DATA, "/api/v1/trades?symbol=005930&count=30", null,
                f -> f.marketApi.getTrades(USER, "005930", 30)),
            new Case("getPriceLimit", MARKET_DATA, "/api/v1/price-limits?symbol=005930", null,
                f -> f.marketApi.getPriceLimit(USER, "005930")),
            new Case("getCandles", MARKET_DATA_CHART,
                "/api/v1/candles?symbol=005930&interval=1d&count=100&before=2026-01-01T00%3A00%3A00%2B09%3A00&adjusted=false",
                null, f -> f.marketApi.getCandles(USER, "005930", "1d", 100, "2026-01-01T00:00:00+09:00", false)),
            // 종목
            new Case("getStocks", STOCK, "/api/v1/stocks?symbols=005930", null,
                f -> f.stockApi.getStocks(USER, "005930")),
            new Case("listStocks", STOCK_ALL,
                "/api/v1/stocks/all?market=KOSPI&status=ACTIVE&securityType=STOCK&commonShare=true", null,
                f -> f.stockApi.listStocks(USER, "KOSPI", "ACTIVE", "STOCK", true)),
            new Case("getStockWarnings", STOCK, "/api/v1/stocks/005930/warnings", null,
                f -> f.stockApi.getStockWarnings(USER, "005930")),
            // 매매 동향
            new Case("getStockInvestorTrading", STOCK_TRADING_TREND,
                "/api/v1/stocks/005930/investor-trading?count=10&until=2026-10-01", null,
                f -> f.tradingTrendApi.getStockInvestorTrading(USER, "005930", 10, "2026-10-01")),
            new Case("getStockProgramTrades", STOCK_TRADING_TREND, "/api/v1/stocks/005930/program-trades", null,
                f -> f.tradingTrendApi.getStockProgramTrades(USER, "005930", null, null)),
            new Case("getStockShortSelling", STOCK_TRADING_TREND, "/api/v1/stocks/005930/short-selling?count=5", null,
                f -> f.tradingTrendApi.getStockShortSelling(USER, "005930", 5, null)),
            new Case("getStockCreditTrades", STOCK_TRADING_TREND,
                "/api/v1/stocks/005930/credit-trades?until=2026-09-30", null,
                f -> f.tradingTrendApi.getStockCreditTrades(USER, "005930", null, "2026-09-30")),
            new Case("getStockSecuritiesLending", STOCK_TRADING_TREND,
                "/api/v1/stocks/005930/securities-lending", null,
                f -> f.tradingTrendApi.getStockSecuritiesLending(USER, "005930", null, null)),
            // 시장 정보
            new Case("getExchangeRate", MARKET_INFO, "/api/v1/exchange-rate?baseCurrency=USD&quoteCurrency=KRW", null,
                f -> f.marketInfoApi.getExchangeRate(USER, "USD", "KRW", null)),
            new Case("getKrMarketCalendar", MARKET_INFO, "/api/v1/market-calendar/KR?date=2026-10-01", null,
                f -> f.marketInfoApi.getKrMarketCalendar(USER, "2026-10-01")),
            new Case("getUsMarketCalendar", MARKET_INFO, "/api/v1/market-calendar/US", null,
                f -> f.marketInfoApi.getUsMarketCalendar(USER, null)),
            // 랭킹
            new Case("getRankings", RANKING,
                "/api/v1/rankings?type=TOP_GAINERS&marketCountry=KR&duration=1d&excludeInvestmentCaution=true&count=20",
                null, f -> f.rankingApi.getRankings(USER, "TOP_GAINERS", "KR", "1d", true, 20)),
            new Case("getInvestorTradingRankings", RANKING, "/api/v1/rankings/investor-trading?count=50", null,
                f -> f.rankingApi.getInvestorTradingRankings(USER, 50)),
            // 시장 지표
            new Case("getMarketIndicatorPrices", MARKET_INDICATOR, "/api/v1/market-indicators/prices?symbols=KOSPI", null,
                f -> f.indicatorApi.getMarketIndicatorPrices(USER, "KOSPI")),
            new Case("getMarketIndicatorCandles", MARKET_INDICATOR_CHART,
                "/api/v1/market-indicators/KOSPI/candles?interval=1d&count=50", null,
                f -> f.indicatorApi.getMarketIndicatorCandles(USER, "KOSPI", "1d", 50, null)),
            new Case("getMarketIndicatorInvestorTrading", MARKET_INDICATOR,
                "/api/v1/market-indicators/KOSPI/investor-trading?interval=1w&count=10&until=2026-10-01", null,
                f -> f.indicatorApi.getMarketIndicatorInvestorTrading(USER, "KOSPI", "1w", 10, "2026-10-01")),
            // 섹터
            new Case("listSectors", SECTOR, "/api/v1/sectors", null, f -> f.sectorApi.listSectors(USER)),
            new Case("getSectorRankings", SECTOR_RANKING,
                "/api/v1/sectors/rankings?type=TOP_GAINERS&marketCountry=KR&duration=1w", null,
                f -> f.sectorApi.getSectorRankings(USER, "TOP_GAINERS", "KR", "1w")),
            new Case("getSector", SECTOR, "/api/v1/sectors/S100?marketCountry=KR", null,
                f -> f.sectorApi.getSector(USER, "S100", "KR")),
            new Case("getSectorStocks", SECTOR, "/api/v1/sectors/S100/stocks?marketCountry=US", null,
                f -> f.sectorApi.getSectorStocks(USER, "S100", "US")),
            new Case("getSectorEtfs", SECTOR, "/api/v1/sectors/S100/etfs?marketCountry=KR", null,
                f -> f.sectorApi.getSectorEtfs(USER, "S100", "KR")),
            // 계좌 · 자산
            new Case("getAccounts", ACCOUNT, "/api/v1/accounts", null, f -> f.accountApi.getAccounts(USER)),
            new Case("getHoldings", ASSET, "/api/v1/holdings?symbol=005930", ACCT,
                f -> f.accountApi.getHoldings(USER, ACCT, "005930")),
            new Case("getBuyingPower", ORDER_INFO, "/api/v1/buying-power?currency=KRW", ACCT,
                f -> f.accountApi.getBuyingPower(USER, ACCT, "KRW")),
            new Case("getSellableQuantity", ORDER_INFO, "/api/v1/sellable-quantity?symbol=005930", ACCT,
                f -> f.accountApi.getSellableQuantity(USER, ACCT, "005930")),
            new Case("getCommissions", ORDER_INFO, "/api/v1/commissions", ACCT,
                f -> f.accountApi.getCommissions(USER, ACCT)),
            // 내역
            new Case("getTransactions", TRANSACTION,
                "/api/v1/transactions?transactionTypes=BUY%2CSELL&from=2026-01-01&to=2026-01-31&cursor=c1&limit=50", ACCT,
                f -> f.historyApi.getTransactions(USER, ACCT, List.of("BUY", "SELL"), "2026-01-01", "2026-01-31", "c1", 50)),
            new Case("getOrders", ORDER_HISTORY, "/api/v1/orders?status=CLOSED&symbol=005930&cursor=c2&limit=20", ACCT,
                f -> f.historyApi.getOrders(USER, ACCT, "CLOSED", "005930", null, null, "c2", 20)),
            new Case("getOrder", ORDER_HISTORY, "/api/v1/orders/ord-1", ACCT,
                f -> f.historyApi.getOrder(USER, ACCT, "ord-1")),
            new Case("getConditionalOrders", CONDITIONAL_ORDER_HISTORY, "/api/v1/conditional-orders?status=OPEN", ACCT,
                f -> f.historyApi.getConditionalOrders(USER, ACCT, "OPEN", null, null, null)),
            new Case("getConditionalOrder", CONDITIONAL_ORDER_HISTORY, "/api/v1/conditional-orders/co-1", ACCT,
                f -> f.historyApi.getConditionalOrder(USER, ACCT, "co-1"))
        );
    }

    @Test
    @DisplayName("문서의 조회 API 36개를 모두 다룬다 — 주문 · 조건주문의 생성 · 정정 · 취소 6개와 토큰 발급만 뺀다")
    void coversEveryReadApi() {
        assertThat(cases()).hasSize(36);
        assertThat(cases().stream().map(Case::operationId).collect(Collectors.toSet())).hasSize(36);
    }

    @TestFactory
    @DisplayName("API 마다 — 요청 · 원본 DTO 파싱(문서 예시 전부) · 유량 그룹")
    Stream<DynamicContainer> everyApiAgainstDocumentExamples() {
        return cases().stream().map(c -> {
            JsonNode examples = MAPPER.readTree(TossUpstreamFixture.fixture(c.operationId()));
            List<DynamicTest> tests = new ArrayList<>();
            for (Map.Entry<String, JsonNode> example : examples.properties()) {
                tests.add(DynamicTest.dynamicTest(example.getKey(), () -> runExample(c, example.getValue())));
            }
            assertThat(tests).as(c.operationId() + " 예시").isNotEmpty();
            return DynamicContainer.dynamicContainer(c.operationId() + " (" + c.group() + ")", tests);
        });
    }

    private static void runExample(Case c, JsonNode envelope) {
        TossUpstreamFixture f = new TossUpstreamFixture();
        var expect = f.server.expect(requestTo(BASE + c.url()))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer tok"));
        expect = c.accountSeq() == null
            ? expect.andExpect(headerDoesNotExist("X-Tossinvest-Account"))
            : expect.andExpect(header("X-Tossinvest-Account", String.valueOf(c.accountSeq())));
        expect.andRespond(withSuccess(MAPPER.writeValueAsString(envelope), MediaType.APPLICATION_JSON));

        Object result = c.call().apply(f);

        f.server.verify();
        JsonNode actual = stripNulls(MAPPER.readTree(MAPPER.writeValueAsString(result)));
        JsonNode expected = stripNulls(envelope.get("result"));
        assertThat(actual).as(c.operationId() + " 원본 DTO ↔ 문서 예시").isEqualTo(expected);

        verify(f.rateLimiters).of(c.group());
        verify(f.rateLimiters, never()).of(argThat(g -> g != c.group()));
    }

    /** null 칸을 걷는다 — 레코드는 없는 칸을 null 로 쓰고, 문서 예시는 null 칸을 쓰기도 안 쓰기도 한다. */
    private static JsonNode stripNulls(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            ObjectNode out = MAPPER.createObjectNode();
            for (Map.Entry<String, JsonNode> e : obj.properties()) {
                if (!e.getValue().isNull()) {
                    out.set(e.getKey(), stripNulls(e.getValue()));
                }
            }
            return out;
        }
        if (node instanceof ArrayNode arr) {
            ArrayNode out = MAPPER.createArrayNode();
            arr.forEach(n -> out.add(stripNulls(n)));
            return out;
        }
        return node;
    }

    @Test
    @DisplayName("문서에 없던 필드가 와도 깨지지 않는다 — 토스가 응답을 늘려도 조회는 산다")
    void unknownFieldsAreIgnored() {
        TossUpstreamFixture f = new TossUpstreamFixture();
        f.server.expect(requestTo(BASE + "/api/v1/sellable-quantity?symbol=005930"))
            .andRespond(withSuccess("{\"result\":{\"sellableQuantity\":\"3\",\"brandNew\":{\"x\":1}}}",
                MediaType.APPLICATION_JSON));

        assertThat(f.accountApi.getSellableQuantity(USER, ACCT, "005930").sellableQuantity()).isEqualTo("3");
    }

    @Test
    @DisplayName("빈 배열 쿼리는 싣지 않는다 — 거래 유형 필터 미지정")
    void emptyArrayQueryIsOmitted() {
        TossUpstreamFixture f = new TossUpstreamFixture();
        f.server.expect(requestTo(BASE + "/api/v1/transactions"))
            .andRespond(withSuccess("{\"result\":{\"transactions\":[],\"nextCursor\":null,\"hasNext\":false}}",
                MediaType.APPLICATION_JSON));

        assertThat(f.historyApi.getTransactions(USER, ACCT, List.of(), null, null, null, null).hasNext()).isFalse();
        f.server.verify();
    }

    @Test
    @DisplayName("유량 그룹 한도 — 문서 한도에서 한 칸 여유, 한도 1 은 창을 늘린다, ORDER_INFO 는 피크 한도 기준")
    void groupPermits() {
        Set<TossRateLimitGroup> singles = Arrays.stream(TossRateLimitGroup.values())
            .filter(g -> g.documentedPerSecond() == 1).collect(Collectors.toSet());
        assertThat(singles).containsExactlyInAnyOrder(ACCOUNT, STOCK_ALL);
        assertThat(ACCOUNT.permits()).isEqualTo(1);
        assertThat(ACCOUNT.window().toMillis()).isEqualTo(1200);
        assertThat(MARKET_DATA.permits()).isEqualTo(14);
        assertThat(MARKET_DATA.window().toMillis()).isEqualTo(1000);
        assertThat(MARKET_DATA_CHART.permits()).isEqualTo(19);
        assertThat(MARKET_INFO.permits()).isEqualTo(2);
        assertThat(ORDER_INFO.permits()).isEqualTo(2);
    }
}
