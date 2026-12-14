package io.groo.damda.toss.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.toss.dto.TossAccountDto;
import io.groo.damda.toss.dto.TossIndicatorDto;
import io.groo.damda.toss.dto.TossMarketDto;
import io.groo.damda.toss.dto.TossMarketInfoDto;
import io.groo.damda.toss.dto.TossRankingDto;
import io.groo.damda.toss.dto.TossStockDto;

import java.util.List;

/**
 * 토스증권 Open API 조회 서비스 (읽기 전용 프록시).<br>
 * 주문 등 계좌에 영향을 주는 기능은 1차 범위에서 제외한다.
 *
 * <p>토스 API는 시세·종목·시장정보도 발급된 access token 으로만 호출하며 권한 scope 구분이 없으므로
 * (OpenAPI security: oauth2ClientCredentials, scopes 비어있음), 모든 조회는 사용자 본인이 등록한
 * 개인 키로 대리 수행한다. 따라서 모든 메서드가 {@code userRowId} 를 받는다.</p>
 */
public interface TossQueryService {

    // === Market Data (시세) ===

    /** 호가 조회 */
    TossMarketDto.OrderbookResponse getOrderbook(Long userRowId, String symbol);

    /** 최근 체결 내역 조회 */
    List<TossMarketDto.Trade> getTrades(Long userRowId, String symbol, Integer count);

    /** 상/하한가 조회 */
    TossMarketDto.PriceLimitResponse getPriceLimits(Long userRowId, String symbol);

    // === Stock Info (종목 정보) ===

    /** 종목 기본 정보 조회 (여러 종목은 콤마로 구분) */
    List<TossStockDto.StockInfo> getStocks(Long userRowId, String symbols);

    /** 매수 유의사항 조회 */
    List<TossStockDto.StockWarning> getStockWarnings(Long userRowId, String symbol);

    // === Rankings (주식 랭킹) ===

    /**
     * 주식 랭킹 조회. 상위 100위까지.
     *
     * @param type          MARKET_TRADING_AMOUNT | MARKET_TRADING_VOLUME | TOP_GAINERS | TOP_LOSERS
     *                      | TOSS_SECURITIES_TRADING_AMOUNT | TOSS_SECURITIES_TRADING_VOLUME
     * @param marketCountry KR | US
     * @param duration      realtime | 1d | 1w | 1mo | 3mo | 6mo | 1y (TOP_GAINERS/LOSERS 는 realtime 미지원)
     */
    TossRankingDto.RankingResponse getRankings(Long userRowId, String type, String marketCountry,
                                               String duration, Boolean excludeInvestmentCaution, Integer count);

    // === Market Indicators (시장 지표: 국내 지수·국채) ===

    /** 시장 지표 현재가 조회 (토스 카탈로그 8종: KOSPI, KOSDAQ, KR_BOND_2Y~30Y. 콤마 구분) */
    List<TossIndicatorDto.IndicatorPriceResponse> getMarketIndicatorPrices(Long userRowId, String symbols);

    /**
     * 시장 지표 캔들 조회. 지수는 1m|1d, 국채는 1d 만 지원.
     * 요청당 {@code size} 개(토스 상한 200), 더 과거가 있으면 {@code meta.nextCursor}(= 토스 nextBefore)를 다음 {@code cursor} 로.
     */
    CursorResponse<TossIndicatorDto.IndicatorCandle> getMarketIndicatorCandles(Long userRowId, String symbol,
                                                                               String interval, Integer size, String cursor);

    // === Market Info (환율·장 일정) ===

    /**
     * 환율 조회 — <b>과거 시점({@code dateTime})을 물을 때만</b> 쓴다. 지금 환율은 공통 캐시를 지나는
     * {@code SecuritiesMarketService#getExchangeRate} 로 부른다(현재가 · 캔들도 마찬가지로 게이트웨이로 옮겼다).
     */
    TossMarketInfoDto.ExchangeRateResponse getExchangeRate(Long userRowId, String baseCurrency, String quoteCurrency, String dateTime);

    /** 국내 장 운영 정보 조회 */
    TossMarketInfoDto.KrMarketCalendarResponse getKrMarketCalendar(Long userRowId, String date);

    /** 해외(미국) 장 운영 정보 조회 */
    TossMarketInfoDto.UsMarketCalendarResponse getUsMarketCalendar(Long userRowId, String date);

    // === Account / Asset (계좌·보유자산) ===

    /** 계좌 목록 조회 */
    List<TossAccountDto.Account> getAccounts(Long userRowId);

    /** 보유 주식 조회 (accountSeq = 토스증권 계좌 식별 키) */
    TossAccountDto.HoldingsOverview getHoldings(Long userRowId, Long accountSeq, String symbol);

    // === 13b-0 · 투자자별 · 주문 가능 · 수수료 ===

    /**
     * 국내 종목 투자자별 매매동향(최신순, 순매수 주). 나무와 같은 {@link InvestorTradingDay} 모양.
     * 토스는 국내 종목만 지원한다(다른 시장은 상류가 400).
     *
     * @param count 조회 수(최대 100). null 이면 상류 기본값
     */
    List<InvestorTradingDay> getInvestorTrading(Long userRowId, String symbol, Integer count);

    /** 매수 가능 금액(현금 기반). {@code currency} KRW | USD. 계좌 고르기는 보유 조회와 같다. */
    TossAccountDto.BuyingPower getBuyingPower(Long userRowId, Long accountSeq, String currency);

    /** 이 계좌의 시장별 매매 수수료율. */
    List<TossAccountDto.Commission> getCommissions(Long userRowId, Long accountSeq);
}
