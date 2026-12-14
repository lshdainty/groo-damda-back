package io.groo.damda.toss.api.dto;

/**
 * 토스증권 Open API 원본 응답 — 종목 정보(다건 · 전체 종목 · 매수 유의사항).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossStockApiDto {

    private TossStockApiDto() {
    }

    /**
     * {@code StockInfo}.
     */
    public record StockInfo(
            /** 종목 심볼. */
            String symbol,
            /** 종목명 (한글) */
            String name,
            /** 영문 종목명 */
            String englishName,
            /** 국제증권식별번호 (ISO 6166) */
            String isinCode,
            /** 상장 시장. warnings API의 exchange(거래소 단위)와 달리 시장 세그먼트 단위로 구분 */
            String market,
            /** 종목 유형 */
            String securityType,
            /** 보통주 여부. 우선주인 경우 false */
            Boolean isCommonShare,
            /** 상장 상태 */
            String status,
            /** 통화 코드. */
            String currency,
            /** 상장일 (YYYY-MM-DD, KST 기준). 정보 미제공 시 null */
            String listDate,
            /** 상장폐지일 (YYYY-MM-DD, KST 기준). 활성 종목은 null */
            String delistDate,
            /** 발행주식수 */
            String sharesOutstanding,
            /** 레버리지 배수. ETF/ETN에만 적용 (1.0, 2.0, -1.0 등). 일반 주식 등 해당 없는 종목은 null */
            String leverageFactor,
            /** 국내 시장 상세 정보. 국내 종목(KOSPI, KOSDAQ, KR_ETC)에만 제공되며, 해외 종목은 null */
            KrMarketDetail koreanMarketDetail
    ) {
    }

    /**
     * {@code KrMarketDetail}.
     */
    public record KrMarketDetail(
            /** 정리매매 여부 (상장폐지 절차 진행 중). */
            Boolean liquidationTrading,
            /** NXT 대체거래소 지원 여부 */
            Boolean nxtSupported,
            /** KRX 거래정지 여부 */
            Boolean krxTradingSuspended,
            /** NXT 거래정지 여부. NXT 미지원 종목(nxtSupported=false)은 null */
            Boolean nxtTradingSuspended
    ) {
    }

    /**
     * {@code ListedStock}.
     */
    public record ListedStock(
            /** 종목 심볼. */
            String symbol,
            /** 종목명 (한글) */
            String name,
            /** 종목 유형 */
            String securityType,
            /** 보통주 여부 */
            Boolean isCommonShare,
            /** ISIN 코드 */
            String isinCode
    ) {
    }

    /**
     * {@code StockWarning}.
     */
    public record StockWarning(
            /** 유의사항 유형. */
            String warningType,
            /** 거래소 코드 (KRX, NXT 등 물리적 거래소 단위). stocks API의 market(상장 시장 단위)과 추상화 수준이 다름. 거래소 무관 경고는 null */
            String exchange,
            /** 적용 시작일 (inclusive, YYYY-MM-DD, KST 기준). 시작일 미정 시 null */
            String startDate,
            /** 적용 종료일 (inclusive, YYYY-MM-DD, KST 기준). 진행 중이거나 미정 시 null */
            String endDate
    ) {
    }
}
