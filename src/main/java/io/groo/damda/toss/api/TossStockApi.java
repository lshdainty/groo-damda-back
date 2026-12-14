package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossStockApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 토스증권 L1 — 종목 정보 — 다건 기본 정보 · 마켓별 전체 종목 · 매수 유의사항.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossStockApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossStockApi {

    private static final ParameterizedTypeReference<TossEnvelope<List<TossStockApiDto.StockInfo>>> GET_STOCKS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<List<TossStockApiDto.ListedStock>>> LIST_STOCKS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<List<TossStockApiDto.StockWarning>>> GET_STOCK_WARNINGS =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 종목 기본 정보 조회 — {@code GET /api/v1/stocks} · 유량 그룹 {@code STOCK}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbols 필수 — 종목 심볼. 콤마로 구분하여 최대 200건. 예: 005930 또는 005930,AAPL. 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     */
    public List<TossStockApiDto.StockInfo> getStocks(Long userRowId, String symbols) {
        return client.call(userRowId, TossRateLimitGroup.STOCK, null,
            BrokerRequest.get("/api/v1/stocks")
                .query("symbols", symbols), GET_STOCKS);
    }

    /**
     * 마켓별 전체 종목 조회 — {@code GET /api/v1/stocks/all} · 유량 그룹 {@code STOCK_ALL}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param market 필수 — 조회할 마켓(거래소)
     * @param status 선택(null 이면 싣지 않는다) — 종목 상태 필터 (미지정 시 ACTIVE)
     * @param securityType 선택(null 이면 싣지 않는다) — 종목 유형 필터 (미지정 시 전체 유형)
     * @param commonShare 선택(null 이면 싣지 않는다) — 보통주 여부 필터 (true=보통주만, false=우선주만, 미지정 시 전체)
     */
    public List<TossStockApiDto.ListedStock> listStocks(Long userRowId, String market, String status, String securityType, Boolean commonShare) {
        return client.call(userRowId, TossRateLimitGroup.STOCK_ALL, null,
            BrokerRequest.get("/api/v1/stocks/all")
                .query("market", market)
                .query("status", status)
                .query("securityType", securityType)
                .query("commonShare", commonShare), LIST_STOCKS);
    }

    /**
     * 매수 유의사항 조회 — {@code GET /api/v1/stocks/{symbol}/warnings} · 유량 그룹 {@code STOCK}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param symbol 필수 — 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL). 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     */
    public List<TossStockApiDto.StockWarning> getStockWarnings(Long userRowId, String symbol) {
        return client.call(userRowId, TossRateLimitGroup.STOCK, null,
            BrokerRequest.get("/api/v1/stocks/{symbol}/warnings")
                .pathVar("symbol", symbol), GET_STOCK_WARNINGS);
    }
}
