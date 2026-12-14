package io.groo.damda.securities.client.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * 연속조회 반복 도우미(L0) — "다음 쪽 표" 를 따라가며 모은다.
 *
 * <p>증권사마다 표의 모양이 다르다.
 * <ul>
 *   <li>나무: 응답 <b>헤더</b> {@code cts} · {@code cts_flag}(Y=다음 쪽) → 다음 요청 헤더에 그대로.</li>
 *   <li>토스 커서형(거래내역 · 주문 · 조건주문): 본문 {@code nextCursor} + {@code hasNext} → 쿼리 {@code cursor}.</li>
 *   <li>토스 시각형(캔들 · 지표 캔들): 본문 {@code nextBefore} → 쿼리 {@code before}.</li>
 *   <li>토스 날짜형(매매 동향 5종 · 지수 투자자): 본문 {@code nextUntil} → 쿼리 {@code until}.</li>
 * </ul>
 * 표를 꺼내 다음 요청에 싣는 일은 호출부(L1 메서드)가 하고, 여기서는 <b>언제 멈출지</b>만 정한다 —
 * 그 규칙이 증권사마다 달라지면 한쪽만 무한 루프가 된다.
 *
 * <h2>멈추는 규칙</h2>
 * <ol>
 *   <li>다음 표가 없으면(null) 끝 — 잘림 아님.</li>
 *   <li>다음 표가 직전 표와 같으면 끝 — 상류가 같은 표를 되돌려주면 무한히 같은 쪽을 받는다(나무 문서의 규칙).</li>
 *   <li>최대 쪽 수에 닿으면 멈추고 <b>잘렸다고</b> 알린다 — 첫 쪽만 읽고 합계가 조용히 덜 세는 일을 드러낸다.</li>
 *   <li>둘째 쪽부터 유량 제한({@link BrokerRateLimitException})을 맞으면 모은 데까지 내고 잘렸다고 알린다.
 *       첫 쪽에서 맞으면 그대로 던진다(보여 줄 게 없다).</li>
 * </ol>
 * 쪽 사이에 잠을 두지 않는다 — 간격은 L0 의 유량 조절기가 다른 호출과 합쳐 맞춘다.
 */
public final class ContinuationPager {

    private static final Logger log = LoggerFactory.getLogger(ContinuationPager.class);

    private ContinuationPager() {
    }

    /**
     * 한 쪽 — 이번 쪽의 줄과 다음 쪽 표(없으면 null).
     *
     * @param <T> 줄 타입
     * @param <C> 다음 쪽 표 타입(토스는 문자열, 나무는 {@code cts} · {@code cts_flag} 묶음)
     */
    public record Page<T, C>(List<T> items, C next) {
        public Page {
            items = items == null ? List.of() : items;
        }
    }

    /**
     * 모은 결과.
     *
     * @param items     모든 쪽의 줄(순서 그대로)
     * @param pages     읽은 쪽 수
     * @param truncated 끝까지 못 읽었는지(최대 쪽 수 · 중간 유량 제한)
     */
    public record Collected<T>(List<T> items, int pages, boolean truncated) {
    }

    /**
     * 첫 쪽(표 null)부터 다음 표를 따라가며 모은다.
     *
     * @param fetch    표 → 한 쪽. 첫 호출의 표는 null
     * @param maxPages 최대 쪽 수(1 미만이면 1)
     */
    public static <T, C> Collected<T> collect(Function<C, Page<T, C>> fetch, int maxPages) {
        int max = Math.max(1, maxPages);
        List<T> all = new ArrayList<>();
        C token = null;
        for (int page = 1; ; page++) {
            Page<T, C> res;
            try {
                res = fetch.apply(token);
            } catch (BrokerRateLimitException e) {
                if (page == 1) {
                    throw e;
                }
                log.warn("연속조회 {}쪽에서 유량 제한 - 모은 {}쪽까지 내고 잘림 표시", page, page - 1);
                return new Collected<>(all, page - 1, true);
            }
            all.addAll(res.items());
            C next = res.next();
            if (next == null || Objects.equals(next, token)) {
                return new Collected<>(all, page, false);
            }
            if (page >= max) {
                log.warn("연속조회가 최대 {}쪽에서 끊긴다 - 뒤쪽은 읽지 않았다", max);
                return new Collected<>(all, page, true);
            }
            token = next;
        }
    }

    /** 문자열 표 정리 — 비었으면 null(= 마지막 쪽). 토스 {@code nextBefore} · {@code nextUntil} 용. */
    public static String nextToken(String raw) {
        return raw == null || raw.isBlank() ? null : raw;
    }

    /** 토스 커서형 — {@code hasNext} 가 true 이고 {@code nextCursor} 가 있을 때만 다음 쪽. */
    public static String nextCursor(String nextCursor, Boolean hasNext) {
        return Boolean.TRUE.equals(hasNext) ? nextToken(nextCursor) : null;
    }
}
