package io.groo.damda.toss.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.toss.dto.TossAccountDto;
import io.groo.damda.toss.dto.TossIndicatorDto;
import io.groo.damda.toss.dto.TossMarketDto;
import io.groo.damda.toss.dto.TossMarketInfoDto;
import io.groo.damda.toss.dto.TossRankingDto;
import io.groo.damda.toss.dto.TossStockDto;
import io.groo.damda.toss.support.TossUpstreamFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.MediaType;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;

import static io.groo.damda.toss.support.TossUpstreamFixture.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * {@code /api/v1/toss/**} 응답 모양이 L1 이전과 <b>같다</b>는 근거.
 *
 * <p>예전 구현은 토스 JSON 의 {@code result} 를 응답 DTO({@code toss.dto.*})에 <b>바로</b> 역직렬화했다. 지금은 L1
 * 원본 DTO 를 거쳐 옮긴다. 그래서 문서의 200 응답 예시마다 ① 예전 방식(같은 JSON → 응답 DTO 직접 파싱, 서비스가 하던
 * 후처리 그대로)과 ② 지금 서비스의 결과를 각각 JSON 으로 써서 <b>null 칸까지 그대로</b> 같아야 한다.
 * 컨트롤러는 이 값을 {@code ApiResponse.success(...)} 로 감싸기만 하므로 컨트롤러 테스트({@code TossApiControllerTest})와
 * 합치면 응답 본문이 예전과 같다.
 */
@DisplayName("토스 조회 응답 모양 — L1 이전과 같다")
class TossQueryResponseShapeTest {

    /** 예전 RestTemplate 컨버터처럼 모르는 칸은 넘긴다(응답 DTO 는 문서의 부분집합이다). */
    private static final JsonMapper MAPPER = JsonMapper.builder()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /** 서비스 메서드 하나 — 고정 응답(operationId) · 지금 부르는 법 · 예전 결과 만들기. */
    private record Case(String name, String operationId,
                        Function<TossQueryServiceImpl, Object> now,
                        Function<JsonNode, Object> before) {
    }

    private static <T> Function<JsonNode, Object> parse(TypeReference<T> type) {
        return result -> result == null || result.isNull() ? null : MAPPER.treeToValue(result, MAPPER.constructType(type));
    }

    /** 예전 캔들 후처리 — candles/nextBefore → CursorResponse(size=요청 크기, hasNext=nextBefore 있음). */
    private static <C> Function<JsonNode, Object> cursorPage(Class<C> candleType, int size) {
        return result -> {
            List<C> candles = new ArrayList<>();
            result.path("candles").forEach(n -> candles.add(MAPPER.treeToValue(n, candleType)));
            String nextBefore = result.path("nextBefore").isString() ? result.get("nextBefore").asString() : null;
            boolean hasNext = nextBefore != null && !nextBefore.isBlank();
            return CursorResponse.of(candles, size, hasNext, nextBefore);
        };
    }

    /** 예전 투자자 후처리 — records[] 의 individual/foreigner/institution.netBuyVolume(null 이면 null). */
    private static Object investorDays(JsonNode result) {
        List<InvestorTradingDay> days = new ArrayList<>();
        if (result == null || !result.path("records").isArray()) {
            return days;
        }
        BiFunction<JsonNode, String, String> net = (rec, side) -> {
            JsonNode s = rec.get(side);
            return s == null || s.isNull() || s.get("netBuyVolume") == null || s.get("netBuyVolume").isNull()
                ? null : s.get("netBuyVolume").asString();
        };
        result.get("records").forEach(r -> days.add(new InvestorTradingDay(r.get("date").asString(),
            net.apply(r, "individual"), net.apply(r, "foreigner"), net.apply(r, "institution"))));
        return days;
    }

    private static List<Case> cases() {
        return List.of(
            new Case("orderbook", "getOrderbook", s -> s.getOrderbook(USER, "005930"),
                parse(new TypeReference<TossMarketDto.OrderbookResponse>() {})),
            new Case("prices", "getPrices", s -> s.getPrices(USER, "005930"),
                parse(new TypeReference<List<TossMarketDto.PriceResponse>>() {})),
            new Case("trades", "getTrades", s -> s.getTrades(USER, "005930", null),
                parse(new TypeReference<List<TossMarketDto.Trade>>() {})),
            new Case("price-limits", "getPriceLimit", s -> s.getPriceLimits(USER, "005930"),
                parse(new TypeReference<TossMarketDto.PriceLimitResponse>() {})),
            new Case("candles", "getCandles", s -> s.getCandles(USER, "005930", "1d", 50, null, null),
                cursorPage(TossMarketDto.Candle.class, 50)),
            new Case("stocks", "getStocks", s -> s.getStocks(USER, "005930"),
                parse(new TypeReference<List<TossStockDto.StockInfo>>() {})),
            new Case("warnings", "getStockWarnings", s -> s.getStockWarnings(USER, "005930"),
                parse(new TypeReference<List<TossStockDto.StockWarning>>() {})),
            new Case("rankings", "getRankings", s -> s.getRankings(USER, "TOP_GAINERS", "KR", "1d", null, null),
                parse(new TypeReference<TossRankingDto.RankingResponse>() {})),
            new Case("indicator prices", "getMarketIndicatorPrices", s -> s.getMarketIndicatorPrices(USER, "KOSPI"),
                parse(new TypeReference<List<TossIndicatorDto.IndicatorPriceResponse>>() {})),
            new Case("indicator candles", "getMarketIndicatorCandles",
                s -> s.getMarketIndicatorCandles(USER, "KOSPI", "1d", null, null),
                cursorPage(TossIndicatorDto.IndicatorCandle.class, 200)),
            new Case("exchange-rate", "getExchangeRate", s -> s.getExchangeRate(USER, "USD", "KRW", null),
                parse(new TypeReference<TossMarketInfoDto.ExchangeRateResponse>() {})),
            new Case("calendar KR", "getKrMarketCalendar", s -> s.getKrMarketCalendar(USER, null),
                parse(new TypeReference<TossMarketInfoDto.KrMarketCalendarResponse>() {})),
            new Case("calendar US", "getUsMarketCalendar", s -> s.getUsMarketCalendar(USER, null),
                parse(new TypeReference<TossMarketInfoDto.UsMarketCalendarResponse>() {})),
            new Case("accounts", "getAccounts", s -> s.getAccounts(USER),
                parse(new TypeReference<List<TossAccountDto.Account>>() {})),
            new Case("holdings", "getHoldings", s -> s.getHoldings(USER, 1L, null),
                parse(new TypeReference<TossAccountDto.HoldingsOverview>() {})),
            new Case("investor-trading", "getStockInvestorTrading", s -> s.getInvestorTrading(USER, "005930", 10),
                TossQueryResponseShapeTest::investorDays),
            new Case("buying-power", "getBuyingPower", s -> s.getBuyingPower(USER, 1L, "KRW"),
                parse(new TypeReference<TossAccountDto.BuyingPower>() {})),
            new Case("commissions", "getCommissions", s -> s.getCommissions(USER, 1L),
                parse(new TypeReference<List<TossAccountDto.Commission>>() {}))
        );
    }

    @TestFactory
    @DisplayName("서비스 메서드 18개 × 문서 예시 — 예전 파싱 결과와 JSON 이 같다")
    Stream<DynamicContainer> sameShapeAsBefore() {
        return cases().stream().map(c -> {
            JsonNode examples = MAPPER.readTree(TossUpstreamFixture.fixture(c.operationId()));
            List<DynamicTest> tests = new ArrayList<>();
            for (Map.Entry<String, JsonNode> example : examples.properties()) {
                tests.add(DynamicTest.dynamicTest(example.getKey(), () -> {
                    TossUpstreamFixture f = new TossUpstreamFixture();
                    f.server.expect(anything()).andRespond(
                        withSuccess(MAPPER.writeValueAsString(example.getValue()), MediaType.APPLICATION_JSON));
                    // 마스터를 못 찾으면(목 기본값 Optional.empty) 국내로 보고 부른다 — 예전과 같다.
                    StockMasterResolver resolver = mock(StockMasterResolver.class);
                    TossQueryServiceImpl sut = new TossQueryServiceImpl(f.marketApi, f.stockApi, f.rankingApi,
                        f.indicatorApi, f.marketInfoApi, f.accountApi, f.tradingTrendApi, resolver);

                    String now = MAPPER.writeValueAsString(c.now().apply(sut));
                    String before = MAPPER.writeValueAsString(c.before().apply(example.getValue().get("result")));

                    assertThat(MAPPER.readTree(now)).as(c.name() + " / " + example.getKey())
                        .isEqualTo(MAPPER.readTree(before));
                }));
            }
            return DynamicContainer.dynamicContainer(c.name(), tests);
        });
    }
}
