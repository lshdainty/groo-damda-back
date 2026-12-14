package io.groo.damda.toss.client;

import java.time.Duration;

/**
 * 토스 유량 그룹 — 문서(overview "Rate Limits") 의 <b>클라이언트 × API 그룹</b> 초당 한도.
 *
 * <p>토스는 나무(전 API 합산)와 달리 API 묶음마다 한도를 따로 센다. 그래서 같은 사용자라도 시세(15)와
 * 계좌 목록(1)은 서로를 막지 않고, 대신 계좌 목록을 1초에 두 번 부르면 시세가 비어 있어도 429 다.
 * API 가 어느 그룹인지는 문서의 각 API description 끝 "Rate Limits Group" 표기를 따른다(L1 메서드가 하나씩 든다).
 *
 * <h2>한 칸 여유</h2>
 * 문서 한도에 딱 맞추면 우리 창과 토스 버킷의 시각이 조금만 어긋나도 마지막 한 건이 429 를 맞는다
 * (나무 · 공식 SDK 와 같은 이유). 그래서 {@link #permits()} 는 한도 − 1 이다.
 * <ul>
 *   <li>한도가 1 인 그룹(ACCOUNT · STOCK_ALL)은 뺄 칸이 없어 1 건을 두되 창을 1.2초로 늘린다 — 창 하나에
 *       공식 권고 간격(0.2초)을 더한 여유다(나무 대기 상한과 같은 근거).</li>
 *   <li>ORDER_INFO 는 평시 6 · 09:00~09:10 KST 3 이다. 시각마다 한도를 바꾸지 않고 낮은 쪽(3)에서 한 칸을 뺀
 *       2 로 둔다 — 매수 가능 금액 · 수수료 · 판매 가능 수량은 화면당 한두 번이라 평시에 깎여도 티가 안 나고,
 *       장 시작 10분에 429 를 맞는 쪽이 더 아프다.</li>
 * </ul>
 *
 * <p>문서 표에는 있지만 우리가 부르지 않는 그룹(AUTH · ORDER · CONDITIONAL_ORDER · MARKET_INDICATOR_PRICE)은 두지
 * 않는다. 토큰 발급(AUTH)은 조절기를 지나지 않는다(이유는 {@link TossHttpClient}). MARKET_INDICATOR_PRICE 는
 * v1.2.32 문서에서 그 그룹을 단 API 가 없다(지표 현재가도 MARKET_INDICATOR).
 */
public enum TossRateLimitGroup {

    ACCOUNT(1),
    ASSET(5),
    TRANSACTION(5),
    STOCK(5),
    STOCK_ALL(1),
    STOCK_TRADING_TREND(10),
    MARKET_INFO(3),
    MARKET_DATA(15),
    MARKET_DATA_CHART(20),
    RANKING(5),
    MARKET_INDICATOR(10),
    MARKET_INDICATOR_CHART(5),
    SECTOR(5),
    SECTOR_RANKING(5),
    ORDER_HISTORY(5),
    /** 평시 6, 09:00~09:10 KST 3 — 낮은 쪽을 문서 한도로 둔다. */
    ORDER_INFO(3),
    CONDITIONAL_ORDER_HISTORY(10);

    /** 한도가 1 인 그룹의 창 — 1초 + 권고 간격 0.2초. */
    static final Duration SINGLE_PERMIT_WINDOW = Duration.ofMillis(1200);

    private final int documentedPerSecond;

    TossRateLimitGroup(int documentedPerSecond) {
        this.documentedPerSecond = documentedPerSecond;
    }

    /** 문서의 초당 한도(ORDER_INFO 는 피크 시간 한도). */
    public int documentedPerSecond() {
        return documentedPerSecond;
    }

    /** 우리가 창 하나에 내줄 건수 — 한 칸 여유. */
    public int permits() {
        return Math.max(1, documentedPerSecond - 1);
    }

    /** 창 길이 — 한도가 1 이면 늘린다. */
    public Duration window() {
        return documentedPerSecond > 1 ? Duration.ofSeconds(1) : SINGLE_PERMIT_WINDOW;
    }
}
