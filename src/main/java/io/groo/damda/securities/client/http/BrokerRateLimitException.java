package io.groo.damda.securities.client.http;

import io.groo.core.exception.ExternalServiceException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.type.SecuritiesBroker;

/**
 * 증권사가 <b>HTTP 429</b> 로 거절했거나, 우리 유량 조절기가 자리를 못 줘서 <b>부르지 않았다.</b>
 * (나무 {@code rsp_cd=IGW42902} · 토스 {@code rate-limit-exceeded} / {@code edge-rate-limit-exceeded})
 *
 * <h2>왜 타입을 따로 두는가</h2>
 * 429 는 다른 업스트림 실패와 <b>뜻이 반대다.</b> 502·타임아웃은 "이번 호출이 실패했다" 라
 * 다른 경로로 다시 시도하는 게 맞지만, 429 는 "<b>지금 너무 많이 부르고 있다</b>" 라
 * 다시 시도하는 것 자체가 원인을 키운다.
 *
 * <p>상태코드를 {@code ExternalServiceException} 하나로 뭉쳐 던지면 호출부가 둘을 구분할 수 없다.
 * 실제로 나무 환율 조회가 그 자리에서 깨졌다 — 1순위(해외 잔고)가 429 로 실패하자 곧바로
 * 2순위(해외 현재가)를 쳐서 <b>같은 초에 429 를 한 번 더</b> 맞았다
 * (dev 실측 2026-08-28: 두 경로가 30~40ms 간격으로 짝지어 8건).
 *
 * <h2>증권사 공통인 이유</h2>
 * 나무 전용 예외로 시작한 것을 L0 통신 틀로 올렸다. 토스도 그룹별 초당 한도가 있어
 * 같은 일이 일어나고, 호출부가 할 일(다시 치지 말 것)도 같다. 어느 증권사인지는 {@link #getBroker()} 로 본다.
 *
 * <h2>에러코드를 바꾸지 않는 이유</h2>
 * {@link DeskErrorCode#SECURITIES_API_ERROR} 를 그대로 든다. 이 타입은 <b>서버 안에서
 * 분기하려고</b> 만든 것이지 클라이언트에 새 계약을 내보내려는 게 아니다 — 코드를 바꾸면
 * 시세·캔들 응답의 HTTP 상태가 502 에서 429 로 조용히 달라지는데, 짝 레포(front·app)에
 * 동기화 장치가 없어 그 변화를 아무도 안 본다. 응답은 core 와 같고 로그 수준만 다르게 찍는다
 * ({@code BrokerRateLimitExceptionHandler}).
 *
 * <h2>상류가 거절한 것과 우리가 안 부른 것</h2>
 * 유량 조절기가 자리를 못 줘서 <b>부르지도 않은</b> 경우에도 이 타입을 낸다
 * ({@link #selfThrottled}). 호출부가 할 일이 같기 때문이다 — 둘 다 "지금은 더 부르지 마라" 다.
 * 로그에서 둘을 가르려면 {@link #isRejectedUpstream()} 을 본다.
 */
public class BrokerRateLimitException extends ExternalServiceException {

    private final SecuritiesBroker broker;
    private final boolean rejectedUpstream;

    private BrokerRateLimitException(SecuritiesBroker broker, Throwable cause) {
        super(DeskErrorCode.SECURITIES_API_ERROR, cause);
        this.broker = broker;
        this.rejectedUpstream = true;
    }

    private BrokerRateLimitException(SecuritiesBroker broker) {
        super(DeskErrorCode.SECURITIES_API_ERROR);
        this.broker = broker;
        this.rejectedUpstream = false;
    }

    /** 상류가 HTTP 429 로 거절했다. {@code cause} 는 비밀값을 가린 원본이어야 한다. */
    public static BrokerRateLimitException rejectedUpstream(SecuritiesBroker broker, Throwable cause) {
        return new BrokerRateLimitException(broker, cause);
    }

    /** 우리 유량 조절기가 대기 예산 안에 자리를 못 줘서 <b>상류를 부르지 않았다.</b> */
    public static BrokerRateLimitException selfThrottled(SecuritiesBroker broker) {
        return new BrokerRateLimitException(broker);
    }

    public SecuritiesBroker getBroker() {
        return broker;
    }

    /** true 면 상류의 429, false 면 우리가 부르지 않은 것. */
    public boolean isRejectedUpstream() {
        return rejectedUpstream;
    }
}
