package io.groo.damda.securities.service.dto;

import java.time.Clock;
import java.time.Duration;

/**
 * 시세 묶음의 시간 예산 끝. 직렬 호출이라 종목이 많고 상류가 느리면 요청 하나가 톰캣 스레드를 분 단위로 문다 —
 * 예산을 넘기면 거기까지 받은 것만 낸다. 유량 조절기의 자리 대기도 남은 예산 안에서만 한다.
 *
 * @param atMillis 끝 시각(epoch ms)
 */
public record Deadline(long atMillis) {

    public static Deadline after(Clock clock, long budgetMillis) {
        return new Deadline(clock.millis() + Math.max(0, budgetMillis));
    }

    public boolean passed(Clock clock) {
        return clock.millis() >= atMillis;
    }

    /** 남은 시간. 지났으면 0. */
    public Duration remaining(Clock clock) {
        return Duration.ofMillis(Math.max(0, atMillis - clock.millis()));
    }
}
