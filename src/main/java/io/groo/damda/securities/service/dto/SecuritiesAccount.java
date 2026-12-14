package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.SecuritiesBroker;

/**
 * 증권 계좌 하나.
 *
 * @param accountId   이후 조회에 넘기는 식별자 — 토스는 {@code accountSeq} 를 문자열로, 나무는 계좌번호
 * @param accountType 증권사 원문 구분
 * @param usable      지금 연동 환경에서 조회에 쓸 수 있는가(나무 운영/모의 구분). 모르면 null
 */
@Schema(name = "SecuritiesAccount")
public record SecuritiesAccount(
        SecuritiesBroker broker,
        String accountId,
        String accountNo,
        String accountType,
        Boolean usable
) {
}
