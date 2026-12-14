package io.groo.damda.common.time;

/**
 * "잠깐 기다린다" 를 밖에서 끼울 수 있게 한 것.
 *
 * <p>유량 조절기의 자리 대기와 16시 스냅샷의 재시도 간격이 쓴다. {@code Thread.sleep} 을 코드에
 * 박아 두면 테스트가 진짜로 몇 초씩 자거나, 대기를 아예 검증하지 못한다 — 테스트는 가짜 시계를
 * 앞으로 미는 구현을 끼워 "얼마나 기다렸나" 와 "어디서 기다렸나(트랜잭션 밖인가)" 를 본다.
 */
@FunctionalInterface
public interface Sleeper {

    /** 운영 구현 — 현재 스레드를 재운다. */
    Sleeper THREAD = Thread::sleep;

    void sleep(long millis) throws InterruptedException;
}
