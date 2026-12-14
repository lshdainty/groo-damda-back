package io.groo.damda.toss.controller;

import io.groo.core.util.MessageResolver;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
import io.groo.damda.support.security.WithLoginUser;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.SecuritiesCandle;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.toss.service.TossQueryService;
import org.mockito.ArgumentCaptor;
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

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TossApiController(토스증권 조회 프록시) 슬라이스 테스트.
 *
 * <p>외부연동·읽기전용 프록시 — 서비스는 mock 으로 격리하고, 컨트롤러의 인증 사용자(rowId) 위임과
 * query/path 파라미터 매핑만 검증한다. FeatureGateInterceptor 는 슬라이스에서 미로드(ObjectProvider)라
 * 게이트 없이 통과한다.
 */
@WebMvcTest(controllers = TossApiController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
class TossApiControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private TossQueryService tossQueryService;
    @MockitoBean private SecuritiesMarketService marketService;
    // groo-core GlobalExceptionHandler(@ControllerAdvice) 의존 — 슬라이스 로드용 mock.
    @MockitoBean private MessageResolver messageResolver;

    @Test
    @DisplayName("GET /toss/orderbook — rowId·symbol 로 호가 조회")
    void getOrderbook() throws Exception {
        mockMvc.perform(get("/api/v1/toss/orderbook").param("symbol", "005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(tossQueryService).getOrderbook(1L, "005930");
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("GET /toss/prices — 공통 파사드를 토스로 부르고 예전 모양으로 낸다(lastPrice 문자열 · 자릿수 그대로)")
    void getPrices() throws Exception {
        given(marketService.getPrices(eq(1L), any(), eq(SecuritiesBroker.TOSS))).willReturn(List.of(
                new PriceQuote("AAPL", new BigDecimal("185.70"), "USD", new BigDecimal("183.20"), "NAS", null,
                    "2026-12-14T10:00:00+09:00", false)));

        mockMvc.perform(get("/api/v1/toss/prices").param("symbols", "005930, AAPL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].symbol").value("AAPL"))
                .andExpect(jsonPath("$.data[0].lastPrice").value("185.70"))
                .andExpect(jsonPath("$.data[0].currency").value("USD"))
                .andExpect(jsonPath("$.data[0].timestamp").value("2026-12-14T10:00:00+09:00"))
                // 예전 모양에 없던 칸은 싣지 않는다 — PR5 전까지 모양 그대로.
                .andExpect(jsonPath("$.data[0].previousClose").doesNotExist());

        ArgumentCaptor<List<InstrumentRef>> captor = ArgumentCaptor.forClass(List.class);
        verify(marketService).getPrices(eq(1L), captor.capture(), eq(SecuritiesBroker.TOSS));
        assertThat(captor.getValue()).containsExactly(InstrumentRef.of("005930"), InstrumentRef.of("AAPL"));
    }

    @Test
    @DisplayName("GET /toss/trades — count 지정 시 rowId·symbol·count 로 체결 조회")
    void getTrades_withCount() throws Exception {
        given(tossQueryService.getTrades(1L, "005930", 30)).willReturn(List.of());

        mockMvc.perform(get("/api/v1/toss/trades")
                        .param("symbol", "005930")
                        .param("count", "30"))
                .andExpect(status().isOk());

        verify(tossQueryService).getTrades(1L, "005930", 30);
    }

    @Test
    @DisplayName("GET /toss/trades — count 미지정이면 null 로 위임")
    void getTrades_withoutCount() throws Exception {
        given(tossQueryService.getTrades(eq(1L), eq("005930"), isNull())).willReturn(List.of());

        mockMvc.perform(get("/api/v1/toss/trades").param("symbol", "005930"))
                .andExpect(status().isOk());

        verify(tossQueryService).getTrades(eq(1L), eq("005930"), isNull());
    }

    @Test
    @DisplayName("GET /toss/price-limits — rowId·symbol 로 상/하한가 조회")
    void getPriceLimits() throws Exception {
        mockMvc.perform(get("/api/v1/toss/price-limits").param("symbol", "005930"))
                .andExpect(status().isOk());

        verify(tossQueryService).getPriceLimits(1L, "005930");
    }

    @Test
    @DisplayName("GET /toss/candles — 모든 query 파라미터를 공통 캔들 질의로 옮겨 토스로 부르고, 예전 모양으로 낸다")
    void getCandles() throws Exception {
        given(marketService.getCandles(eq(1L), any(), eq(SecuritiesBroker.TOSS))).willReturn(new CandlePage(List.of(
                new SecuritiesCandle("2026-03-25T00:00:00+09:00", "71600", "72300", "71500", "72000", "3521000", "KRW")),
                "2026-03-24T00:00:00+09:00"));

        mockMvc.perform(get("/api/v1/toss/candles")
                        .param("symbol", "005930")
                        .param("interval", "1d")
                        .param("size", "100")
                        .param("cursor", "CUR123")
                        .param("adjusted", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].closePrice").value("72000"))
                .andExpect(jsonPath("$.data.meta.size").value(100))
                .andExpect(jsonPath("$.data.meta.hasNext").value(true))
                .andExpect(jsonPath("$.data.meta.nextCursor").value("2026-03-24T00:00:00+09:00"));

        verify(marketService).getCandles(1L, new CandleQuery("005930", CandleInterval.DAY_1, 100, "CUR123", true),
                SecuritiesBroker.TOSS);
    }

    @Test
    @DisplayName("GET /toss/candles — 선택 파라미터 미지정이면 200 · 커서 없음 · 수정주가 null")
    void getCandles_optionalNull() throws Exception {
        given(marketService.getCandles(eq(1L), any(), eq(SecuritiesBroker.TOSS))).willReturn(CandlePage.empty());

        mockMvc.perform(get("/api/v1/toss/candles")
                        .param("symbol", "005930")
                        .param("interval", "1m"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.meta.hasNext").value(false));

        verify(marketService).getCandles(1L, new CandleQuery("005930", CandleInterval.MINUTE_1, 200, null, null),
                SecuritiesBroker.TOSS);
    }

    @Test
    @DisplayName("GET /toss/stocks — rowId·symbols 로 종목 정보 조회")
    void getStocks() throws Exception {
        given(tossQueryService.getStocks(1L, "005930")).willReturn(List.of());

        mockMvc.perform(get("/api/v1/toss/stocks").param("symbols", "005930"))
                .andExpect(status().isOk());

        verify(tossQueryService).getStocks(1L, "005930");
    }

    @Test
    @DisplayName("GET /toss/stocks/{symbol}/warnings — path symbol 로 매수 유의사항 조회")
    void getStockWarnings() throws Exception {
        given(tossQueryService.getStockWarnings(1L, "005930")).willReturn(List.of());

        mockMvc.perform(get("/api/v1/toss/stocks/{symbol}/warnings", "005930"))
                .andExpect(status().isOk());

        verify(tossQueryService).getStockWarnings(1L, "005930");
    }

    @Test
    @DisplayName("GET /toss/exchange-rate — 과거 시점(dateTime)은 토스를 바로 부른다(기억할 이유가 없다)")
    void getExchangeRate() throws Exception {
        mockMvc.perform(get("/api/v1/toss/exchange-rate")
                        .param("baseCurrency", "USD")
                        .param("quoteCurrency", "KRW")
                        .param("dateTime", "2026-07-01T00:00:00"))
                .andExpect(status().isOk());

        verify(tossQueryService).getExchangeRate(1L, "USD", "KRW", "2026-07-01T00:00:00");
    }

    @Test
    @DisplayName("GET /toss/exchange-rate — 지금 환율은 공통 캐시를 지나고, 칸 이름은 예전 그대로다(없는 칸은 null)")
    void getExchangeRate_now() throws Exception {
        given(marketService.getExchangeRate(1L, "USD", "KRW", SecuritiesBroker.TOSS))
                .willReturn(new ExchangeRate("USD", "KRW", new BigDecimal("1380.5"), "2026-12-14T10:00:00+09:00"));

        mockMvc.perform(get("/api/v1/toss/exchange-rate").param("baseCurrency", "USD").param("quoteCurrency", "KRW"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseCurrency").value("USD"))
                .andExpect(jsonPath("$.data.quoteCurrency").value("KRW"))
                .andExpect(jsonPath("$.data.rate").value("1380.5"))
                .andExpect(jsonPath("$.data.midRate").doesNotExist());

        verify(tossQueryService, org.mockito.Mockito.never()).getExchangeRate(any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET /toss/market-calendar/KR — date 로 국내 장 일정 조회")
    void getKrMarketCalendar() throws Exception {
        mockMvc.perform(get("/api/v1/toss/market-calendar/KR").param("date", "2026-07-01"))
                .andExpect(status().isOk());

        verify(tossQueryService).getKrMarketCalendar(1L, "2026-07-01");
    }

    @Test
    @DisplayName("GET /toss/market-calendar/US — date 미지정이면 null 로 위임")
    void getUsMarketCalendar_withoutDate() throws Exception {
        mockMvc.perform(get("/api/v1/toss/market-calendar/US"))
                .andExpect(status().isOk());

        verify(tossQueryService).getUsMarketCalendar(eq(1L), isNull());
    }

    @Test
    @DisplayName("GET /toss/accounts — rowId 로 계좌 목록 조회")
    void getAccounts() throws Exception {
        given(tossQueryService.getAccounts(1L)).willReturn(List.of());

        mockMvc.perform(get("/api/v1/toss/accounts"))
                .andExpect(status().isOk());

        verify(tossQueryService).getAccounts(1L);
    }

    @Test
    @DisplayName("GET /toss/holdings — accountSeq·symbol 매핑")
    void getHoldings() throws Exception {
        mockMvc.perform(get("/api/v1/toss/holdings")
                        .param("accountSeq", "77")
                        .param("symbol", "005930"))
                .andExpect(status().isOk());

        verify(tossQueryService).getHoldings(1L, 77L, "005930");
    }

    @Test
    @DisplayName("[13b-0] GET /toss/stocks/{symbol}/investor-trading — 기본 5건")
    void getInvestorTrading() throws Exception {
        mockMvc.perform(get("/api/v1/toss/stocks/005930/investor-trading"))
                .andExpect(status().isOk());

        verify(tossQueryService).getInvestorTrading(1L, "005930", 5);
    }

    @Test
    @DisplayName("[13b-0] GET /toss/buying-power — accountSeq·currency 매핑")
    void getBuyingPower() throws Exception {
        mockMvc.perform(get("/api/v1/toss/buying-power")
                        .param("accountSeq", "77").param("currency", "KRW"))
                .andExpect(status().isOk());

        verify(tossQueryService).getBuyingPower(1L, 77L, "KRW");
    }

    @Test
    @DisplayName("[13b-0] GET /toss/commissions — accountSeq 매핑")
    void getCommissions() throws Exception {
        mockMvc.perform(get("/api/v1/toss/commissions").param("accountSeq", "77"))
                .andExpect(status().isOk());

        verify(tossQueryService).getCommissions(1L, 77L);
    }

    @Test
    @DisplayName("[13b-0] GET /toss/buying-power — 계좌를 안 주면 400 (보유 조회와 같은 계좌 고르기)")
    void getBuyingPowerRequiresAccount() throws Exception {
        mockMvc.perform(get("/api/v1/toss/buying-power").param("currency", "KRW"))
                .andExpect(status().is4xxClientError());
    }
}
