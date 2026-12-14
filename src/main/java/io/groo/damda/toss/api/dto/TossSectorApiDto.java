package io.groo.damda.toss.api.dto;

import java.util.List;

/**
 * 토스증권 Open API 원본 응답 — 섹터(목록 · 랭킹 · 상세 · 구성 주식 · 관련 ETF).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossSectorApiDto {

    private TossSectorApiDto() {
    }

    /**
     * {@code SectorsResponse}.
     */
    public record SectorsResponse(
            /** 섹터 목록 (`depth` 오름차순, 같은 depth 안에서는 `sectorId` 오름차순) */
            List<Sector> sectors
    ) {
    }

    /**
     * {@code Sector}.
     */
    public record Sector(
            /** 섹터 식별자. 다른 섹터 API 의 경로 파라미터 `sectorId` 로 사용합니다. */
            String sectorId,
            /** 섹터명 */
            String name,
            /** 계층 깊이. 0 = 대분류, 1 = 중분류, 2 = 소분류 */
            Integer depth,
            /** 상위 섹터의 `sectorId`. 대분류(`depth` 0)는 null */
            String parentSectorId
    ) {
    }

    /**
     * {@code SectorRankingResponse}.
     */
    public record SectorRankingResponse(
            /** 섹터 랭킹 목록 (순위 오름차순, 최대 100건). 데이터가 없으면 빈 배열. */
            List<SectorRankingItem> rankings
    ) {
    }

    /**
     * {@code SectorRankingItem}.
     */
    public record SectorRankingItem(
            /** 순위. 1부터 시작 */
            Integer rank,
            /** 섹터 식별자 */
            String sectorId,
            /** 섹터명 */
            String name,
            /** `duration` 기간 등락률, 소수비율 (`0.0179` = 1.79%). `TOP_GAINERS` 의 랭킹 기준값입니다. */
            String changeRate,
            /** `duration` 누적 거래대금. `MARKET_TRADING_AMOUNT` 의 랭킹 기준값입니다. */
            String tradingAmount,
            /** 이 섹터에 속한 종목들의 시가총액 합계. 하위 섹터는 포함하지 않습니다. */
            String marketCapitalization,
            /** 통화 코드. */
            String currency
    ) {
    }

    /**
     * {@code SectorDetailResponse}.
     */
    public record SectorDetailResponse(
            /** 섹터 식별자 */
            String sectorId,
            /** 섹터명 */
            String name,
            /** 계층 깊이. 0 = 대분류, 1 = 중분류, 2 = 소분류 */
            Integer depth,
            /** 상위 섹터의 `sectorId`. 대분류(`depth` 0)는 null */
            String parentSectorId,
            /** 섹터 한 줄 요약. 등록되지 않은 섹터는 null */
            String summary,
            /** 요청한 `marketCountry` 시장 기준 기간별 등락률 */
            SectorPerformance performance
    ) {
    }

    /**
     * {@code SectorPerformance} — 요청한 `marketCountry` 시장 기준 기간별 등락률.
     */
    public record SectorPerformance(
            /** 기간별 등락률. `duration` 순서(`1d` → `1y`)로 항상 6건 */
            List<SectorChangeRate> changeRates
    ) {
    }

    /**
     * {@code SectorChangeRate}.
     */
    public record SectorChangeRate(
            /** 등락률 산정 기간. 모든 기간은 거래일 기준입니다. */
            String duration,
            /** 기간 등락률, 소수비율 (`0.0179` = 1.79%). */
            String changeRate
    ) {
    }

    /**
     * {@code SectorStocksResponse}.
     */
    public record SectorStocksResponse(
            /** 구성 주식 목록 (시가총액 내림차순). 하위 섹터의 종목을 포함합니다. 해당 시장에 구성 주식이 없으면 빈 배열. */
            List<SectorStock> stocks
    ) {
    }

    /**
     * {@code SectorStock}.
     */
    public record SectorStock(
            /** 종목 심볼. KR: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL) */
            String symbol,
            /** 종목명 */
            String name,
            /** 당일 누적 거래량 (주). 시세 데이터가 없으면 null */
            String volume,
            /** 당일 누적 거래대금. 통화는 `currency` 를 따르며 US 종목도 원화(KRW) 환산값입니다. 시세 데이터가 없으면 null */
            String tradingAmount,
            /** 시가총액 (매일 갱신). 통화는 `currency` 를 따르며 US 종목도 원화(KRW) 환산값입니다. 데이터가 없으면 null */
            String marketCapitalization,
            /** 통화 코드. */
            String currency
    ) {
    }

    /**
     * {@code SectorEtfsResponse}.
     */
    public record SectorEtfsResponse(
            /** 관련 ETF 목록 (직전 분기 시가총액이 큰 순서, 시가총액 정보가 없는 ETF 는 뒤). 해당 시장에 관련 ETF 가 없으면 빈 배열. */
            List<SectorEtf> etfs
    ) {
    }

    /**
     * {@code SectorEtf}.
     */
    public record SectorEtf(
            /** ETF 심볼. KR: 6자리 종목코드 (예: 091160), US: 영문 티커 (예: SOXX) */
            String symbol,
            /** ETF 명 */
            String name
    ) {
    }
}
