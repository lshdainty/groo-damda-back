package io.groo.damda.toss.api.dto;

import java.util.List;

/**
 * 토스증권 Open API 원본 응답 — 종목 매매 동향(투자자 · 프로그램 · 공매도 · 신용 · 대차).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossTradingTrendApiDto {

    private TossTradingTrendApiDto() {
    }

    /**
     * {@code StockInvestorTradingResponse}.
     */
    public record StockInvestorTradingResponse(
            /** 다음 페이지 조회 기준일. 다음 페이지 조회 시 `until` 쿼리 파라미터에 그대로 전달. 더 이상 데이터가 없으면 null */
            String nextUntil,
            /** 일별 투자자 매매동향 기록 목록 (최신순). 데이터가 없으면 빈 배열 */
            List<StockInvestorTradingRecord> records
    ) {
    }

    /**
     * {@code StockInvestorTradingRecord}.
     */
    public record StockInvestorTradingRecord(
            /** 매매 기준일 */
            String date,
            /** 기록 전체의 마지막 갱신 시각 (투자자별 매매동향과 `foreignerHolding`·`cfd` 반영 포함). */
            String updatedAt,
            /** 개인. 당일 잠정 기록에는 개인 잠정치가 제공되지 않아 null 이며, 확정치가 반영되는 당일 저녁부터 값이 채워집니다 */
            InvestorTradingVolume individual,
            /** 등록외국인. 미등록 외국인은 포함하지 않으며, 시장 지표의 투자자별 매매대금 */
            InvestorTradingVolume foreigner,
            /** 기관 합계 */
            StockInstitutionTradingVolume institution,
            /** 기타법인. 당일 잠정 기록에는 제공되지 않아 null 이며, 확정치가 반영되는 당일 저녁부터 값이 채워집니다 */
            InvestorTradingVolume otherCorporation,
            /** 외국인 보유 현황. 해당 일자의 보유 데이터가 아직 반영되지 않았으면 null (당일 저녁 반영, 다음 영업일 오전 확정 갱신될 수 있음) */
            ForeignerHolding foreignerHolding,
            /** CFD(차액결제거래) 잔고 현황. 해당 일자의 잔고 데이터가 아직 반영되지 않았으면 null (다음 영업일 새벽 반영, T+1) */
            CfdBalance cfd
    ) {
    }

    /**
     * {@code InvestorTradingVolume}.
     */
    public record InvestorTradingVolume(
            /** 매수 거래량 (주, 정수) */
            String buyVolume,
            /** 매도 거래량 (주, 정수) */
            String sellVolume,
            /** 순매수 거래량 (주, 정수). 매수 거래량 − 매도 거래량, 음수면 순매도 */
            String netBuyVolume
    ) {
    }

    /**
     * {@code StockInstitutionTradingVolume}.
     */
    public record StockInstitutionTradingVolume(
            /** 기관 합계 매수 거래량 (주, 정수). `breakdown` 7개 항목의 `buyVolume` 합과 일치 */
            String buyVolume,
            /** 기관 합계 매도 거래량 (주, 정수). `breakdown` 7개 항목의 `sellVolume` 합과 일치 */
            String sellVolume,
            /** 기관 합계 순매수 거래량 (주, 정수). 매수 − 매도, 음수면 순매도. `breakdown` 7개 항목의 `netBuyVolume` 합과 일치 */
            String netBuyVolume,
            /** 기관 세부 7개 분류별 거래량. 당일 잠정 기록에는 제공되지 않아 null 이며, 확정치가 반영되는 당일 저녁부터 값이 채워집니다 */
            StockInstitutionTradingBreakdown breakdown
    ) {
    }

    /**
     * {@code StockInstitutionTradingBreakdown} — 기관 세부 7개 분류별 매매 거래량.
     */
    public record StockInstitutionTradingBreakdown(
            /** 금융투자 */
            InvestorTradingVolume financialInvestment,
            /** 보험 */
            InvestorTradingVolume insurance,
            /** 투신 */
            InvestorTradingVolume trust,
            /** 사모펀드 */
            InvestorTradingVolume privateEquityFund,
            /** 은행 */
            InvestorTradingVolume bank,
            /** 기타금융 */
            InvestorTradingVolume otherFinancialInstitution,
            /** 연기금 */
            InvestorTradingVolume pensionFund
    ) {
    }

    /**
     * {@code ForeignerHolding}.
     */
    public record ForeignerHolding(
            /** 외국인 보유 주식 수 (주, 정수) */
            String holdingQuantity,
            /** 외국인 보유 한도 주식 수 (주, 정수) */
            String limitQuantity,
            /** 외국인 보유 비율 (소수 비율). 상장주식수 대비 보유 주식 수. 예: `0.5089` = 50.89% */
            String holdingRate
    ) {
    }

    /**
     * {@code CfdBalance}.
     */
    public record CfdBalance(
            /** CFD 매수 잔고 수량 (주, 정수) */
            String buyBalanceQuantity,
            /** CFD 매수 잔고 비율 (소수 비율). 상장주식수 대비 매수 잔고 수량. 예: `0.0002` = 0.02% */
            String buyBalanceRate,
            /** CFD 매도 잔고 수량 (주, 정수) */
            String sellBalanceQuantity,
            /** CFD 매도 잔고 비율 (소수 비율). 상장주식수 대비 매도 잔고 수량. 예: `0.0001` = 0.01% */
            String sellBalanceRate
    ) {
    }

    /**
     * {@code ProgramTradesResponse}.
     */
    public record ProgramTradesResponse(
            /** 다음 페이지 조회 기준일. 다음 페이지 조회 시 `until` 쿼리 파라미터에 그대로 전달. 더 이상 데이터가 없으면 null */
            String nextUntil,
            /** 일별 프로그램매매 기록 목록 (최신순). 데이터가 없으면 빈 배열 */
            List<ProgramTradeRecord> records
    ) {
    }

    /**
     * {@code ProgramTradeRecord}.
     */
    public record ProgramTradeRecord(
            /** 매매 기준일 */
            String date,
            /** 차익거래 */
            ProgramTradingVolume arbitrage,
            /** 비차익거래 */
            ProgramTradingVolume nonArbitrage
    ) {
    }

    /**
     * {@code ProgramTradingVolume}.
     */
    public record ProgramTradingVolume(
            /** 프로그램 매수 거래량 (주, 정수) */
            String buyVolume,
            /** 프로그램 매도 거래량 (주, 정수) */
            String sellVolume,
            /** 프로그램 순매수 거래량 (주, 정수). 매수 − 매도, 음수면 순매도 */
            String netBuyVolume
    ) {
    }

    /**
     * {@code ShortSellingResponse}.
     */
    public record ShortSellingResponse(
            /** 다음 페이지 조회 기준일. 다음 페이지 조회 시 `until` 쿼리 파라미터에 그대로 전달. 더 이상 데이터가 없으면 null */
            String nextUntil,
            /** 일별 공매도 기록 목록 (최신순). 데이터가 없으면 빈 배열 */
            List<ShortSellingRecord> records
    ) {
    }

    /**
     * {@code ShortSellingRecord}.
     */
    public record ShortSellingRecord(
            /** 매매 기준일 */
            String date,
            /** 해당 기록의 마지막 갱신 시각 */
            String updatedAt,
            /** 공매도 거래량 (주, 정수) */
            String shortSellingVolume,
            /** 공매도 거래대금 (KRW, 정수) */
            String shortSellingAmount,
            /** 공매도 거래량 비중 (소수 비율, 소수 다섯째 자리까지). 해당 일자 전체 거래량 대비 공매도 거래량. */
            String shortSellingVolumeRate,
            /** 공매도 거래대금 비중 (소수 비율, 소수 넷째 자리까지). 해당 일자 전체 거래대금 대비 공매도 거래대금. */
            String shortSellingAmountRate
    ) {
    }

    /**
     * {@code CreditTradesResponse}.
     */
    public record CreditTradesResponse(
            /** 다음 페이지 조회 기준일. 다음 페이지 조회 시 `until` 쿼리 파라미터에 그대로 전달. 더 이상 데이터가 없으면 null */
            String nextUntil,
            /** 일별 신용거래 기록 목록 (최신순). 데이터가 없으면 빈 배열 */
            List<CreditTradeRecord> records
    ) {
    }

    /**
     * {@code CreditTradeRecord}.
     */
    public record CreditTradeRecord(
            /** 매매 기준일 */
            String date,
            /** 해당 기록의 마지막 갱신 시각 */
            String updatedAt,
            /** 신용융자 (돈을 빌려 매수하는 신용거래). 해당 일자의 융자 데이터가 없으면 null */
            CreditTradeDetail marginLoan,
            /** 신용대주 (주식을 빌려 매도하는 개인 신용거래). 기관 간 대차거래 */
            CreditTradeDetail stockLoan
    ) {
    }

    /**
     * {@code CreditTradeDetail}.
     */
    public record CreditTradeDetail(
            /** 신규 수량 (주, 정수) */
            String newQuantity,
            /** 상환 수량 (주, 정수) */
            String returnQuantity,
            /** 잔고 수량 (주, 정수) */
            String balanceQuantity,
            /** 잔고 비율 (소수 비율). 상장주식수 대비 잔고 수량. 예: `0.0042` = 0.42% */
            String balanceRate,
            /** 공여율 (소수 비율). 매매일의 종목 전체 거래량 중 해당 신용거래 유형의 거래량 비율. 예: `0.09` = 9% */
            String tradingRate
    ) {
    }

    /**
     * {@code SecuritiesLendingResponse}.
     */
    public record SecuritiesLendingResponse(
            /** 다음 페이지 조회 기준일. 다음 페이지 조회 시 `until` 쿼리 파라미터에 그대로 전달. 더 이상 데이터가 없으면 null */
            String nextUntil,
            /** 일별 대차거래 기록 목록 (최신순). 데이터가 없으면 빈 배열 */
            List<SecuritiesLendingRecord> records
    ) {
    }

    /**
     * {@code SecuritiesLendingRecord}.
     */
    public record SecuritiesLendingRecord(
            /** 매매 기준일 */
            String date,
            /** 해당 기록의 마지막 갱신 시각 */
            String updatedAt,
            /** 대차 체결 수량 (주, 정수) */
            String executionQuantity,
            /** 대차 상환 수량 (주, 정수) */
            String repaymentQuantity,
            /** 대차 잔고 수량 (주, 정수) */
            String balanceQuantity,
            /** 대차 잔고 금액 (KRW, 정수) */
            String balanceAmount
    ) {
    }
}
