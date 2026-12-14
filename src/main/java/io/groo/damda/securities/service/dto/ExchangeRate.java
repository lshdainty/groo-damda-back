package io.groo.damda.securities.service.dto;

import java.math.BigDecimal;

/**
 * 환율 — {@code base} 1단위가 {@code quote} 로 얼마인가.
 *
 * <p>예전엔 같은 값이 세 모양으로 나갔다({@code /securities/exchange-rate} · {@code /namu/exchange-rate} ·
 * {@code /toss/exchange-rate}). 앞 둘은 이 레코드 하나로 합쳤고 칸은 더하기만 했다({@code asOf}).
 *
 * @param rate 계산에 쓰는 값이라 BigDecimal(JSON 숫자). 못 구하면 null — 호출부가 외화 평가를 접는다
 * @param asOf 서버가 상류에서 받은 시각(오프셋 ISO-8601). 못 구했으면 null
 */
public record ExchangeRate(String base, String quote, BigDecimal rate, String asOf) {
}
