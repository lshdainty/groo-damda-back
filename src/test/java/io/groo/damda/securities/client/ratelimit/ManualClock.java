package io.groo.damda.securities.client.ratelimit;

import io.groo.damda.common.time.Sleeper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 손으로 미는 시계 + 그 시계를 미는 잠. 유량 조절기 · 시세 캐시 테스트가 진짜로 자지 않고 시간이 흐른 것을 본다.
 *
 * <p>{@link #sleep} 은 자지 않고 시계를 그만큼 민다 — 조절기가 "몇 ms 기다렸나" 가 {@link #slept()} 에 남는다.
 */
public final class ManualClock extends Clock implements Sleeper {

    private final AtomicLong millis;
    private final List<Long> slept = Collections.synchronizedList(new ArrayList<>());

    public ManualClock(long startMillis) {
        this.millis = new AtomicLong(startMillis);
    }

    public void advance(long deltaMillis) {
        millis.addAndGet(deltaMillis);
    }

    @Override
    public void sleep(long ms) {
        slept.add(ms);
        millis.addAndGet(ms);
    }

    /** 지금까지 잔 시간들(호출 순). */
    public List<Long> slept() {
        return List.copyOf(slept);
    }

    @Override
    public long millis() {
        return millis.get();
    }

    @Override
    public Instant instant() {
        return Instant.ofEpochMilli(millis.get());
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }
}
