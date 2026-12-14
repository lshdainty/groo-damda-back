package io.groo.damda.securities.client.ratelimit;

import io.groo.damda.common.time.Sleeper;

import java.time.Clock;
import java.time.Duration;

/** 테스트용 조절기. 유량을 시험하지 않는 테스트가 한도 때문에 느려지거나 끊기지 않게 한다. */
public final class TestRateLimiters {

    private TestRateLimiters() {
    }

    /** 사실상 무제한(초당 1만 건). 벌점(429 → penalize)은 그대로 걸린다. */
    public static SlidingWindowRateLimiter unlimited() {
        return new SlidingWindowRateLimiter(10_000, Duration.ofSeconds(1), Clock.systemUTC(), Sleeper.THREAD);
    }
}
