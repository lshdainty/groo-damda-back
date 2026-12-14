package io.groo.damda.securities.service.dto;

import io.groo.damda.securities.type.SecuritiesOrderGroup;

import java.time.LocalDate;

/**
 * 주문 목록 한 페이지를 물을 때 넘기는 것 전부. 커서의 뜻은 증권사가 정한다 — 해석하지 않고 넘긴다.
 *
 * @param status 묶음. null 이면 둘 다
 * @param from   주문일 시작(포함). null 이면 증권사 기본
 * @param to     주문일 끝(포함). null 이면 증권사 기본
 * @param size   한 페이지 크기. 증권사가 상한을 씌운다
 */
public record OrderQuery(SecuritiesOrderGroup status, LocalDate from, LocalDate to, String cursor, int size) {
}
