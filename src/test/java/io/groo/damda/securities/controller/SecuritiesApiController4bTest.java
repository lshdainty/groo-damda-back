package io.groo.damda.securities.controller;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.EntityNotFoundException;
import io.groo.core.exception.ExternalServiceException;
import io.groo.core.exception.InvalidValueException;
import io.groo.core.util.MessageResolver;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
import io.groo.damda.securities.service.SecuritiesAccountService;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.HoldingSummary;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.QuoteBundle;
import io.groo.damda.securities.service.dto.QuoteDetail;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesMarketState;
import io.groo.damda.securities.type.SecuritiesOrderGroup;
import io.groo.damda.support.security.WithLoginUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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

import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 4b 공통 경로 — 요청 정리(증권사 · 종목 · 건수 · 기간 · 커서)와 거절 세 가지(증권사 없음 400 · 미연결 403 · 미지원 409).
 * 고르기 · 캐시는 파사드 몫이라 목이다.
 */
@WebMvcTest(controllers = SecuritiesApiController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
class SecuritiesApiController4bTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private SecuritiesMarketService marketService;
    @MockitoBean private SecuritiesAccountService accountService;
    @MockitoBean private MessageResolver messageResolver;

    @Nested
    @DisplayName("종목")
    class Instruments {

        @Test
        @DisplayName("GET /quote — 시장을 주면 그 시장으로, 응답은 quote · orderbook(같은 응답의 종목 정보는 싣지 않는다)")
        void quote() throws Exception {
            QuoteDetail q = new QuoteDetail("005930", "KOSPI", null, "삼성전자", "KRW", "70000", "69500", null, null, null,
                null, null, null, SecuritiesMarketState.REGULAR, "t", false);
            InstrumentInfo info = new InstrumentInfo("005930", "KOSPI", null, null, null, "KRW", "x", null, null, null, null,
                List.of());
            given(marketService.getQuote(1L, InstrumentRef.of("KOSPI", "005930"), SecuritiesBroker.NAMU))
                .willReturn(new QuoteBundle(q, null, info));

            mockMvc.perform(get("/api/v1/securities/quote").param("symbol", " 005930 ").param("market", "KOSPI")
                    .param("broker", "namu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.quote.price").value("70000"))
                .andExpect(jsonPath("$.data.quote.marketState").value("REGULAR"))
                .andExpect(jsonPath("$.data.quote.stale").value(false))
                .andExpect(jsonPath("$.data.orderbook").value(nullValue()))
                .andExpect(jsonPath("$.data.info").doesNotExist());
        }

        @Test
        @DisplayName("GET /orderbook · /trades · /investor-trading — 건수는 상한으로 자르고 생략하면 0(증권사 기본)")
        void others() throws Exception {
            mockMvc.perform(get("/api/v1/securities/orderbook").param("symbol", "005930")).andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/securities/trades").param("symbol", "005930").param("count", "999"))
                .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/securities/investor-trading").param("symbol", "005930"))
                .andExpect(status().isOk());

            verify(marketService).getOrderbook(1L, InstrumentRef.of("005930"), null);
            verify(marketService).getTrades(1L, InstrumentRef.of("005930"), 50, null);
            verify(marketService).getInvestorTrading(1L, InstrumentRef.of("005930"), 0, null);
        }

        @Test
        @DisplayName("GET /market-status — KR · US 만, 모르는 시장은 400 SEC_008")
        void marketStatus() throws Exception {
            given(marketService.getMarketStatus(1L, MarketRegion.US, null)).willReturn(
                new MarketStatus(MarketRegion.US, SecuritiesMarketState.AFTER, null, null, null, null, "t"));

            mockMvc.perform(get("/api/v1/securities/market-status").param("market", "us"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("AFTER"));
            mockMvc.perform(get("/api/v1/securities/market-status").param("market", "JP"))
                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("GET /instruments — 콤마 구분 · 중복 제거")
        void instruments() throws Exception {
            mockMvc.perform(get("/api/v1/securities/instruments").param("symbols", "005930, AAPL,005930"))
                .andExpect(status().isOk());

            verify(marketService).getInstruments(1L, List.of(InstrumentRef.of("005930"), InstrumentRef.of("AAPL")),
                null);
        }

        @Test
        @DisplayName("빈 종목은 400 SEC_006 — 파사드를 부르지 않는다")
        void blankSymbol() throws Exception {
            mockMvc.perform(get("/api/v1/securities/quote").param("symbol", " ")).andExpect(status().isBadRequest());
            verifyNoInteractions(marketService);
        }
    }

    @Nested
    @DisplayName("계좌 — broker 필수")
    class Accounts {

        @Test
        @DisplayName("broker 가 없으면 6개 경로 모두 400 — 파사드를 부르지 않는다")
        void brokerRequired() throws Exception {
            for (String path : List.of("/accounts", "/holdings", "/cash?currency=KRW",
                    "/transactions?from=2026-03-01&to=2026-03-31", "/orders", "/orders/o1",
                    "/realized-pnl?from=2026-03-01&to=2026-03-31")) {
                mockMvc.perform(get("/api/v1/securities" + path)).andExpect(status().isBadRequest());
            }
            verifyNoInteractions(accountService);
        }

        @Test
        @DisplayName("미연결 403 SEC_004 · 미지원 409 SEC_013 · 주문 없음 404 SEC_017")
        void rejections() throws Exception {
            given(accountService.getAccounts(1L, SecuritiesBroker.NAMU))
                .willThrow(new ExternalServiceException(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED));
            given(accountService.getRealizedPnl(eq(1L), eq(SecuritiesBroker.TOSS), any(), any(), any()))
                .willThrow(new InvalidValueException(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED));
            given(accountService.getOrder(1L, SecuritiesBroker.TOSS, null, "nope"))
                .willThrow(new EntityNotFoundException(DeskErrorCode.SECURITIES_ORDER_NOT_FOUND));

            mockMvc.perform(get("/api/v1/securities/accounts").param("broker", "NAMU"))
                .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/securities/realized-pnl").param("broker", "TOSS")
                    .param("from", "2026-03-01").param("to", "2026-03-31"))
                .andExpect(status().isConflict());
            mockMvc.perform(get("/api/v1/securities/orders/nope").param("broker", "TOSS"))
                .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("GET /holdings — 빈 accountId 는 null(첫 계좌) · 응답에 통화별 요약과 원화 합계")
        void holdings() throws Exception {
            given(accountService.getHoldings(1L, SecuritiesBroker.TOSS, null)).willReturn(new HoldingsOverview(
                SecuritiesBroker.TOSS, "77", List.of(), List.of(new HoldingSummary("KRW", "1", "2", "1", "100.00",
                null, null, 1)), null, "t"));

            mockMvc.perform(get("/api/v1/securities/holdings").param("broker", "TOSS").param("accountId", " "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.byCurrency[0].profitRate").value("100.00"))
                .andExpect(jsonPath("$.data.totalKrw").value(nullValue()));
        }

        @Test
        @DisplayName("GET /transactions · /orders — 기간 · 커서 · 크기(기본 20 · 상한 100) · 묶음을 넘긴다")
        void history() throws Exception {
            given(accountService.getOrders(any(), any(), any(), any()))
                .willReturn(CursorResponse.of(List.<SecuritiesOrder>of(), 20, false, (String) null));

            mockMvc.perform(get("/api/v1/securities/transactions").param("broker", "NAMU").param("accountId", "123")
                    .param("from", "2026-03-01").param("to", "2026-03-31").param("cursor", "c1").param("size", "500"))
                .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/securities/orders").param("broker", "TOSS").param("status", "open")
                    .param("from", "2026-03-01"))
                .andExpect(status().isOk());

            verify(accountService).getTransactions(1L, SecuritiesBroker.NAMU,
                new TransactionQuery("123", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31), "c1", 100));
            verify(accountService).getOrders(1L, SecuritiesBroker.TOSS, null,
                new OrderQuery(SecuritiesOrderGroup.OPEN, LocalDate.of(2026, 3, 1), null, null, 20));
        }

        @Test
        @DisplayName("모르는 주문 묶음 · 증권사는 400")
        void badValues() throws Exception {
            mockMvc.perform(get("/api/v1/securities/orders").param("broker", "TOSS").param("status", "DONE"))
                .andExpect(status().isBadRequest());
            mockMvc.perform(get("/api/v1/securities/accounts").param("broker", "KB"))
                .andExpect(status().isBadRequest());
            mockMvc.perform(get("/api/v1/securities/cash").param("broker", "TOSS").param("currency", "KRW"))
                .andExpect(status().isOk());
            verify(accountService).getCash(1L, SecuritiesBroker.TOSS, null, "KRW");
        }
    }
}
