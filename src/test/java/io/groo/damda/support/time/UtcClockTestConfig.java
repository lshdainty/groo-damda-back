package io.groo.damda.support.time;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/** 슬라이스 테스트용 시계 — 운영 {@code ClockConfig} 는 사용자 시계까지 만들어 슬라이스에 다 못 들인다. */
@TestConfiguration
public class UtcClockTestConfig {

    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }
}
