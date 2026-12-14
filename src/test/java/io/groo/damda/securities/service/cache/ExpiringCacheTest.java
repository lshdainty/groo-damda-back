package io.groo.damda.securities.service.cache;

import io.groo.damda.securities.client.ratelimit.ManualClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExpiringCacheTest {

    private final ManualClock clock = new ManualClock(0);

    @Test
    @DisplayName("만료 전엔 값, 지나면 null · TTL 0 이하는 담지 않는다(캐시를 끈 것)")
    void expiresAndDisables() {
        ExpiringCache<String> sut = new ExpiringCache<>("시험", 10, clock);
        sut.put("k", "v", 1_000);
        sut.put("off", "v", 0);

        assertThat(sut.get("k")).isEqualTo("v");
        assertThat(sut.get("off")).isNull();
        clock.advance(1_000);
        assertThat(sut.get("k")).isNull();
    }

    @Test
    @DisplayName("상한 — 만료분을 먼저 걷고, 다 살아 있으면 통째로 비운다")
    void bounded() {
        ExpiringCache<String> sut = new ExpiringCache<>("시험", 2, clock);
        sut.put("a", "1", 100);
        sut.put("b", "2", 10_000);
        clock.advance(200);
        sut.put("c", "3", 10_000); // a 만 걷힌다
        assertThat(sut.size()).isEqualTo(2);
        assertThat(sut.get("b")).isEqualTo("2");

        sut.put("d", "4", 10_000); // b · c 가 다 살아 있다 — 비우고 담는다
        assertThat(sut.size()).isEqualTo(1);
        assertThat(sut.get("d")).isEqualTo("4");
    }
}
