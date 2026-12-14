package io.groo.damda.securities.service.dto;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * 게이트웨이의 환율 조회 결과. <b>"못 구했다" 와 "유량 제한에 걸렸다" 를 나눈다</b> — 앞은 짧게 기억하고 다시 묻고,
 * 뒤는 오래 쉬어야 한다(다시 치면 원인을 재현한다). null 하나로는 그 차이를 실어 나를 수 없다.
 *
 * <p>나무 서비스 안에 있던 같은 구분을 증권사 무관하게 올린 것이다.
 *
 * @param rate        환율. 못 구했으면 null
 * @param rateLimited 유량 제한으로 못 구했다
 * @param validFor    증권사가 알려 준 유효 기간(토스 {@code validUntil - 지금}). 모르면 null — 캐시가 설정값을 쓴다
 */
public record FxResult(BigDecimal rate, boolean rateLimited, Duration validFor) {

    public static final FxResult MISSING = new FxResult(null, false, null);
    public static final FxResult RATE_LIMITED = new FxResult(null, true, null);

    public static FxResult of(BigDecimal rate) {
        return rate == null ? MISSING : new FxResult(rate, false, null);
    }

    public static FxResult of(BigDecimal rate, Duration validFor) {
        return rate == null ? MISSING : new FxResult(rate, false, validFor);
    }
}
