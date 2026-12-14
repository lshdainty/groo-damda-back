package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossAccountApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 토스증권 L1 — 계좌 · 자산 — 계좌 목록 · 보유 주식 · 매수 가능 금액 · 판매 가능 수량 · 수수료.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossAccountApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossAccountApi {

    private static final ParameterizedTypeReference<TossEnvelope<List<TossAccountApiDto.Account>>> GET_ACCOUNTS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossAccountApiDto.HoldingsOverview>> GET_HOLDINGS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossAccountApiDto.BuyingPowerResponse>> GET_BUYING_POWER =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossAccountApiDto.SellableQuantityResponse>> GET_SELLABLE_QUANTITY =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<List<TossAccountApiDto.Commission>>> GET_COMMISSIONS =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 계좌 목록 조회 — {@code GET /api/v1/accounts} · 유량 그룹 {@code ACCOUNT}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     */
    public List<TossAccountApiDto.Account> getAccounts(Long userRowId) {
        return client.call(userRowId, TossRateLimitGroup.ACCOUNT, null,
            BrokerRequest.get("/api/v1/accounts"), GET_ACCOUNTS);
    }

    /**
     * 보유 주식 조회 — {@code GET /api/v1/holdings} · 유량 그룹 {@code ASSET}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param symbol 선택(null 이면 싣지 않는다) — 종목 심볼. KR: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 티커 (예: AAPL).
     */
    public TossAccountApiDto.HoldingsOverview getHoldings(Long userRowId, Long accountSeq, String symbol) {
        return client.call(userRowId, TossRateLimitGroup.ASSET, accountSeq,
            BrokerRequest.get("/api/v1/holdings")
                .query("symbol", symbol), GET_HOLDINGS);
    }

    /**
     * 매수 가능 금액 조회 — {@code GET /api/v1/buying-power} · 유량 그룹 {@code ORDER_INFO}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param currency 필수 — 통화 코드
     */
    public TossAccountApiDto.BuyingPowerResponse getBuyingPower(Long userRowId, Long accountSeq, String currency) {
        return client.call(userRowId, TossRateLimitGroup.ORDER_INFO, accountSeq,
            BrokerRequest.get("/api/v1/buying-power")
                .query("currency", currency), GET_BUYING_POWER);
    }

    /**
     * 판매 가능 수량 조회 — {@code GET /api/v1/sellable-quantity} · 유량 그룹 {@code ORDER_INFO}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param symbol 필수 — 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합; 예: 005930, 0101N0), US: 영문 티커 (예: AAPL). 영문 대/소문자, 숫자, '.', '-' 만 허용한다.
     */
    public TossAccountApiDto.SellableQuantityResponse getSellableQuantity(Long userRowId, Long accountSeq, String symbol) {
        return client.call(userRowId, TossRateLimitGroup.ORDER_INFO, accountSeq,
            BrokerRequest.get("/api/v1/sellable-quantity")
                .query("symbol", symbol), GET_SELLABLE_QUANTITY);
    }

    /**
     * 매매 수수료 조회 — {@code GET /api/v1/commissions} · 유량 그룹 {@code ORDER_INFO}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     */
    public List<TossAccountApiDto.Commission> getCommissions(Long userRowId, Long accountSeq) {
        return client.call(userRowId, TossRateLimitGroup.ORDER_INFO, accountSeq,
            BrokerRequest.get("/api/v1/commissions"), GET_COMMISSIONS);
    }
}
