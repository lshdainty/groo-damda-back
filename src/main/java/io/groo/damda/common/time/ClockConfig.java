package io.groo.damda.common.time;

import io.groo.core.time.ServiceClock;
import io.groo.core.time.UserClock;
import io.groo.core.time.UserZoneProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * core 시각 유틸 빈 등록.
 *
 * <p>core 클래스에는 Spring 어노테이션이 없다(컴포넌트 스캔 범위에 {@code io.groo.core} 가
 * 들어오는지에 의존하지 않기 위해). 그래서 사용하는 쪽에서 명시 등록한다.
 */
@Configuration
public class ClockConfig {

    /**
     * 거래소 시각처럼 <b>사용자 타임존과 무관한</b> "지금" 이 필요한 곳이 쓰는 시계(나무 체결 시각 · 호가 시각).
     * 테스트가 고정 시계를 끼울 수 있게 빈으로 둔다.
     */
    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }

    /** 대기를 밖에서 끼울 수 있게 빈으로 둔다 — 테스트는 가짜 시계를 미는 구현을 넣는다({@link Sleeper}). */
    @Bean
    public Sleeper threadSleeper() {
        return Sleeper.THREAD;
    }

    /** 배치·스케줄러가 쓰는 서비스 운영 기준 타임존. */
    @Bean
    public ServiceClock serviceClock(@Value("${app.scheduler.zone:Asia/Seoul}") String zone) {
        return new ServiceClock(zone);
    }

    /** 사용자 화면의 "오늘·지금" 판단. 타임존 조회는 desk 구현({@link DeskUserZoneProvider})에 위임. */
    @Bean
    public UserClock userClock(UserZoneProvider userZoneProvider, ServiceClock serviceClock) {
        return new UserClock(userZoneProvider, serviceClock);
    }
}
