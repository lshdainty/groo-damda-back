package io.groo.damda.securities.client.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * 연속조회 반복 도우미(L0) — "다음 쪽 표" 를 따라가며 모은다.
 *
 * <p>증권사마다 표의 모양이 다르다.
 * <ul>
 *   <li>나무: 응답 <b>헤더</b> {@code cts} · {@code cts_flag}(Y=다음 쪽) → 다음 요청 헤더에 그대로. 헤더 없이
 *       <b>응답코드로만</b> "다음 쪽이 있다" 고 알리는 API 도 있다({@link #NAMU_CONTINUATION_CODES} · {@link #namuPage}).</li>
 *   <li>토스 커서형(거래내역 · 주문 · 조건주문): 본문 {@code nextCursor} + {@code hasNext} → 쿼리 {@code cursor}.</li>
 *   <li>토스 시각형(캔들 · 지표 캔들): 본문 {@code nextBefore} → 쿼리 {@code before}.</li>
 *   <li>토스 날짜형(매매 동향 5종 · 지수 투자자): 본문 {@code nextUntil} → 쿼리 {@code until}.</li>
 * </ul>
 * 표를 꺼내 다음 요청에 싣는 일은 호출부(L1 메서드)가 하고, 여기서는 <b>언제 멈출지</b>만 정한다 —
 * 그 규칙이 증권사마다 달라지면 한쪽만 무한 루프가 된다.
 *
 * <h2>멈추는 규칙</h2>
 * <ol>
 *   <li>다음 표가 없으면(null) 끝 — 잘림 아님. 단 그 쪽이 "다음 쪽이 있는데 따라갈 표가 없다"
 *       ({@link Page#moreUnreachable()} — 나무의 응답코드 연속조회)면 <b>잘렸다고</b> 알린다.</li>
 *   <li>다음 표가 직전 표와 같으면 끝 — 상류가 같은 표를 되돌려주면 무한히 같은 쪽을 받는다(나무 문서의 규칙).</li>
 *   <li>최대 쪽 수에 닿으면 멈추고 <b>잘렸다고</b> 알린다 — 첫 쪽만 읽고 합계가 조용히 덜 세는 일을 드러낸다.</li>
 *   <li>둘째 쪽부터 유량 제한({@link BrokerRateLimitException})을 맞으면 모은 데까지 내고 잘렸다고 알린다.
 *       첫 쪽에서 맞으면 그대로 던진다(보여 줄 게 없다).</li>
 * </ol>
 * 쪽 사이에 잠을 두지 않는다 — 간격은 L0 의 유량 조절기가 다른 호출과 합쳐 맞춘다.
 */
public final class ContinuationPager {

    private static final Logger log = LoggerFactory.getLogger(ContinuationPager.class);

    /**
     * 나무 — 헤더({@code cts}) 없이 <b>응답코드로만</b> "다음 쪽이 있다" 고 알리는 코드
     * (문서 llms.txt 「연속조회」: {@code 00165} · {@code 00218} · {@code XA109}(모의투자)).
     *
     * <p>성공 코드와 헷갈리면 안 된다 — 숫자만 가깝다. 블록이 함께 오면 그 쪽은 성공이지만 "뒤가 더 있다" 는 뜻이고,
     * 따라갈 표가 없으니 <b>잘렸다고</b> 알린다. 이 판정이 서비스마다 흩어져 있으면 한쪽만 조용히 덜 센다 —
     * 그래서 여기 한 곳에 둔다.
     */
    public static final Set<String> NAMU_CONTINUATION_CODES = Set.of("00165", "00218", "XA109");

    private ContinuationPager() {
    }

    /**
     * 한 쪽 — 이번 쪽의 줄과 다음 쪽 표(없으면 null).
     *
     * @param <T>             줄 타입
     * @param <C>             다음 쪽 표 타입(토스는 문자열, 나무는 {@code cts} · {@code cts_flag} 묶음)
     * @param moreUnreachable 다음 쪽이 있다는 신호는 왔는데 따라갈 표가 없다(나무 응답코드 연속조회) — 잘림으로 센다
     */
    public record Page<T, C>(List<T> items, C next, boolean moreUnreachable) {
        public Page {
            items = items == null ? List.of() : items;
        }

        public Page(List<T> items, C next) {
            this(items, next, false);
        }
    }

    /**
     * 나무 한 쪽 — 헤더 표({@code next})가 있으면 따라가고, 없는데 응답코드가 {@link #NAMU_CONTINUATION_CODES} 면
     * "따라갈 수 없는 다음 쪽" 으로 표시한다({@link #collect} 가 잘림으로 센다).
     *
     * @param responseCode 응답코드({@code rsp_cd}, 없으면 {@code message.msg_code})
     */
    public static <T, C> Page<T, C> namuPage(List<T> items, C next, String responseCode) {
        return new Page<>(items, next, next == null && isNamuContinuationCode(responseCode));
    }

    /** 응답코드가 나무의 "코드로만 알리는 연속조회" 인지. 앞뒤 공백은 무시한다. */
    public static boolean isNamuContinuationCode(String responseCode) {
        return responseCode != null && NAMU_CONTINUATION_CODES.contains(responseCode.trim());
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
            if (next == null && res.moreUnreachable()) {
                log.warn("연속조회가 응답코드로만 다음 쪽을 알려 {}쪽까지만 읽는다 - 잘림 표시", page);
                return new Collected<>(all, page, true);
            }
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
