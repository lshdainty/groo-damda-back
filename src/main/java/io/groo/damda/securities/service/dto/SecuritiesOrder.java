package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.SecuritiesOrderSide;
import io.groo.damda.securities.type.SecuritiesOrderStatus;

/**
 * 주문 하나 — 조회만(주문을 내는 기능은 없다). 수치는 표시용 문자열이고 모르는 칸은 null 이다.
 *
 * @param orderId     이후 {@code /securities/orders/{orderId}} 에 그대로 넘기는 식별자. 토스는 토스 주문 ID, 나무는
 *                    서버가 만든 {@code KR-yyyyMMdd-통합주문번호} · {@code US-yyyyMMdd-주문번호} 다 — 나무 주문 조회는
 *                    주문일과 국내 · 해외를 알아야 부를 수 있어 그 둘을 식별자에 싣는다
 * @param orderedAt   주문 시각(오프셋 ISO-8601). 나무는 시각을 주지 않아 날짜({@code yyyy-MM-dd})만이다
 * @param side        방향. 모르면 null
 * @param orderType   호가 유형 — <b>증권사 원문</b>(토스 {@code LIMIT · MARKET}, 나무 {@code 지정가} …)
 * @param status      공통 상태
 * @param statusName  증권사 원문 상태(토스 {@code status} · 나무 해외 {@code orr_sts_nm}). 원문이 없으면 null
 */
@Schema(name = "SecuritiesOrder")
public record SecuritiesOrder(
        String orderId,
        String orderedAt,
        String symbol,
        String name,
        String currency,
        SecuritiesOrderSide side,
        String orderType,
        SecuritiesOrderStatus status,
        String statusName,
        String quantity,
        String price,
        String filledQuantity,
        String averageFilledPrice,
        String filledAmount,
        String commission,
        String tax,
        String filledAt,
        String canceledAt
) {
}
