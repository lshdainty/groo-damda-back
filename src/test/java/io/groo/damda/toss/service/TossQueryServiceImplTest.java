package io.groo.damda.toss.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.toss.api.TossAccountApi;
import io.groo.damda.toss.api.TossIndicatorApi;
import io.groo.damda.toss.api.TossMarketApi;
import io.groo.damda.toss.api.TossMarketInfoApi;
import io.groo.damda.toss.api.TossRankingApi;
import io.groo.damda.toss.api.TossStockApi;
import io.groo.damda.toss.api.TossTradingTrendApi;
import io.groo.damda.toss.api.dto.TossAccountApiDto;
import io.groo.damda.toss.api.dto.TossIndicatorApiDto;
import io.groo.damda.toss.api.dto.TossRankingApiDto;
import io.groo.damda.toss.api.dto.TossTradingTrendApiDto;
import io.groo.damda.toss.dto.TossAccountDto;
import io.groo.damda.toss.dto.TossIndicatorDto;
import io.groo.damda.toss.dto.TossMarketDto;
import io.groo.damda.toss.dto.TossRankingDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 서비스 규칙 — 지표 캔들 커서 프록시(토스 nextBefore → CursorResponse.meta.nextCursor), 선택 파라미터 생략, 국내 종목
 * 판정, 통화 검사. 종목 현재가 · 캔들은 게이트웨이로 옮겼다({@code TossSecuritiesGatewayTest}). L1 API 는 목으로 두고 <b>무엇을 넘겼는지</b>를 본다.
 *
 * <p>L1 로 옮기면서 목 대상만 바꿨다(예전 {@code client.get(path, query)} → L1 메서드의 인자). 검증 내용은 같다.
 * 응답 JSON 모양이 예전과 같은지는 {@code TossQueryResponseShapeTest} 가 실제 문서 예시로 본다.
 */
@ExtendWith(MockitoExtension.class)
class TossQueryServiceImplTest {

    @Mock private TossMarketApi marketApi;
    @Mock private TossStockApi stockApi;
    @Mock private TossRankingApi rankingApi;
    @Mock private TossIndicatorApi indicatorApi;
    @Mock private TossMarketInfoApi marketInfoApi;
    @Mock private TossAccountApi accountApi;
    @Mock private TossTradingTrendApi tradingTrendApi;
    @Mock private io.groo.damda.stock.service.StockMasterResolver stockMasterResolver;
    @InjectMocks private TossQueryServiceImpl sut;

    private static final long USER = 1L;





    @Test
    @DisplayName("랭킹 조회 — 파라미터를 그대로 넘기고 원본을 응답 DTO 로 옮긴다")
    void getRankings_buildsQuery() {
        given(rankingApi.getRankings(USER, "TOP_GAINERS", "KR", "1d", true, 20))
                .willReturn(new TossRankingApiDto.RankingResponse("2026-07-31T09:00:00+09:00",
                        List.of(new TossRankingApiDto.RankingItem(1, "005930", "KRW",
                                new TossRankingApiDto.RankingPrice("72000", "71000", "0.0141"), "1000", "72000000"))));

        TossRankingDto.RankingResponse result = sut.getRankings(USER, "TOP_GAINERS", "KR", "1d", true, 20);

        assertThat(result.rankings()).hasSize(1);
        assertThat(result.rankings().get(0).price().changeRate()).isEqualTo("0.0141");
        assertThat(result.rankings().get(0).rank()).isEqualTo(1);
    }

    @Test
    @DisplayName("랭킹 조회 — 선택 파라미터 미지정은 null 로 넘긴다(L1 이 쿼리에서 뺀다) · 상류가 비면 null")
    void getRankings_omitsOptionalParams() {
        assertThat(sut.getRankings(USER, "MARKET_TRADING_AMOUNT", "US", "realtime", null, null)).isNull();

        verify(rankingApi).getRankings(USER, "MARKET_TRADING_AMOUNT", "US", "realtime", null, null);
    }

    @Test
    @DisplayName("시장 지표 현재가 — symbols 콤마 다건을 그대로 전달")
    void getMarketIndicatorPrices_passesSymbols() {
        given(indicatorApi.getMarketIndicatorPrices(USER, "KOSPI,KOSDAQ"))
                .willReturn(List.of(new TossIndicatorApiDto.MarketIndicatorPriceResponse("KOSPI", null, "2812.45")));

        List<TossIndicatorDto.IndicatorPriceResponse> result = sut.getMarketIndicatorPrices(USER, "KOSPI,KOSDAQ");

        assertThat(result).singleElement()
                .extracting(TossIndicatorDto.IndicatorPriceResponse::lastPrice).isEqualTo("2812.45");
    }

    @Test
    @DisplayName("시장 지표 캔들 — 심볼 + candles 와 동일한 커서 정규화")
    void getMarketIndicatorCandles_mapsToCursorResponse() {
        given(indicatorApi.getMarketIndicatorCandles(USER, "KOSPI", "1d", 30, "b111"))
                .willReturn(new TossIndicatorApiDto.MarketIndicatorCandlePageResponse(List.of(
                        new TossIndicatorApiDto.MarketIndicatorCandle("t1", "2800", "2820", "2790", "2812", "0")), "b777"));

        CursorResponse<TossIndicatorDto.IndicatorCandle> result =
                sut.getMarketIndicatorCandles(USER, "KOSPI", "1d", 30, "b111");

        assertThat(result.getContent()).containsExactly(
                new TossIndicatorDto.IndicatorCandle("t1", "2800", "2820", "2790", "2812", "0"));
        assertThat(result.getMeta().isHasNext()).isTrue();
        assertThat(result.getMeta().getNextCursor()).isEqualTo("b777");
    }

    // === 13b-0 ===


    private static TossTradingTrendApiDto.InvestorTradingVolume vol(String net) {
        return new TossTradingTrendApiDto.InvestorTradingVolume(null, null, net);
    }

    @Test
    @DisplayName("[13b-0 줄 5] 투자자별 — 나무와 같은 InvestorTradingDay · 당일 잠정의 개인 null 은 그대로 null · count 상한 100")
    void getInvestorTrading_mapsToCommonShape() {
        given(tradingTrendApi.getStockInvestorTrading(USER, "005930", 100, null))
                .willReturn(new TossTradingTrendApiDto.StockInvestorTradingResponse(null, List.of(
                        new TossTradingTrendApiDto.StockInvestorTradingRecord("2026-10-23", null, null, vol("-300"),
                                new TossTradingTrendApiDto.StockInstitutionTradingVolume(null, null, "100", null),
                                null, null, null),
                        new TossTradingTrendApiDto.StockInvestorTradingRecord("2026-10-22", null, vol("200"),
                                vol("-50"), null, null, null, null))));

        List<InvestorTradingDay> days = sut.getInvestorTrading(USER, "005930", 500);

        assertThat(days).containsExactly(
                new InvestorTradingDay("2026-10-23", null, "-300", "100"),
                new InvestorTradingDay("2026-10-22", "200", "-50", null));
    }

    @Test
    @DisplayName("[13b-0 줄 5] 투자자별 — 응답이 비면 빈 목록 · count 를 안 주면 싣지 않는다")
    void getInvestorTrading_empty() {
        assertThat(sut.getInvestorTrading(USER, "005930", null)).isEmpty();

        verify(tradingTrendApi).getStockInvestorTrading(USER, "005930", null, null);
    }

    @Test
    @DisplayName("[13b-0 줄 5] 투자자별 — 미국 종목은 400 이 아니라 빈 목록, 상류를 부르지 않는다")
    void getInvestorTrading_usSymbolReturnsEmptyWithoutUpstream() {
        io.groo.damda.stock.domain.StockMaster us = io.groo.damda.stock.domain.StockMaster.create(
                io.groo.damda.stock.type.MasterSource.KIS,
                io.groo.damda.stock.client.dto.InstrumentRecord.kis(io.groo.damda.stock.type.StockMarket.NAS,
                        "MOA", null, null, "MOA", "MOA", io.groo.damda.stock.type.StockSecurityType.STOCK, "USD"));
        given(stockMasterResolver.resolve((io.groo.damda.stock.type.StockMarket) null, "MOA"))
                .willReturn(java.util.Optional.of(us));

        assertThat(sut.getInvestorTrading(USER, "MOA", 5)).isEmpty();

        verify(tradingTrendApi, never()).getStockInvestorTrading(any(), any(), any(), any());
    }

    @Test
    @DisplayName("[13b-0 검수] 주문 가능 — KRW · USD 가 아닌 통화는 400 (상류 502 로 새지 않는다)")
    void getBuyingPower_rejectsUnknownCurrency() {
        assertThatThrownBy(() -> sut.getBuyingPower(USER, 77L, "JPY")).isInstanceOf(InvalidValueException.class);

        verifyNoInteractions(accountApi);
    }

    @Test
    @DisplayName("[13b-0 줄 6] 주문 가능 — 본인 계좌(accountSeq)와 통화를 넘긴다")
    void getBuyingPower() {
        given(accountApi.getBuyingPower(USER, 77L, "USD"))
                .willReturn(new TossAccountApiDto.BuyingPowerResponse("USD", "1234.56"));

        TossAccountDto.BuyingPower bp = sut.getBuyingPower(USER, 77L, "USD");

        assertThat(bp).isEqualTo(new TossAccountDto.BuyingPower("USD", "1234.56"));
    }

    @Test
    @DisplayName("[13b-0 줄 7] 수수료율 — 본인 계좌로 그대로 내린다")
    void getCommissions() {
        given(accountApi.getCommissions(USER, 77L)).willReturn(List.of(
                new TossAccountApiDto.Commission("KR", "0.00015", "2026-01-01", null),
                new TossAccountApiDto.Commission("US", "0.0025", null, null)));

        assertThat(sut.getCommissions(USER, 77L)).containsExactly(
                new TossAccountDto.Commission("KR", "0.00015", "2026-01-01", null),
                new TossAccountDto.Commission("US", "0.0025", null, null));
    }

    @Test
    @DisplayName("상류가 result 를 비워 보내면(null) 예전처럼 null 을 그대로 돌려준다")
    void nullResultStaysNull() {
        given(accountApi.getCommissions(USER, 1L)).willReturn(null);

        assertThat(sut.getOrderbook(USER, "005930")).isNull();
        assertThat(sut.getHoldings(USER, 1L, null)).isNull();
        assertThat(sut.getKrMarketCalendar(USER, null)).isNull();
        assertThat(sut.getCommissions(USER, 1L)).isNull();
        verify(marketApi).getOrderbook(eq(USER), eq("005930"));
        verify(accountApi).getHoldings(eq(USER), eq(1L), isNull());
        verify(marketApi, never()).getCandles(any(), any(), any(), anyInt(), any(), any());
    }
}
