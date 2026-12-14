package io.groo.damda.toss.api.dto;

import java.util.List;

/**
 * 토스증권 Open API 원본 응답 — 계좌 · 자산(계좌 목록 · 보유 주식 · 매수 가능 금액 · 판매 가능 수량 · 수수료).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossAccountApiDto {

    private TossAccountApiDto() {
    }

    /**
     * {@code Account}.
     */
    public record Account(
            /** 계좌번호 */
            String accountNo,
            /** 계좌 식별 키. 주문 등 API 호출 시 이 값을 사용 */
            Long accountSeq,
            /** 계좌 유형. 현재는 BROKERAGE 만 지원합니다. */
            String accountType
    ) {
    }

    /**
     * {@code HoldingsOverview}.
     */
    public record HoldingsOverview(
            /** 투자원금. 전체 보유 종목의 통화별 합산 */
            Price totalPurchaseAmount,
            /** 시장 평가금액. 전체 보유 종목의 통화별 합산 */
            OverviewMarketValue marketValue,
            /** 손익. 전체 보유 종목의 통화별 합산 */
            OverviewProfitLoss profitLoss,
            /** 일간 손익. 전체 보유 종목의 통화별 합산 */
            OverviewDailyProfitLoss dailyProfitLoss,
            /** 보유 종목 목록. 보유 종목이 없으면 빈 배열 */
            List<HoldingsItem> items
    ) {
    }

    /**
     * {@code Price} — 통화별 합산 금액. 각 통화 필드는 해당 통화로 거래된 종목의 합만 포함합니다 (환율 환산을 통한 통화 간 합산 미포함)..
     */
    public record Price(
            /** KRW로 거래되는 국내 종목의 합산 금액. 국내 종목이 없으면 0 */
            String krw,
            /** USD로 거래되는 해외 종목의 합산 금액. 해외 종목이 없으면 null */
            String usd
    ) {
    }

    /**
     * {@code OverviewMarketValue} — 시장 평가금액. 전체 보유 종목의 통화별 합산.
     */
    public record OverviewMarketValue(
            /** 시장 평가금액 */
            Price amount,
            /** 세금/수수료 공제 후 평가금액 */
            Price amountAfterCost
    ) {
    }

    /**
     * {@code OverviewProfitLoss} — 손익. 전체 보유 종목의 통화별 합산.
     */
    public record OverviewProfitLoss(
            /** 손익금액 */
            Price amount,
            /** 세금/수수료 공제 후 손익금액 */
            Price amountAfterCost,
            /** 손익률 (소수비율). 전체 자산을 현재 환율로 원화 환산한 기준. 0.1516 = 15.16% */
            String rate,
            /** 세금/수수료 공제 후 손익률 (소수비율). 전체 자산을 현재 환율로 원화 환산한 기준. 0.1406 = 14.06% */
            String rateAfterCost
    ) {
    }

    /**
     * {@code OverviewDailyProfitLoss} — 일간 손익. 전체 보유 종목의 통화별 합산.
     */
    public record OverviewDailyProfitLoss(
            /** 일간 손익금액 */
            Price amount,
            /** 일간 손익률 (소수비율). 전체 자산을 현재 환율로 원화 환산한 기준. 0.0185 = 1.85% */
            String rate
    ) {
    }

    /**
     * {@code HoldingsItem}.
     */
    public record HoldingsItem(
            /** 종목 심볼. KR: 6자리 종목코드 (숫자 또는 영문·숫자 조합), US: 티커 */
            String symbol,
            /** 종목명 */
            String name,
            /** 시장 국가 구분. */
            String marketCountry,
            /** 통화 코드. */
            String currency,
            /** 보유 수량 */
            String quantity,
            /** 현재가. 거래 통화(currency) 기준 */
            String lastPrice,
            /** 매수 평균가. 거래 통화(currency) 기준 */
            String averagePurchasePrice,
            /** 시장 평가. 거래 통화(currency) 기준 */
            MarketValue marketValue,
            /** 손익. 거래 통화(currency) 기준 */
            ProfitLoss profitLoss,
            /** 일간 손익. 거래 통화(currency) 기준 */
            DailyProfitLoss dailyProfitLoss,
            /** 비용. 거래 통화(currency) 기준 */
            Cost cost
    ) {
    }

    /**
     * {@code MarketValue} — 시장 평가. 거래 통화(currency) 기준.
     */
    public record MarketValue(
            /** 매입금액 */
            String purchaseAmount,
            /** 시장 평가금액 */
            String amount,
            /** 세금/수수료 공제 후 평가금액 */
            String amountAfterCost
    ) {
    }

    /**
     * {@code ProfitLoss} — 손익. 거래 통화(currency) 기준.
     */
    public record ProfitLoss(
            /** 손익금액 */
            String amount,
            /** 세금/수수료 공제 후 손익금액 */
            String amountAfterCost,
            /** 손익률. 소수비율 (0.1077 = 10.77%) */
            String rate,
            /** 세금/수수료 공제 후 손익률. 소수비율 (0.0846 = 8.46%) */
            String rateAfterCost
    ) {
    }

    /**
     * {@code DailyProfitLoss} — 일간 손익. 거래 통화(currency) 기준.
     */
    public record DailyProfitLoss(
            /** 일간 손익금액 */
            String amount,
            /** 일간 손익률. 소수비율 (0.0141 = 1.41%) */
            String rate
    ) {
    }

    /**
     * {@code Cost} — 비용. 거래 통화(currency) 기준.
     */
    public record Cost(
            /** 수수료 */
            String commission,
            /** 세금. 세금이 없는 경우 null */
            String tax
    ) {
    }

    /**
     * {@code BuyingPowerResponse}.
     */
    public record BuyingPowerResponse(
            /** 통화 코드. */
            String currency,
            /** 현금 기반 매수 가능 금액 (미수 미발생 기준). */
            String cashBuyingPower
    ) {
    }

    /**
     * {@code SellableQuantityResponse}.
     */
    public record SellableQuantityResponse(
            /** 판매 가능 수량. */
            String sellableQuantity
    ) {
    }

    /**
     * {@code Commission}.
     */
    public record Commission(
            /** 시장 국가 구분. */
            String marketCountry,
            /** 매매 수수료율 (소수 비율). 예: `0.00015` = 0.015% */
            String commissionRate,
            /** 수수료 적용 시작일 (YYYY-MM-DD, KST 기준). 해외주식은 null */
            String startDate,
            /** 수수료 적용 종료일 (YYYY-MM-DD, KST 기준). 무기한 적용 시 null */
            String endDate
    ) {
    }
}
