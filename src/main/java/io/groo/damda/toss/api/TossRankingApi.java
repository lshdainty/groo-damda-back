package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossRankingApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * 토스증권 L1 — 랭킹 — 주식 랭킹 · 투자자별 순매수/순매도 랭킹.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossRankingApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossRankingApi {

    private static final ParameterizedTypeReference<TossEnvelope<TossRankingApiDto.RankingResponse>> GET_RANKINGS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossRankingApiDto.InvestorTradingRankingResponse>> GET_INVESTOR_TRADING_RANKINGS =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 주식 랭킹 조회 — {@code GET /api/v1/rankings} · 유량 그룹 {@code RANKING}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param type 필수 — 랭킹 종류. 이름에 포함된 지표가 랭킹 기준값입니다 — `*_TRADING_AMOUNT` → `tradingAmount`, `*_TRADING_VOLUME` → `tradingVolume`, `TOP_GAINERS` / `TOP_LOSERS` → `price.chang
     * @param marketCountry 필수 — 조회 시장
     * @param duration 필수 — 랭킹 산정 기간. 모든 기간은 거래일 기준입니다.
     * @param excludeInvestmentCaution 선택(null 이면 싣지 않는다) — 투자 유의 종목 제외 여부
     * @param count 선택(null 이면 싣지 않는다) — 조회 수 (최대 100). 응답 항목 수는 `count` 이하일 수 있습니다.
     */
    public TossRankingApiDto.RankingResponse getRankings(Long userRowId, String type, String marketCountry, String duration, Boolean excludeInvestmentCaution, Integer count) {
        return client.call(userRowId, TossRateLimitGroup.RANKING, null,
            BrokerRequest.get("/api/v1/rankings")
                .query("type", type)
                .query("marketCountry", marketCountry)
                .query("duration", duration)
                .query("excludeInvestmentCaution", excludeInvestmentCaution)
                .query("count", count), GET_RANKINGS);
    }

    /**
     * 투자자별 순매수·순매도 랭킹 조회 — {@code GET /api/v1/rankings/investor-trading} · 유량 그룹 {@code RANKING}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param count 선택(null 이면 싣지 않는다) — 목록별 조회 수 (최대 100). 투자자별 순매수·순매도 목록에 각각 적용되며, 응답 항목 수는 `count` 이하일 수 있습니다.
     */
    public TossRankingApiDto.InvestorTradingRankingResponse getInvestorTradingRankings(Long userRowId, Integer count) {
        return client.call(userRowId, TossRateLimitGroup.RANKING, null,
            BrokerRequest.get("/api/v1/rankings/investor-trading")
                .query("count", count), GET_INVESTOR_TRADING_RANKINGS);
    }
}
