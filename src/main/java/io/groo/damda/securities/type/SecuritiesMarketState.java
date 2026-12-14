package io.groo.damda.securities.type;

/**
 * 장 상태 — <b>증권사 무관 어휘</b>.
 *
 * <p>이름은 나무 어휘({@code NamuMarketCodes})와 웹 {@code NamuMarketState} 를 그대로 쓴다. 웹 · 앱이 이미 이
 * 문자열을 읽고 있어서, 새 이름을 만들면 같은 뜻의 이름이 둘이 되고 옛 앱이 모르는 값을 받는다.
 * 토스는 장 상태를 주지 않아 서버가 장 일정과 지금 시각으로 계산해 같은 어휘로 옮긴다.
 */
public enum SecuritiesMarketState {

    /** 프리마켓(국내 NXT 프리 · 미국 프리). */
    PRE,
    /** 정규장. */
    REGULAR,
    /** 애프터마켓. */
    AFTER,
    /** 미국 주간거래(한국 낮 시간). */
    DAYTIME,
    /** 단일가(동시호가) 구간. */
    SINGLE_PRICE,
    /** 일시 정지(나무 국내 {@code C}). */
    HALTED,
    /** 개장 전. */
    BEFORE_OPEN,
    /** 장 마감 · 휴장. */
    CLOSED
}
