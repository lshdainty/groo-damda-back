package io.groo.damda.toss.api.dto;

/**
 * 토스증권 Open API 원본 응답 — 시장 정보(환율 · 국내/해외 장 운영).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossMarketInfoApiDto {

    private TossMarketInfoApiDto() {
    }

    /**
     * {@code ExchangeRateResponse}.
     */
    public record ExchangeRateResponse(
            /** 기준 통화 */
            String baseCurrency,
            /** 표시 통화 (quote currency) */
            String quoteCurrency,
            /** 매수 환율 (1 baseCurrency = ? quoteCurrency) */
            String rate,
            /** 매매기준율 (은행간 mid rate) */
            String midRate,
            /** 매매기준율(midRate) 대비 basis points. (rate - midRate) / midRate * 10000 */
            String basisPoint,
            /** 등락 구분 */
            String rateChangeType,
            /** 환율 유효 시작 시각 */
            String validFrom,
            /** 환율 유효 종료 시각 */
            String validUntil
    ) {
    }

    /**
     * {@code KrMarketCalendarResponse}.
     */
    public record KrMarketCalendarResponse(
            KrMarketDay today,
            KrMarketDay previousBusinessDay,
            KrMarketDay nextBusinessDay
    ) {
    }

    /**
     * {@code KrMarketDay}.
     */
    public record KrMarketDay(
            /** 영업일 (KST 기준) */
            String date,
            /** 거래 가능 시간 (통합 모드 (KRX+NXT) 기준). 둘 다 휴장이면 null */
            IntegratedHour integrated
    ) {
    }

    /**
     * {@code IntegratedHour} — 거래 가능 시간. 장전/장후 시간외종가 제외, 통합 모드 (KRX+NXT) 기준..
     */
    public record IntegratedHour(
            /** 프리마켓 (NXT 접속매매). NXT 프리마켓이 휴장이면 null */
            PreMarketSession preMarket,
            /** 정규장. KRX·NXT 정규장의 합집합. 둘 다 휴장이면 null */
            RegularMarketSession regularMarket,
            /** 애프터마켓. KRX·NXT 애프터마켓의 합집합. 둘 다 휴장이면 null */
            AfterMarketSession afterMarket
    ) {
    }

    /**
     * {@code PreMarketSession} — 프리마켓 세션.
     */
    public record PreMarketSession(
            /** 프리마켓 시작 */
            String startTime,
            /** 프리마켓 내 시가단일가 구간 시작 (NXT 프리마켓 접속매매 종료). 단일가 정보 결손 시 null */
            String singlePriceAuctionStartTime,
            /** 프리마켓 종료 (시가단일가 종료) */
            String endTime
    ) {
    }

    /**
     * {@code RegularMarketSession} — 정규장 세션. KRX·NXT 정규장의 합집합(가장 이른 시작 ~ 가장 늦은 종료). 종가단일가 구간을 포함.
     */
    public record RegularMarketSession(
            /** 정규장 시작. 가장 이른 KRX/NXT 정규장 시작 시각 */
            String startTime,
            /** 정규장 내 종가단일가 구간 시작 (KRX 기준). KRX 휴장이면 null */
            String singlePriceAuctionStartTime,
            /** 정규장 종료 (종가단일가 종료) */
            String endTime
    ) {
    }

    /**
     * {@code AfterMarketSession} — 애프터마켓 세션. KRX·NXT 애프터마켓의 합집합(가장 이른 시작 ~ 가장 늦은 종료).
     */
    public record AfterMarketSession(
            /** 애프터마켓 시작. 가장 이른 KRX/NXT 애프터마켓 시작 시각 */
            String startTime,
            /** 애프터마켓 내 시가단일가 구간 종료 (NXT 기준). NXT 애프터마켓이 휴장이면 null */
            String singlePriceAuctionEndTime,
            /** 애프터마켓 전체 종료. 가장 늦은 KRX/NXT 애프터마켓 종료 시각 */
            String endTime
    ) {
    }

    /**
     * {@code UsMarketCalendarResponse}.
     */
    public record UsMarketCalendarResponse(
            /** 미국 시장 영업일 정보. 4 세션(`dayMarket`, `preMarket`, `regularMarket`, `afterMarket`) 각각 nullable. */
            UsMarketDay today,
            /** 미국 시장 영업일 정보. 4 세션(`dayMarket`, `preMarket`, `regularMarket`, `afterMarket`) 각각 nullable. */
            UsMarketDay previousBusinessDay,
            /** 미국 시장 영업일 정보. 4 세션(`dayMarket`, `preMarket`, `regularMarket`, `afterMarket`) 각각 nullable. */
            UsMarketDay nextBusinessDay
    ) {
    }

    /**
     * {@code UsMarketDay} — 미국 시장 영업일 정보. 4 세션(`dayMarket`, `preMarket`, `regularMarket`, `afterMarket`) 각각 nullable..
     */
    public record UsMarketDay(
            /** 영업일 (미국 현지 기준) */
            String date,
            /** 데이마켓 세션 (토스증권). 휴장이면 null */
            UsDayMarketSession dayMarket,
            /** 프리마켓 세션. 휴장이면 null */
            UsPreMarketSession preMarket,
            /** 정규장 세션. 휴장이면 null */
            UsRegularMarketSession regularMarket,
            /** 애프터마켓 세션. 휴장이면 null */
            UsAfterMarketSession afterMarket
    ) {
    }

    /**
     * {@code UsDayMarketSession} — 데이마켓 세션 (토스증권).
     */
    public record UsDayMarketSession(
            /** 데이마켓 시작 */
            String startTime,
            /** 데이마켓 종료 */
            String endTime
    ) {
    }

    /**
     * {@code UsPreMarketSession} — 프리마켓 세션.
     */
    public record UsPreMarketSession(
            /** 프리마켓 시작 */
            String startTime,
            /** 프리마켓 종료 */
            String endTime
    ) {
    }

    /**
     * {@code UsRegularMarketSession} — 정규장 세션.
     */
    public record UsRegularMarketSession(
            /** 정규장 시작 */
            String startTime,
            /** 정규장 종료 */
            String endTime
    ) {
    }

    /**
     * {@code UsAfterMarketSession} — 애프터마켓 세션.
     */
    public record UsAfterMarketSession(
            /** 애프터마켓 시작 */
            String startTime,
            /** 애프터마켓 종료 */
            String endTime
    ) {
    }
}
