package io.groo.damda.securities.config;

import io.groo.damda.securities.client.ratelimit.ManualClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 나무 유량 설정 — 기본값과 한도 밖 값 보정. */
class NamuRateLimitConfigTest {

    private final ManualClock clock = new ManualClock(0);

    @Test
    @DisplayName("기본값 — 초당 4건 · 대기 1.2초 · 429 뒤 2초 · 지난 값 10분")
    void defaults() {
        NamuProperties p = new NamuProperties();

        assertThat(p.getRateLimitPerSecond()).isEqualTo(4);
        assertThat(p.getRateLimitMaxWaitMs()).isEqualTo(1200);
        assertThat(p.getRateLimitBackoffMs()).isEqualTo(2000);
        // 지난 값 상한은 증권사 무관 캐시 설정으로 옮겼다.
        assertThat(new SecuritiesCacheProperties().getQuoteStaleMaxSeconds()).isEqualTo(600);
        assertThat(new NamuHttpClientConfig().namuRateLimiter(p, clock, clock).permitsPerWindow()).isEqualTo(4);
    }

    @Test
    @DisplayName("나무 한도(초당 5건)를 넘는 값은 5 로, 1 미만은 1 로 맞춘다 — 넘기면 429 를 부를 뿐이다")
    void clampsToNamuLimit() {
        NamuProperties p = new NamuProperties();

        p.setRateLimitPerSecond(10);
        assertThat(new NamuHttpClientConfig().namuRateLimiter(p, clock, clock).permitsPerWindow()).isEqualTo(5);

        p.setRateLimitPerSecond(0);
        assertThat(new NamuHttpClientConfig().namuRateLimiter(p, clock, clock).permitsPerWindow()).isEqualTo(1);
    }

    @Test
    @DisplayName("스냅샷 재시도 기본값 — 3초 간격 · 2회")
    void snapshotDefaults() {
        SecuritiesProperties p = new SecuritiesProperties();

        assertThat(p.getSnapshotRetryDelayMs()).isEqualTo(3000);
        assertThat(p.getSnapshotPriceRetries()).isEqualTo(2);
    }
}
