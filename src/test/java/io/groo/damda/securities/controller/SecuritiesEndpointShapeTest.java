package io.groo.damda.securities.controller;

import io.groo.core.util.MessageResolver;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.namu.controller.NamuApiController;
import io.groo.damda.namu.service.NamuAccountDetailQueryService;
import io.groo.damda.namu.service.NamuMarketQueryService;
import io.groo.damda.namu.service.NamuQueryService;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.SecuritiesCandle;
import io.groo.damda.securities.type.SecuritiesMarketState;
import io.groo.damda.support.security.WithLoginUser;
import io.groo.damda.toss.controller.TossApiController;
import io.groo.damda.toss.service.TossQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 응답 <b>모양 고정</b> — 공개 API 3경로와, 파사드로 옮긴 옛 증권사별 경로. 실제 MVC 직렬화(Jackson 3)를 지난 JSON 의
 * 칸 이름 · 타입을 본다.
 *
 * <p>규칙: <b>옛 칸은 이름 · 타입 그대로, 칸 추가만 허용</b>. 공개 3경로는 API 토큰으로 외부 프로그램이 읽는 계약이라 칸을
 * 빼거나 바꾸면 안 된다. 토스 옛 경로({@code /toss/**})는 PR5 전까지 <b>칸 추가도 없이</b> 예전 그대로다 — 웹 · 앱이 토스
 * DTO 모양을 그대로 읽는다. 값까지 같다는 근거는 나무 쪽 {@code NamuQueryResponseShapeTest}(같은 고정 응답 → 예전 결과 JSON)다.
 */
@WebMvcTest(controllers = {SecuritiesApiController.class, NamuApiController.class, TossApiController.class},
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
class SecuritiesEndpointShapeTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** 예전 공용 {@code PriceQuote} 칸. */
    private static final Set<String> OLD_PRICE = Set.of("symbol", "price", "currency", "previousClose");
    /** 예전 나무 목록 시세(나무 전용 레코드) 칸. */
    private static final Set<String> OLD_NAMU_LIST = Set.of("symbol", "price", "currency", "previousClose", "marketState");
    /** 4a 가 공통 {@code PriceQuote} 에 더한 칸(+ 미국 시장 통합 때 marketCode 옆에 더한 exchangeCode). */
    private static final Set<String> ADDED_PRICE = Set.of("marketCode", "exchangeCode", "marketState", "asOf", "stale");
    /** 예전 환율(공개 · 나무 경로가 각자 두던 레코드) 칸. */
    private static final Set<String> OLD_RATE = Set.of("base", "quote", "rate");
    private static final Set<String> CANDLE = Set.of("timestamp", "openPrice", "highPrice", "lowPrice", "closePrice",
        "volume", "currency");

    @Autowired private MockMvc mockMvc;
    @MockitoBean private SecuritiesMarketService marketService;
    @MockitoBean private io.groo.damda.securities.service.SecuritiesAccountService accountService;
    @MockitoBean private TossQueryService tossQueryService;
    @MockitoBean private NamuQueryService namuQueryService;
    @MockitoBean private NamuMarketQueryService namuMarketQueryService;
    @MockitoBean private NamuAccountDetailQueryService namuAccountDetailQueryService;
    @MockitoBean private MessageResolver messageResolver;

    @BeforeEach
    void setUp() {
        PriceQuote quote = new PriceQuote("005930", new BigDecimal("70000"), "KRW", new BigDecimal("69500"), "KOSPI",
            null,
            SecuritiesMarketState.REGULAR, "2026-12-14T10:00:00+09:00", false);
        given(marketService.getPrices(anyLong(), any(), any())).willReturn(List.of(quote));
        given(marketService.getExchangeRate(anyLong(), anyString(), anyString(), any()))
            .willReturn(new ExchangeRate("USD", "KRW", new BigDecimal("1383.50"), "2026-12-14T10:00:00+09:00"));
        given(marketService.getCandles(anyLong(), any(), any())).willReturn(new CandlePage(List.of(
            new SecuritiesCandle("2026-12-14T00:00:00+09:00", "1", "2", "0.5", "1.5", "10", "KRW")), "20261213"));
    }

    private JsonNode data(String path) throws Exception {
        String body = mockMvc.perform(get(path)).andReturn().getResponse().getContentAsString();
        return MAPPER.readTree(body).get("data");
    }

    private static Set<String> keys(JsonNode node) {
        return new TreeSet<>(node.propertyNames());
    }

    /** 옛 칸이 모두 있고(타입은 아래에서), 새 칸은 허용한 것만. */
    private static void assertOldPlusAdded(JsonNode node, Set<String> old, Set<String> added) {
        assertThat(keys(node)).containsAll(old);
        Set<String> extra = new TreeSet<>(keys(node));
        extra.removeAll(old);
        assertThat(extra).isSubsetOf(added);
    }

    private static void assertPriceTypes(JsonNode q) {
        assertThat(q.get("symbol").isString()).isTrue();
        assertThat(q.get("price").isNumber()).as("price 는 JSON 숫자").isTrue();
        assertThat(q.get("previousClose").isNumber()).as("previousClose 는 JSON 숫자").isTrue();
        assertThat(q.get("currency").isString()).isTrue();
    }

    @Test
    @DisplayName("공개 /securities/prices — 옛 넷 + 더한 넷, 계산 칸은 숫자")
    void publicPrices() throws Exception {
        JsonNode q = data("/api/v1/securities/prices?symbols=005930").get(0);

        assertOldPlusAdded(q, OLD_PRICE, ADDED_PRICE);
        assertPriceTypes(q);
    }

    @Test
    @DisplayName("공개 /securities/exchange-rate — {base, quote, rate} + asOf, rate 는 숫자")
    void publicExchangeRate() throws Exception {
        JsonNode r = data("/api/v1/securities/exchange-rate");

        assertOldPlusAdded(r, OLD_RATE, Set.of("asOf"));
        assertThat(r.get("rate").isNumber()).isTrue();
    }

    @Test
    @DisplayName("공개 /securities/candles — CursorResponse 와 봉 칸이 그대로(칸 추가 없음)")
    void publicCandles() throws Exception {
        JsonNode page = data("/api/v1/securities/candles?symbol=005930&interval=1d");

        assertThat(keys(page)).containsExactlyInAnyOrder("content", "meta");
        assertThat(keys(page.get("content").get(0))).isEqualTo(new TreeSet<>(CANDLE));
        assertThat(page.get("meta").get("nextCursor").asString()).isEqualTo("20261213");
        assertThat(page.get("meta").get("hasNext").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("옛 /namu/prices — 예전 나무 목록 시세 칸(장 상태 포함) + 더한 칸")
    void namuPrices() throws Exception {
        JsonNode q = data("/api/v1/namu/prices?symbols=005930").get(0);

        assertOldPlusAdded(q, OLD_NAMU_LIST, ADDED_PRICE);
        assertPriceTypes(q);
        assertThat(q.get("marketState").asString()).isEqualTo("REGULAR");
    }

    @Test
    @DisplayName("옛 /namu/kr/price · /namu/gb/price — 예전 공용 시세 칸 + 더한 칸")
    void namuSinglePrices() throws Exception {
        for (String path : List.of("/api/v1/namu/kr/price?symbol=005930", "/api/v1/namu/gb/price?symbol=005930")) {
            JsonNode q = data(path);
            assertOldPlusAdded(q, OLD_PRICE, ADDED_PRICE);
            assertPriceTypes(q);
        }
    }

    @Test
    @DisplayName("옛 /namu/exchange-rate · /namu/candles — 공개 경로와 같은 모양")
    void namuRateAndCandles() throws Exception {
        assertOldPlusAdded(data("/api/v1/namu/exchange-rate"), OLD_RATE, Set.of("asOf"));
        JsonNode page = data("/api/v1/namu/candles?symbol=005930&interval=1w");
        assertThat(keys(page.get("content").get(0))).isEqualTo(new TreeSet<>(CANDLE));
    }

    @Test
    @DisplayName("옛 /toss/prices · /toss/candles · /toss/exchange-rate — 칸 추가도 없이 예전 그대로(PR5 전까지)")
    void tossUnchanged() throws Exception {
        JsonNode price = data("/api/v1/toss/prices?symbols=005930").get(0);
        assertThat(keys(price)).containsExactlyInAnyOrder("symbol", "timestamp", "lastPrice", "currency");
        assertThat(price.get("lastPrice").isString()).as("lastPrice 는 문자열").isTrue();

        JsonNode candle = data("/api/v1/toss/candles?symbol=005930&interval=1d").get("content").get(0);
        assertThat(keys(candle)).isEqualTo(new TreeSet<>(CANDLE));

        JsonNode rate = data("/api/v1/toss/exchange-rate?baseCurrency=USD&quoteCurrency=KRW");
        assertThat(keys(rate)).containsExactlyInAnyOrder("baseCurrency", "quoteCurrency", "rate", "midRate",
            "basisPoint", "rateChangeType", "validFrom", "validUntil");
        assertThat(rate.get("rate").isString()).as("토스 환율 rate 는 문자열 그대로").isTrue();
    }
}
