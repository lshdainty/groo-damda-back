package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.SecuritiesTransactionKind;

/**
 * 거래내역 한 줄. 수치는 표시용 문자열.
 *
 * @param kindName 증권사 원문 이름 — {@code kind} 매핑이 실측 전이라 원문을 같이 둔다
 */
@Schema(name = "SecuritiesTransaction")
public record SecuritiesTransaction(
        String tradeDate,
        String settlementDate,
        SecuritiesTransactionKind kind,
        String kindName,
        String symbol,
        String name,
        String currency,
        String quantity,
        String price,
        String amount,
        String commission,
        String tax,
        String netAmount,
        String exchangeRate,
        Boolean settled
) {
}
