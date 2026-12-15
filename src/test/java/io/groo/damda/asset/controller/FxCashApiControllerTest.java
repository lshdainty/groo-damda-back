package io.groo.damda.asset.controller;

import io.groo.core.type.YNType;
import io.groo.core.util.MessageResolver;
import io.groo.damda.asset.service.AssetService;
import io.groo.damda.asset.service.AssetTradeService;
import io.groo.damda.asset.service.dto.AssetServiceDto;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 외화 예수금(2-C) API 왕복 — 요청 키가 서비스 명령으로 정확히 가고, 응답 JSON 이 <b>실제 MVC 매퍼</b>로 어떤 모양인지 고정한다.
 *
 * <p>웹 MVC 는 Jackson 3 이다. BigDecimal 칸(amount · exchangeRate · fxAmount · fxFee · fxRate · fxBefore · fxDelta ·
 * fxAfter)은 <b>JSON 숫자</b>로, 서비스가 준 BigDecimal 의 자릿수(scale) 그대로 나간다(지수 표기 없음).
 * 웹 · 앱은 이 모양으로 파싱한다 — 바뀌면 이 시험이 깨져야 한다.
 */
@WebMvcTest(controllers = {AssetApiController.class, AssetTradeApiController.class},
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
class FxCashApiControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AssetService assetService;
    @MockitoBean private AssetTradeService assetTradeService;
    @MockitoBean private MessageResolver messageResolver;

    private AssetServiceDto.AssetInfo investment() {
        // DB 에서 다시 읽은 모양 — 금액은 소수 8자리, 환율은 6자리 scale 로 온다.
        AssetServiceDto.FxCashInfo usd = new AssetServiceDto.FxCashInfo(
            50L, "USD", new BigDecimal("1234.56000000"), new BigDecimal("1385.500000"), 1_710_483L, 0);
        return new AssetServiceDto.AssetInfo(
            100L, 1L, "증권", AssetType.INVESTMENT, 2_000_000L, 200_000L, 1_800_000L,
            "KRW", BigDecimal.ONE, null, null, null, 0, YNType.Y, YNType.N,
            null, null, null, null, null, null, null,
            List.of(), null, null, null).withFxCash(List.of(usd));
    }

    @Test
    @DisplayName("PUT /asset/{id} — fxCash 가 명령으로 정확히 가고 응답 fxCash · fxCashBalance 는 숫자")
    void updateRoundTrip() throws Exception {
        given(assetService.updateAsset(eq(100L), eq(1L), any())).willReturn(investment());

        mockMvc.perform(put("/api/v1/asset/{id}", 100L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fxCash\":[{\"rowId\":50,\"currency\":\"usd\",\"amount\":1234.56,"
                                + "\"exchangeRate\":\"1385.5\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fxCash[0].rowId").value(50))
                .andExpect(jsonPath("$.data.fxCash[0].currency").value("USD"))
                .andExpect(jsonPath("$.data.fxCash[0].krwValue").value(1710483))
                .andExpect(jsonPath("$.data.fxCash[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data.fxCashBalance").value(1710483))
                .andExpect(jsonPath("$.data.holdings").isEmpty())
                // 실제 모양 — 따옴표 없는 숫자, scale 그대로
                .andExpect(content().string(containsString("\"amount\":1234.56000000")))
                .andExpect(content().string(containsString("\"exchangeRate\":1385.500000")));

        ArgumentCaptor<AssetServiceDto.UpdateAssetCommand> captor =
            ArgumentCaptor.forClass(AssetServiceDto.UpdateAssetCommand.class);
        verify(assetService).updateAsset(eq(100L), eq(1L), captor.capture());
        AssetServiceDto.FxCashCommand c = captor.getValue().fxCash().get(0);
        assertThat(c.rowId()).isEqualTo(50L);
        assertThat(c.currency()).isEqualTo("usd"); // 다듬기는 서비스 몫
        assertThat(c.amount()).isEqualTo(new BigDecimal("1234.56")); // 숫자로 와도 BigDecimal 그대로
        assertThat(c.exchangeRate()).isEqualTo(new BigDecimal("1385.5")); // 문자열로 와도
        assertThat(captor.getValue().holdings()).isNull();
    }

    @Test
    @DisplayName("PUT /asset/{id} — fxCash 키가 없으면 null(그대로), 빈 배열이면 빈 리스트(전부 삭제)")
    void updateAbsentVsEmpty() throws Exception {
        given(assetService.updateAsset(eq(100L), eq(1L), any())).willReturn(investment());
        ArgumentCaptor<AssetServiceDto.UpdateAssetCommand> captor =
            ArgumentCaptor.forClass(AssetServiceDto.UpdateAssetCommand.class);

        mockMvc.perform(put("/api/v1/asset/{id}", 100L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memo\":\"x\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/asset/{id}", 100L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fxCash\":[]}"))
                .andExpect(status().isOk());

        verify(assetService, org.mockito.Mockito.times(2)).updateAsset(eq(100L), eq(1L), captor.capture());
        assertThat(captor.getAllValues().get(0).fxCash()).isNull();
        assertThat(captor.getAllValues().get(1).fxCash()).isEmpty();
    }

    @Test
    @DisplayName("POST /asset — fxCash 를 생성 명령으로 넘긴다")
    void createPassesFx() throws Exception {
        given(assetService.createAsset(any())).willReturn(investment());

        mockMvc.perform(post("/api/v1/asset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetName\":\"증권\",\"assetType\":\"INVESTMENT\","
                                + "\"fxCash\":[{\"currency\":\"USD\",\"amount\":-10.5,\"exchangeRate\":1300}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fxCashBalance").value(1710483));

        ArgumentCaptor<AssetServiceDto.CreateAssetCommand> captor =
            ArgumentCaptor.forClass(AssetServiceDto.CreateAssetCommand.class);
        verify(assetService).createAsset(captor.capture());
        assertThat(captor.getValue().fxCash()).singleElement().satisfies(c -> {
            assertThat(c.amount()).isEqualTo(new BigDecimal("-10.5"));
            assertThat(c.exchangeRate()).isEqualByComparingTo("1300");
            assertThat(c.rowId()).isNull();
        });
    }

    @Test
    @DisplayName("통장 응답 — fxCash 는 빈 배열, fxCashBalance 는 0")
    void nonInvestmentEmpty() throws Exception {
        AssetServiceDto.AssetInfo bank = new AssetServiceDto.AssetInfo(
            7L, 1L, "통장", AssetType.BANK_ACCOUNT, 10L, 10L, 0L, "KRW", BigDecimal.ONE,
            null, null, null, 0, YNType.Y, YNType.N, null, null, null, null, null, null, null,
            List.of(), null, null, null);
        given(assetService.createAsset(any())).willReturn(bank);

        mockMvc.perform(post("/api/v1/asset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetName\":\"통장\",\"assetType\":\"BANK_ACCOUNT\",\"balance\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fxCash").isArray())
                .andExpect(jsonPath("$.data.fxCash").isEmpty())
                .andExpect(jsonPath("$.data.fxCashBalance").value(0));
    }

    @Test
    @DisplayName("POST /asset-trade — 외화 결제 칸이 명령으로 가고 응답에 숫자로 돌아온다")
    void tradeRoundTrip() throws Exception {
        given(assetTradeService.createTrade(any())).willReturn(new AssetTradeServiceDto.TradeInfo(
            1L, 11L, TradeType.BUY, HoldingType.STOCK, "AAPL", true, new BigDecimal("10"),
            1_710_483L, 1_704L, null, LocalDateTime.of(2026, 12, 3, 10, 0), null, null, "애플", "APPLE INC",
            "USD", new BigDecimal("1234.56000000"), new BigDecimal("1.23000000"), new BigDecimal("1385.500000"),
            "NAS", "AAPL", null, null));

        mockMvc.perform(post("/api/v1/asset-trade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetRowId\":11,\"tradeType\":\"BUY\",\"holdingKey\":\"AAPL\",\"linked\":true,"
                                + "\"quantity\":10,\"settlementCurrency\":\"USD\",\"fxAmount\":1234.56,"
                                + "\"fxFee\":\"1.23\",\"fxRate\":1385.5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.settlementCurrency").value("USD"))
                .andExpect(jsonPath("$.data.amount").value(1710483))
                .andExpect(jsonPath("$.data.fee").value(1704))
                .andExpect(content().string(containsString("\"fxAmount\":1234.56000000")))
                .andExpect(content().string(containsString("\"fxFee\":1.23000000")))
                .andExpect(content().string(containsString("\"fxRate\":1385.500000")));

        ArgumentCaptor<AssetTradeServiceDto.CreateTradeCommand> captor =
            ArgumentCaptor.forClass(AssetTradeServiceDto.CreateTradeCommand.class);
        verify(assetTradeService).createTrade(captor.capture());
        AssetTradeServiceDto.CreateTradeCommand c = captor.getValue();
        assertThat(c.userRowId()).isEqualTo(1L);
        assertThat(c.settlementCurrency()).isEqualTo("USD");
        assertThat(c.fxAmount()).isEqualTo(new BigDecimal("1234.56"));
        assertThat(c.fxFee()).isEqualTo(new BigDecimal("1.23"));
        assertThat(c.fxRate()).isEqualTo(new BigDecimal("1385.5"));
        assertThat(c.amount()).isNull();
    }

    @Test
    @DisplayName("원화 결제 거래 응답 — 외화 칸은 null")
    void krwTradeHasNullFx() throws Exception {
        given(assetTradeService.createTrade(any())).willReturn(new AssetTradeServiceDto.TradeInfo(
            1L, 11L, TradeType.BUY, HoldingType.STOCK, "005930", true, BigDecimal.ONE,
            70_000L, 0L, null, LocalDateTime.of(2026, 12, 3, 10, 0), null, null, null, null,
            null, null, null, null, null, null, null, null));

        mockMvc.perform(post("/api/v1/asset-trade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetRowId\":11,\"tradeType\":\"BUY\",\"holdingKey\":\"005930\","
                                + "\"linked\":true,\"quantity\":1,\"amount\":70000,\"fee\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.settlementCurrency").doesNotExist())
                .andExpect(jsonPath("$.data.fxAmount").doesNotExist());
    }

    @Test
    @DisplayName("POST /asset-trade/preview — 외화 미리보기 칸")
    void previewFx() throws Exception {
        given(assetTradeService.previewTrade(any())).willReturn(new AssetTradeServiceDto.TradePreview(
            0L, null, 0L, 5_000L, 0L, "KRW", null,
            "USD", new BigDecimal("50.00"), new BigDecimal("-1235.79"), new BigDecimal("-1185.79"),
            1_710_483L, 1_704L, false, null));

        mockMvc.perform(post("/api/v1/asset-trade/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetRowId\":11,\"tradeType\":\"BUY\",\"holdingKey\":\"AAPL\",\"linked\":true,"
                                + "\"quantity\":10,\"settlementCurrency\":\"USD\",\"fxAmount\":1234.56,"
                                + "\"fxFee\":1.23,\"fxRate\":1385.5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fxCurrency").value("USD"))
                .andExpect(jsonPath("$.data.amountKrw").value(1710483))
                .andExpect(jsonPath("$.data.feeKrw").value(1704))
                .andExpect(jsonPath("$.data.fxLineCreated").value(false))
                .andExpect(jsonPath("$.data.cashDelta").value(0))
                .andExpect(content().string(containsString("\"fxBefore\":50.00")))
                .andExpect(content().string(containsString("\"fxDelta\":-1235.79")))
                .andExpect(content().string(containsString("\"fxAfter\":-1185.79")));
    }
}
