package io.groo.damda.toss.client;

import io.groo.damda.common.time.Sleeper;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;

import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;

/**
 * 토스 유량 조절기 묶음 — 그룹({@link TossRateLimitGroup})마다 조절기 하나.
 *
 * <p>조절기 하나는 창 하나에 한 가지 건수만 센다. 토스는 그룹마다 한도가 달라 그룹 수만큼 둔다. 사용자는
 * 각 조절기 안에서 키({@code RateLimitKey} 의 userRowId · group)로 갈린다 — 한 사용자가 한 그룹을 다 써도
 * 다른 사용자 · 다른 그룹은 그대로 부른다.
 */
public class TossRateLimiters {

    private final Map<TossRateLimitGroup, SlidingWindowRateLimiter> byGroup = new EnumMap<>(TossRateLimitGroup.class);

    public TossRateLimiters(Clock clock, Sleeper sleeper) {
        for (TossRateLimitGroup group : TossRateLimitGroup.values()) {
            byGroup.put(group, new SlidingWindowRateLimiter(group.permits(), group.window(), clock, sleeper));
        }
    }

    public SlidingWindowRateLimiter of(TossRateLimitGroup group) {
        return byGroup.get(group);
    }
}
