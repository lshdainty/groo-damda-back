package io.groo.damda.toss.api.dto;

import java.util.List;

/**
 * 토스증권 Open API 원본 응답 — 내역(거래내역 · 주문 목록/상세 · 조건주문 목록/상세).
 *
 * <p><b>문서({@code openapi.json} v1.2.32)의 스키마를 이름 · 타입 그대로 옮긴 것이다.</b> 가공하지 않는다 —
 * 화면에 맞춘 모양은 L2 · L3 가 만든다. 문서가 문자열로 주는 금액 · 수량 · 비율은 문자열 그대로 둔다
 * (정밀도와 "값 없음" 을 문서 표기대로 보존). enum 성 값도 문자열이다 — 토스가 값을 늘려도 역직렬화가 깨지지 않게.
 * 레코드 이름은 문서의 스키마 이름이다(인라인 객체는 부모 이름 + 필드 이름).
 *
 * <p>손으로 고치지 말고 문서가 바뀌면 다시 옮긴다 — 필드를 빼거나 이름을 바꾸면 문서와 1:1 이 깨진다.
 */
public final class TossHistoryApiDto {

    private TossHistoryApiDto() {
    }

    /**
     * {@code PaginatedTransactionResponse} — 거래내역 페이징 응답..
     */
    public record PaginatedTransactionResponse(
            /** 거래 목록. 조건에 맞는 미결제 내역을 먼저 반환하며, 각 그룹 안에서는 정렬 기준 시각의 최신순입니다. */
            List<Transaction> transactions,
            /** 다음 페이지 커서. 다음 페이지가 없으면 null입니다. 값의 길이와 내부 구조에 의존하지 말고 그대로 전달하세요. 문서 예시의 커서는 실제 요청에 사용할 수 없는 가상 값입니다. */
            String nextCursor,
            /** 다음 페이지 존재 여부 */
            Boolean hasNext
    ) {
    }

    /**
     * {@code Transaction} — 모든 금액(`filledPrice`·`amount`·`commission`·`tax`·`netAmount`)은 `currency` 통화이며 부호(+/−)가 없습니다..
     */
    public record Transaction(
            /** 거래 유형. 요청 `transactionTypes` 와 같은 값 체계입니다. */
            String transactionType,
            /** 거래가 속한 시장. */
            String marketCountry,
            /** 이 거래의 모든 금액이 표시된 통화. `KR` 거래는 `KRW`, `US` 거래는 `USD` */
            String currency,
            /** 종목 심볼. 주식·옵션 거래에 제공하며, 주식 심볼을 확인할 수 없으면 null입니다. */
            String symbol,
            /** 거래 상품을 구분하는 값입니다. 종목과 관련된 거래(매매·입출고·배당, 채권 이자·만기·이자 세금)면 유형과 무관하게 채우고, */
            String assetClass,
            /** 국제증권식별번호 (ISO 6166). 주식·채권 거래에 채웁니다. 옵션은 ISIN 이 없고 현금 거래는 종목이 없어 null 입니다. */
            String isinCode,
            /** 수량. `BUY`·`SELL`·`SECURITIES_TRANSFER_IN`·`SECURITIES_TRANSFER_OUT` 에 제공하며 그 외는 null 입니다. */
            String quantity,
            /** 매매 단가. `BUY`·`SELL`에 제공하며 그 외는 null입니다. */
            String filledPrice,
            /** `currency` 통화 기준 거래금액. 합산 내역은 거래금액의 합계를 제공하며, 단가가 null일 수 있으므로 단가와 수량으로 재계산하지 않습니다. */
            String amount,
            /** 수수료. 입출고·환전을 포함한 모든 유형에서 해당 거래의 금액을 제공하며, 값이 없으면 `"0"`입니다. */
            String commission,
            /** 해당 거래에 기록된 세금 합계. 값이 없으면 `"0"`입니다. 미국 채권 이자 입금의 세금은 `"0"`이며, 별도로 출금되는 원화 세금은 `WITHDRAWAL` 거래로 제공합니다. 이 경우 `amount`와 `tax`에 같은 세액이 표시될 수 있으며, `amount`에서 `tax`를 다 */
            String tax,
            /** 수수료와 세금을 반영한 정산 금액입니다. 결제 완료 내역은 정산된 금액이며, 미결제 내역은 결제 전에 계산된 금액입니다. */
            String netAmount,
            /** 해당 거래의 환율 (1 USD당 KRW). `currency`가 `USD`인 결제 완료 거래에 제공하며, 값이 없으면 null입니다. 증권 입출고는 null입니다. */
            String exchangeRate,
            /** KST 기준 결제일 (YYYY-MM-DD). 모든 거래에 제공합니다. */
            String settlementDate,
            /** 결제 완료 여부. 미결제는 false이며, 예상 결제일이 오늘 또는 과거여도 미결제일 수 있습니다. */
            Boolean settled,
            /** 결제 완료 내역의 거래 처리일시(KST, +09:00). 매매는 결제 처리시각이며 주문시각이나 체결시각이 아닙니다. */
            String transactionTime,
            /** 국내 거래의 취소 여부. true이면 거래를 취소한 내역이며, 원거래는 목록에서 제외됩니다. */
            Boolean isCancellation
    ) {
    }

    /**
     * {@code PaginatedOrderResponse} — 주문 목록 페이징 응답..
     */
    public record PaginatedOrderResponse(
            /** 주문 목록 */
            List<Order> orders,
            /** 다음 페이지 커서. 다음 페이지가 없으면 null */
            String nextCursor,
            /** 다음 페이지 존재 여부 */
            Boolean hasNext
    ) {
    }

    /**
     * {@code Order}.
     */
    public record Order(
            /** 주문 식별자 */
            String orderId,
            /** 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합), US: 영문 티커 */
            String symbol,
            /** 주문 방향 */
            String side,
            /** 호가 유형. */
            String orderType,
            /** 주문 유효 조건 (Time In Force). `orderType` 과 결합되어 주문 방식이 결정됩니다 (예: `LIMIT` + `CLS` = LOC). */
            String timeInForce,
            /** 주문 상태. */
            String status,
            /** 주문 가격 (native currency). MARKET 주문 시 null */
            String price,
            /** 주문 수량 */
            String quantity,
            /** 주문 금액 (USD). 금액 기반 US 시장가 매수 주문에만 해당. 그 외 null */
            String orderAmount,
            /** 통화 코드. */
            String currency,
            /** 주문 시간 (ISO 8601, KST) */
            String orderedAt,
            /** 취소 시간 (ISO 8601, KST). 해당 없으면 null */
            String canceledAt,
            /** 체결 결과. 체결 내역이 없으면 filledQuantity=0 */
            OrderExecution execution
    ) {
    }

    /**
     * {@code OrderExecution}.
     */
    public record OrderExecution(
            /** 체결 수량 */
            String filledQuantity,
            /** 평균 체결 가격 (native currency). 부분 체결 시 체결된 건의 평균, 미체결 시 null */
            String averageFilledPrice,
            /** 총 체결 금액 (native currency) */
            String filledAmount,
            /** 총 체결 수수료 (native currency) */
            String commission,
            /** 총 체결 세금 (native currency) */
            String tax,
            /** 최종 체결 시간 (ISO 8601, KST) */
            String filledAt,
            /** 결제 예정일 (YYYY-MM-DD, KST 기준). 미결제 시 null */
            String settlementDate
    ) {
    }

    /**
     * {@code PaginatedConditionalOrderResponse}.
     */
    public record PaginatedConditionalOrderResponse(
            List<ConditionalOrderDetailResponse> conditionalOrders,
            /** 다음 페이지 커서. 마지막 페이지면 null. */
            String nextCursor,
            /** 다음 페이지 존재 여부 */
            Boolean hasNext
    ) {
    }

    /**
     * {@code ConditionalOrderDetailResponse} — 조건주문 조회 응답 (목록 항목 / 상세 공용). 모든 타입을 단일 스키마로 표현하며,.
     */
    public record ConditionalOrderDetailResponse(
            /** 조건주문 식별자. 상세 조회·수정·취소에 사용합니다. */
            String conditionalOrderId,
            /** 조건주문 타입. */
            String type,
            /** 조건주문(그룹) 상태 — 살아있는 조건(leg)의 상태를 대표로 따릅니다. */
            String status,
            /** 종목 심볼. KRX: 6자리 종목코드 (숫자 또는 영문·숫자 조합), US: 영문 티커 */
            String symbol,
            /** 시장 구분 */
            String market,
            /** 매매 수량 (주 단위, 그룹 공통). */
            String quantity,
            /** 호가유형 (그룹 공통). LIMIT(지정가)/MARKET(시장가). */
            String orderType,
            /** 조건주문 만료일 (조건주문 1건의 모든 감시 조건이 공유). 이 날짜까지 미충족 시 자동 만료됩니다. */
            String expireDate,
            /** 첫번째 감시 조건 (OTO 는 부모) */
            ConditionalOrderCondition first,
            /** 두번째 감시 조건. OCO/OTO 만 존재하며 단일(SINGLE)은 null. */
            ConditionalOrderCondition second,
            /** 조건주문 등록 시각 (KST) */
            String createdAt
    ) {
    }

    /**
     * {@code ConditionalOrderCondition}.
     */
    public record ConditionalOrderCondition(
            /** 감시 조건 세부 타입 (그룹 타입을 구성하는 단위). */
            String type,
            /** 조건(leg) 단위 상태. 최상위 조건주문 `status` 와 달리 leg 전용인 `HOLDING`·`CANCELED` 를 포함합니다. */
            String status,
            /** 매매 유형 (매수/매도). 조건 충족 시 이 유형으로 주문을 냅니다. 등록 요청의 `orderSide` 와 같은 값입니다. */
            String orderSide,
            /** 이 가격에 닿으면 트리거됩니다. */
            String triggerPrice,
            /** [PROFIT_RATE 전용] 감시 수익률. **퍼센트(%) 단위**입니다 (예: `10.5` = +10.5%). */
            String targetProfitRate,
            /** 주문 가격(지정가). 그룹 호가유형(orderType)이 LIMIT 이면 값이 있고, MARKET 이면 null. */
            String orderPrice,
            /** 조건 충족으로 생성된 주문의 ID. 일반 주문 API(`GET /orders/{orderId}` 등)에 그대로 사용할 수 있습니다. 주문 생성 전이면 null. */
            String triggeredOrderId
    ) {
    }
}
