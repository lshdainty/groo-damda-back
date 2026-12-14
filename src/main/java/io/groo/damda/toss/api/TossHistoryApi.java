package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossHistoryApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 토스증권 L1 — 내역 — 거래내역 · 주문 목록/상세 · 조건주문 목록/상세 (조회만, {@code cursor} 커서형 연속조회).
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossHistoryApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossHistoryApi {

    private static final ParameterizedTypeReference<TossEnvelope<TossHistoryApiDto.PaginatedTransactionResponse>> GET_TRANSACTIONS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossHistoryApiDto.PaginatedOrderResponse>> GET_ORDERS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossHistoryApiDto.Order>> GET_ORDER =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossHistoryApiDto.PaginatedConditionalOrderResponse>> GET_CONDITIONAL_ORDERS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossHistoryApiDto.ConditionalOrderDetailResponse>> GET_CONDITIONAL_ORDER =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 거래내역 조회 — {@code GET /api/v1/transactions} · 유량 그룹 {@code TRANSACTION}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param transactionTypes 선택(null 이면 싣지 않는다) — 거래 유형 필터. 콤마(`,`)로 구분해 여러 값을 넣을 수 있으며 OR 조건입니다.
     * @param from 선택(null 이면 싣지 않는다) — 조회 시작일 (inclusive, KST 기준). 결제일(`settlementDate`) 기준. 미지정 시 하한 없음.
     * @param to 선택(null 이면 싣지 않는다) — 조회 종료일 (inclusive, KST 기준). 결제일(`settlementDate`) 기준. 미결제는 예상 결제일로 조회합니다. 미래 날짜도 허용합니다.
     * @param cursor 선택(null 이면 싣지 않는다) — 페이지네이션 커서. 직전 응답의 `nextCursor` 값을 그대로 넣습니다. 미지정 시 첫 페이지.
     * @param limit 선택(null 이면 싣지 않는다) — 페이지 최대 크기 (기본 20, 최대 100). 범위 밖이면 400 (`invalid-request`). 반환 건수가 limit보다 적어도 다음 페이지가 있을 수 있으므로 hasNext를 확인하세요.
     */
    public TossHistoryApiDto.PaginatedTransactionResponse getTransactions(Long userRowId, Long accountSeq, List<String> transactionTypes, String from, String to, String cursor, Integer limit) {
        return client.call(userRowId, TossRateLimitGroup.TRANSACTION, accountSeq,
            BrokerRequest.get("/api/v1/transactions")
                .query("transactionTypes", joinComma(transactionTypes))
                .query("from", from)
                .query("to", to)
                .query("cursor", cursor)
                .query("limit", limit), GET_TRANSACTIONS);
    }

    /**
     * 주문 목록 조회 — {@code GET /api/v1/orders} · 유량 그룹 {@code ORDER_HISTORY}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param status 필수 — 주문 라이프사이클 그룹 필터. 이 값은 각 주문의 세부 상태(`orders[].status`)를 **그룹화한 라벨**이며, `orders[].status` 와 값 체계가 다릅니다.
     * @param symbol 선택(null 이면 싣지 않는다) — 종목 심볼. 지정 시 해당 종목의 주문만 조회.
     * @param from 선택(null 이면 싣지 않는다) — 조회 시작일 (inclusive, KST 기준). 주문 생성 시간(`orderedAt`) 기준. 미지정 시 전체 기간.
     * @param to 선택(null 이면 싣지 않는다) — 조회 종료일 (inclusive, KST 기준). 주문 생성 시간(`orderedAt`) 기준. 미지정 시 전체 기간.
     * @param cursor 선택(null 이면 싣지 않는다) — 페이지네이션 커서. `OPEN` 에서는 무시됩니다. `CLOSED` 에서는 다음 페이지 조회에 사용됩니다.
     * @param limit 선택(null 이면 싣지 않는다) — 페이지 크기. `OPEN` 에서는 무시됩니다 (전량 반환). `CLOSED` 에서는 적용됩니다 (기본 20, 최대 100).
     */
    public TossHistoryApiDto.PaginatedOrderResponse getOrders(Long userRowId, Long accountSeq, String status, String symbol, String from, String to, String cursor, Integer limit) {
        return client.call(userRowId, TossRateLimitGroup.ORDER_HISTORY, accountSeq,
            BrokerRequest.get("/api/v1/orders")
                .query("status", status)
                .query("symbol", symbol)
                .query("from", from)
                .query("to", to)
                .query("cursor", cursor)
                .query("limit", limit), GET_ORDERS);
    }

    /**
     * 주문 상세 조회 — {@code GET /api/v1/orders/{orderId}} · 유량 그룹 {@code ORDER_HISTORY}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param orderId 필수 — 주문 식별자.
     */
    public TossHistoryApiDto.Order getOrder(Long userRowId, Long accountSeq, String orderId) {
        return client.call(userRowId, TossRateLimitGroup.ORDER_HISTORY, accountSeq,
            BrokerRequest.get("/api/v1/orders/{orderId}")
                .pathVar("orderId", orderId), GET_ORDER);
    }

    /**
     * 조건주문 목록 조회 — {@code GET /api/v1/conditional-orders} · 유량 그룹 {@code CONDITIONAL_ORDER_HISTORY}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param status 필수 — 조건주문 라이프사이클 그룹 필터.
     * @param symbol 선택(null 이면 싣지 않는다) — 종목 심볼 필터 (선택). `OPEN`/`CLOSED` 모두에서 사용할 수 있습니다.
     * @param cursor 선택(null 이면 싣지 않는다) — 이전 응답의 `nextCursor` 값. 미지정 시 첫 페이지.
     * @param limit 선택(null 이면 싣지 않는다) — 페이지 크기 (기본 20, 최대 100)
     */
    public TossHistoryApiDto.PaginatedConditionalOrderResponse getConditionalOrders(Long userRowId, Long accountSeq, String status, String symbol, String cursor, Integer limit) {
        return client.call(userRowId, TossRateLimitGroup.CONDITIONAL_ORDER_HISTORY, accountSeq,
            BrokerRequest.get("/api/v1/conditional-orders")
                .query("status", status)
                .query("symbol", symbol)
                .query("cursor", cursor)
                .query("limit", limit), GET_CONDITIONAL_ORDERS);
    }

    /**
     * 조건주문 상세 조회 — {@code GET /api/v1/conditional-orders/{conditionalOrderId}} · 유량 그룹 {@code CONDITIONAL_ORDER_HISTORY}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param accountSeq {@code X-Tossinvest-Account} — 계좌 목록의 accountSeq
     * @param conditionalOrderId 필수 — 조건주문 식별자 (등록/목록 응답의 `conditionalOrderId`)
     */
    public TossHistoryApiDto.ConditionalOrderDetailResponse getConditionalOrder(Long userRowId, Long accountSeq, String conditionalOrderId) {
        return client.call(userRowId, TossRateLimitGroup.CONDITIONAL_ORDER_HISTORY, accountSeq,
            BrokerRequest.get("/api/v1/conditional-orders/{conditionalOrderId}")
                .pathVar("conditionalOrderId", conditionalOrderId), GET_CONDITIONAL_ORDER);
    }

    /** 배열 쿼리(style=form, explode=false) — 쉼표로 이은 한 값. 비었으면 싣지 않는다. */
    private static String joinComma(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join(",", values);
    }
}
