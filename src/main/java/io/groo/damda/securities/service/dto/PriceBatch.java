package io.groo.damda.securities.service.dto;

import java.util.List;

/**
 * 시세 묶음 하나의 결과 — 받은 시세와 <b>왜 덜 받았는지</b>.
 *
 * <p>나무 서비스 안에 있던 묶음 집계를 증권사 무관하게 올린 것이다. 깃발은 캐시 층이 "지난 값으로 메울까"
 * 와 WARN 요약 한 줄을 정하는 데 쓴다.
 *
 * @param quotes      받은 시세. 못 받은 종목은 빠진다
 * @param rateLimited 유량 제한(상류 429 · 우리 조절기)에 걸려 남은 종목을 부르지 않았다
 * @param overBudget  묶음 시간 예산을 넘겨 남은 종목을 부르지 않았다
 * @param failed      일반 실패(5xx · 파싱 실패 등)로 못 받은 종목 수
 */
public record PriceBatch(List<PriceQuote> quotes, boolean rateLimited, boolean overBudget, int failed) {

    public PriceBatch {
        quotes = quotes == null ? List.of() : List.copyOf(quotes);
    }

    public static PriceBatch of(List<PriceQuote> quotes) {
        return new PriceBatch(quotes, false, false, 0);
    }

    /** 문제가 있던 묶음인가 — 요약 로그를 남길지 정한다. */
    public boolean troubled() {
        return rateLimited || overBudget || failed > 0;
    }
}
