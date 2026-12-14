package io.groo.damda.toss.api.dto;

import java.util.List;

/**
 * 토스증권 Open API 원본 응답 — 랭킹(주식 · 투자자별 순매수).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossRankingApiDto {

    private TossRankingApiDto() {
    }

    /**
     * {@code RankingResponse}.
     */
    public record RankingResponse(
            /** 랭킹 집계 기준 시각. `rankings` 가 빈 배열이면 null */
            String rankedAt,
            /** 랭킹 종목 목록 (순위 오름차순). 집계 데이터가 없으면 빈 배열. 항목 수는 `count` 이하일 수 있습니다. */
            List<RankingItem> rankings
    ) {
    }

    /**
     * {@code RankingItem}.
     */
    public record RankingItem(
            /** 순위. 1부터 시작 */
            Integer rank,
            /** 종목 심볼. KR: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL) */
            String symbol,
            /** 통화 코드. */
            String currency,
            RankingPrice price,
            /** 거래량 (`duration` 누적). 집계 기준은 `type` 이 결정합니다 — */
            String tradingVolume,
            /** 거래대금 (`duration` 누적). 집계 기준은 `tradingVolume` 과 동일합니다. */
            String tradingAmount
    ) {
    }

    /**
     * {@code RankingPrice}.
     */
    public record RankingPrice(
            /** 현재가 */
            String lastPrice,
            /** 기준가. `TOP_GAINERS` / `TOP_LOSERS` 는 `duration` 시작 시점 기준가, */
            String basePrice,
            /** 등락률, 소수비율 (`0.0125` = 1.25%). `(lastPrice - basePrice) / basePrice`. */
            String changeRate
    ) {
    }

    /**
     * {@code InvestorTradingRankingResponse}.
     */
    public record InvestorTradingRankingResponse(
            /** 외국인 */
            InvestorNetTradingRanking foreigner,
            /** 기관 */
            InvestorNetTradingRanking institution,
            /** 개인 */
            InvestorNetTradingRanking individual
    ) {
    }

    /**
     * {@code InvestorNetTradingRanking}.
     */
    public record InvestorNetTradingRanking(
            /** 해당 투자자 랭킹의 마지막 갱신 시각입니다. 투자자마다 갱신 시점이 달라 서로 다를 수 있습니다. */
            String rankedAt,
            /** 순매수 상위 종목 (`netBuyAmount` 내림차순). 항목 수는 `count` 이하일 수 있습니다. */
            List<NetBuyRankingItem> netBuyRankings,
            /** 순매도 상위 종목 (`netSellAmount` 내림차순). 항목 수는 `count` 이하일 수 있습니다. */
            List<NetSellRankingItem> netSellRankings
    ) {
    }

    /**
     * {@code NetBuyRankingItem}.
     */
    public record NetBuyRankingItem(
            /** 순위. 1부터 시작 */
            Integer rank,
            /** 종목 심볼. 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0167A0) */
            String symbol,
            /** 통화 코드. */
            String currency,
            /** 순매수 거래액 (매수 − 매도). 원화(KRW) 정수, 항상 양수 */
            String netBuyAmount
    ) {
    }

    /**
     * {@code NetSellRankingItem}.
     */
    public record NetSellRankingItem(
            /** 순위. 1부터 시작 */
            Integer rank,
            /** 종목 심볼. 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0167A0) */
            String symbol,
            /** 통화 코드. */
            String currency,
            /** 순매도 거래액 (매도 − 매수). 원화(KRW) 정수, 항상 양수 */
            String netSellAmount
    ) {
    }
}
