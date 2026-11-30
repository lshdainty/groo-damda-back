package io.groo.damda.assistant.type;

/**
 * 챗봇 기능을 누구에게 여는지(담다 챗봇 13-②, 사용자 결정 13 — "게이트만 만들고 대상은 설정값").
 *
 * <p>기본은 가장 닫힌 {@link #NONE} 이다. 대상은 사용자가 나중에 정한다 — dev 에서는 {@code ALL} 로 켜서 본다.
 */
public enum AssistantAudience {
    /** 아무에게도 열지 않는다(기본). */
    NONE,
    /** 활성 구독의 기능권한 {@code ASSISTANT} 를 가진 사람만 — 증권 기능(SECURITIES)과 같은 구독 게이트를 탄다. */
    ENTITLED,
    /** 로그인한 사람 모두. */
    ALL
}
