package io.groo.damda.toss.api.dto;

import java.util.List;

/**
 * 토스증권 Open API 원본 응답 — 시장 지표(현재가 · 캔들 · 지수 투자자별 매매대금).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossIndicatorApiDto {

    private TossIndicatorApiDto() {
    }

    /**
     * {@code MarketIndicatorPriceResponse}.
     */
    public record MarketIndicatorPriceResponse(
            /** 시장 지표 심볼. `GET /api/v1/market-indicators/prices` 의 심볼 카탈로그 참조 */
            String symbol,
            /** 데이터 시각. 데이터 미제공 시 null */
            String timestamp,
            /** 현재가. 시장 호가 그대로이며, 통화·단위는 심볼 카탈로그를 따릅니다 */
            String lastPrice
    ) {
    }

    /**
     * {@code MarketIndicatorCandlePageResponse}.
     */
    public record MarketIndicatorCandlePageResponse(
            /** 캔들 목록. 최신순(`timestamp` 내림차순) 정렬 — 배열 첫 요소가 가장 최근 봉, 마지막 요소가 가장 오래된 봉입니다. */
            List<MarketIndicatorCandle> candles,
            /** 다음 페이지 조회 시 `before` 쿼리 파라미터에 그대로 전달. 마지막 페이지면 null. */
            String nextBefore
    ) {
    }

    /**
     * {@code MarketIndicatorCandle}.
     */
    public record MarketIndicatorCandle(
            /** 봉 시작 시각 */
            String timestamp,
            /** 시가 */
            String openPrice,
            /** 고가 */
            String highPrice,
            /** 저가 */
            String lowPrice,
            /** 종가 */
            String closePrice,
            /** 거래량 */
            String volume
    ) {
    }

    /**
     * {@code InvestorTradingResponse}.
     */
    public record InvestorTradingResponse(
            /** 다음 페이지 조회 기준일. 다음 페이지 조회 시 `until` 쿼리 파라미터에 그대로 전달. 더 이상 데이터가 없으면 null */
            String nextUntil,
            /** 집계 기간별 매매대금 기록 목록 (최신순). 데이터가 없으면 빈 배열 */
            List<InvestorTradingRecord> records
    ) {
    }

    /**
     * {@code InvestorTradingRecord}.
     */
    public record InvestorTradingRecord(
            /** 집계 기준일. `interval` 이 나타내는 집계 기간의 대표 일자 */
            String date,
            /** 해당 기록의 마지막 갱신 시각. 당일 기록은 장 종료 전까지 갱신될 수 있으므로, */
            String updatedAt,
            /** 개인 */
            InvestorTradingAmount individual,
            /** 외국인 합계 (등록·미등록 외국인 포함) */
            InvestorTradingAmount foreigner,
            /** 기관 합계. `buyAmount`/`sellAmount` 는 `breakdown` 7개 항목의 합과 일치합니다 */
            InstitutionTradingAmount institution,
            /** 기타법인 */
            InvestorTradingAmount otherCorporation
    ) {
    }

    /**
     * {@code InvestorTradingAmount}.
     */
    public record InvestorTradingAmount(
            /** 매수 거래대금 (KRW, 정수) */
            String buyAmount,
            /** 매도 거래대금 (KRW, 정수) */
            String sellAmount
    ) {
    }

    /**
     * {@code InstitutionTradingAmount}.
     */
    public record InstitutionTradingAmount(
            /** 기관 합계 매수 거래대금 (KRW, 정수). `breakdown` 7개 항목의 `buyAmount` 합과 일치 */
            String buyAmount,
            /** 기관 합계 매도 거래대금 (KRW, 정수). `breakdown` 7개 항목의 `sellAmount` 합과 일치 */
            String sellAmount,
            /** 기관 세부 7개 분류별 매매대금 */
            InstitutionTradingBreakdown breakdown
    ) {
    }

    /**
     * {@code InstitutionTradingBreakdown} — 기관 세부 7개 분류별 매매대금.
     */
    public record InstitutionTradingBreakdown(
            /** 금융투자 */
            InvestorTradingAmount financialInvestment,
            /** 보험 */
            InvestorTradingAmount insurance,
            /** 투신 */
            InvestorTradingAmount trust,
            /** 사모펀드 */
            InvestorTradingAmount privateEquityFund,
            /** 은행 */
            InvestorTradingAmount bank,
            /** 기타금융 */
            InvestorTradingAmount otherFinancialInstitution,
            /** 연기금 */
            InvestorTradingAmount pensionFund
    ) {
    }
}
