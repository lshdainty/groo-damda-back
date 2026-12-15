package io.groo.damda.stock.controller;

import io.groo.core.util.MessageResolver;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
import io.groo.damda.stock.repository.StockMasterSearchCondition;
import io.groo.damda.stock.service.StockMasterService;
import io.groo.damda.stock.service.dto.StockServiceDto;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.support.security.WithLoginUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 종목 검색 API 슬라이스 테스트.
 *
 * <p>구독 게이트 없이 로그인만으로 여는 공개 검색 — 쿼리 파라미터→검색조건 매핑과
 * 페이지 응답 변환을 검증한다. 서비스는 mock.
 */
@WebMvcTest(controllers = StockApiController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
class StockApiControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private StockMasterService stockMasterService;
    // groo-core GlobalExceptionHandler(@ControllerAdvice) 의존 — 슬라이스 로드용 mock.
    @MockitoBean private MessageResolver messageResolver;

    private StockServiceDto.StockInfo apple() {
        return new StockServiceDto.StockInfo(
                1L, "US", StockMarket.US, "NASDAQ", "AAPL", null,
                "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
    }

    @Test
    @DisplayName("GET /stocks — 쿼리 파라미터가 검색조건으로 매핑되고 페이지 응답 반환")
    void searchStocks() throws Exception {
        Page<StockServiceDto.StockInfo> page = new PageImpl<>(List.of(apple()), Pageable.ofSize(20), 1);
        given(stockMasterService.search(any(StockMasterSearchCondition.class), any(Pageable.class)))
                .willReturn(page);

        mockMvc.perform(get("/api/v1/stocks")
                        .param("keyword", "애플")
                        .param("countryCode", "US")
                        .param("securityType", "STOCK")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].symbol").value("AAPL"))
                .andExpect(jsonPath("$.data.content[0].nameKr").value("애플"))
                .andExpect(jsonPath("$.data.content[0].marketCode").value("US"))
                .andExpect(jsonPath("$.data.content[0].exchangeCode").value("NASDAQ"))
                .andExpect(jsonPath("$.data.content[0].countryCode").value("US"))
                .andExpect(jsonPath("$.data.content[0].currency").value("USD"));

        ArgumentCaptor<StockMasterSearchCondition> captor =
                ArgumentCaptor.forClass(StockMasterSearchCondition.class);
        verify(stockMasterService).search(captor.capture(), any(Pageable.class));
        assertThat(captor.getValue().keyword()).isEqualTo("애플");
        assertThat(captor.getValue().countryCode()).isEqualTo("US");
        assertThat(captor.getValue().securityType()).isEqualTo(StockSecurityType.STOCK);
    }

    @Test
    @DisplayName("GET /stocks — 파라미터 없이 호출하면 빈 조건으로 전체 페이징 조회한다")
    void searchStocksWithoutParams() throws Exception {
        Page<StockServiceDto.StockInfo> page = new PageImpl<>(List.of(apple()), Pageable.ofSize(20), 1);
        given(stockMasterService.search(any(StockMasterSearchCondition.class), any(Pageable.class)))
                .willReturn(page);

        mockMvc.perform(get("/api/v1/stocks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.meta.totalElements").value(1));

        ArgumentCaptor<StockMasterSearchCondition> captor =
                ArgumentCaptor.forClass(StockMasterSearchCondition.class);
        verify(stockMasterService).search(captor.capture(), any(Pageable.class));
        assertThat(captor.getValue().keyword()).isNull();
        assertThat(captor.getValue().countryCode()).isNull();
        assertThat(captor.getValue().securityType()).isNull();
        assertThat(captor.getValue().marketCode()).isNull();
    }

    @Test
    @DisplayName("GET /stocks?marketCode=KRX_GOLD — 금 추가 화면이 금현물 두 상품을 받는 길(시장 필터가 조건으로 간다)")
    void searchKrxGold() throws Exception {
        StockServiceDto.StockInfo gold = new StockServiceDto.StockInfo(
                900L, "KR", StockMarket.KRX_GOLD, "KRX_GOLD", "M04020000", null,
                "금 99.99_1Kg", "Gold 99.99 1kg", StockSecurityType.COMMODITY, "KRW");
        given(stockMasterService.search(any(StockMasterSearchCondition.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(gold), Pageable.ofSize(20), 1));

        mockMvc.perform(get("/api/v1/stocks").param("marketCode", "KRX_GOLD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].marketCode").value("KRX_GOLD"))
                .andExpect(jsonPath("$.data.content[0].symbol").value("M04020000"))
                .andExpect(jsonPath("$.data.content[0].securityType").value("COMMODITY"));

        ArgumentCaptor<StockMasterSearchCondition> captor =
                ArgumentCaptor.forClass(StockMasterSearchCondition.class);
        verify(stockMasterService).search(captor.capture(), any(Pageable.class));
        assertThat(captor.getValue().marketCode()).isEqualTo(StockMarket.KRX_GOLD);
    }

    @Test
    @DisplayName("GET /stocks?marketCode=US — 미국 통합 시장 필터가 조건으로 간다")
    void searchUs() throws Exception {
        given(stockMasterService.search(any(StockMasterSearchCondition.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(apple()), Pageable.ofSize(20), 1));

        mockMvc.perform(get("/api/v1/stocks").param("marketCode", "US"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].marketCode").value("US"))
                .andExpect(jsonPath("$.data.content[0].exchangeCode").value("NASDAQ"));

        ArgumentCaptor<StockMasterSearchCondition> captor =
                ArgumentCaptor.forClass(StockMasterSearchCondition.class);
        verify(stockMasterService).search(captor.capture(), any(Pageable.class));
        assertThat(captor.getValue().marketCode()).isEqualTo(StockMarket.US);
    }
}
