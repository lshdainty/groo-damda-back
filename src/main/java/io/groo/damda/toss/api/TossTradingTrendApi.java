package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossTradingTrendApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * 토스증권 L1 — 종목 매매 동향 — 투자자 · 프로그램 · 공매도 · 신용 · 대차 (국내 종목, {@code until} 날짜형 연속조회).
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossTradingTrendApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossTradingTrendApi {

    private static final ParameterizedTypeReference<TossEnvelope<TossTradingTrendApiDto.StockInvestorTradingResponse>> GET_STOCK_INVESTOR_TRADING =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossTradingTrendApiDto.ProgramTradesResponse>> GET_STOCK_PROGRAM_TRADES =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossTradingTrendApiDto.ShortSellingResponse>> GET_STOCK_SHORT_SELLING =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossTradingTrendApiDto.CreditTradesResponse>> GET_STOCK_CREDIT_TRADES =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossTradingTrendApiDto.SecuritiesLendingResponse>> GET_STOCK_SECURITIES_LENDING =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 투자자별 매매동향 조회 — {@code GET /api/v1/stocks/{symbol}/investor-trading} · 유량 그룹 {@code STOCK_TRADING_TREND}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 국내(KR) 종목 심볼. KRX 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0).
     * @param count 선택(null 이면 싣지 않는다) — 조회 수 (최대 100)
     * @param until 선택(null 이면 싣지 않는다) — 조회 기준일 (inclusive, `YYYY-MM-DD`). 이 날짜까지의 데이터를 최신순으로 `count` 개 반환합니다.
     */
    public TossTradingTrendApiDto.StockInvestorTradingResponse getStockInvestorTrading(Long userRowId, String symbol, Integer count, String until) {
        return client.call(userRowId, TossRateLimitGroup.STOCK_TRADING_TREND, null,
            BrokerRequest.get("/api/v1/stocks/{symbol}/investor-trading")
                .pathVar("symbol", symbol)
                .query("count", count)
                .query("until", until), GET_STOCK_INVESTOR_TRADING);
    }

    /**
     * 프로그램매매 동향 조회 — {@code GET /api/v1/stocks/{symbol}/program-trades} · 유량 그룹 {@code STOCK_TRADING_TREND}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 국내(KR) 종목 심볼. KRX 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0).
     * @param count 선택(null 이면 싣지 않는다) — 조회 수 (최대 100)
     * @param until 선택(null 이면 싣지 않는다) — 조회 기준일 (inclusive, `YYYY-MM-DD`). 이 날짜까지의 데이터를 최신순으로 `count` 개 반환합니다.
     */
    public TossTradingTrendApiDto.ProgramTradesResponse getStockProgramTrades(Long userRowId, String symbol, Integer count, String until) {
        return client.call(userRowId, TossRateLimitGroup.STOCK_TRADING_TREND, null,
            BrokerRequest.get("/api/v1/stocks/{symbol}/program-trades")
                .pathVar("symbol", symbol)
                .query("count", count)
                .query("until", until), GET_STOCK_PROGRAM_TRADES);
    }

    /**
     * 공매도 동향 조회 — {@code GET /api/v1/stocks/{symbol}/short-selling} · 유량 그룹 {@code STOCK_TRADING_TREND}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 국내(KR) 종목 심볼. KRX 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0).
     * @param count 선택(null 이면 싣지 않는다) — 조회 수 (최대 100)
     * @param until 선택(null 이면 싣지 않는다) — 조회 기준일 (inclusive, `YYYY-MM-DD`). 이 날짜까지의 데이터를 최신순으로 `count` 개 반환합니다.
     */
    public TossTradingTrendApiDto.ShortSellingResponse getStockShortSelling(Long userRowId, String symbol, Integer count, String until) {
        return client.call(userRowId, TossRateLimitGroup.STOCK_TRADING_TREND, null,
            BrokerRequest.get("/api/v1/stocks/{symbol}/short-selling")
                .pathVar("symbol", symbol)
                .query("count", count)
                .query("until", until), GET_STOCK_SHORT_SELLING);
    }

    /**
     * 신용거래 동향 조회 — {@code GET /api/v1/stocks/{symbol}/credit-trades} · 유량 그룹 {@code STOCK_TRADING_TREND}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 국내(KR) 종목 심볼. KRX 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0).
     * @param count 선택(null 이면 싣지 않는다) — 조회 수 (최대 100)
     * @param until 선택(null 이면 싣지 않는다) — 조회 기준일 (inclusive, `YYYY-MM-DD`). 이 날짜까지의 데이터를 최신순으로 `count` 개 반환합니다.
     */
    public TossTradingTrendApiDto.CreditTradesResponse getStockCreditTrades(Long userRowId, String symbol, Integer count, String until) {
        return client.call(userRowId, TossRateLimitGroup.STOCK_TRADING_TREND, null,
            BrokerRequest.get("/api/v1/stocks/{symbol}/credit-trades")
                .pathVar("symbol", symbol)
                .query("count", count)
                .query("until", until), GET_STOCK_CREDIT_TRADES);
    }

    /**
     * 대차거래 동향 조회 — {@code GET /api/v1/stocks/{symbol}/securities-lending} · 유량 그룹 {@code STOCK_TRADING_TREND}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 국내(KR) 종목 심볼. KRX 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0).
     * @param count 선택(null 이면 싣지 않는다) — 조회 수 (최대 100)
     * @param until 선택(null 이면 싣지 않는다) — 조회 기준일 (inclusive, `YYYY-MM-DD`). 이 날짜까지의 데이터를 최신순으로 `count` 개 반환합니다.
     */
    public TossTradingTrendApiDto.SecuritiesLendingResponse getStockSecuritiesLending(Long userRowId, String symbol, Integer count, String until) {
        return client.call(userRowId, TossRateLimitGroup.STOCK_TRADING_TREND, null,
            BrokerRequest.get("/api/v1/stocks/{symbol}/securities-lending")
                .pathVar("symbol", symbol)
                .query("count", count)
                .query("until", until), GET_STOCK_SECURITIES_LENDING);
    }
}
