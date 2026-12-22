package io.groo.damda.assistant.service.dto;

import java.math.BigDecimal;

/**
 * 챗봇으로 나가는 요청 하나의 재료. 손님이 보낸 머리말은 여기에 오지 않는다 — 머리말은 이 값들로 <b>새로 짓는다</b>.
 *
 * <p>{@code toString} 은 값을 하나도 내지 않는다(사람 표 · 대리 표 · 키 · 본문). 레코드의 자동 toString 을 덮어쓴다.
 *
 * @param callerId  사람 표(불투명, 변하지 않음)
 * @param timezone  사용자 시계의 시간대(IANA)
 * @param language  답의 언어({@code ko} · {@code en} — 요청의 로케일에서. 손님이 보낸 같은 이름의 머리말이 아니다)
 * @param screen    손님 화면 종류({@code app} · {@code desktop} · {@code mobile_web} · {@code web}), 모르면 {@code null}
 *                  (머리말을 보내지 않는다). 요청의 User-Agent · X-Client-Layout 에서 가린 낱말 — 원문이 아니다
 * @param dataToken 대리 표(120초)
 * @param modelKey  사용자 키(풀어 둔 것)
 * @param dailyCost 하루 상한(달러)
 * @param body      다시 지은 본문(question · conversation, 또는 다시 심는 길의 question · history)
 */
public record OutgoingCall(
    String callerId,
    String timezone,
    String language,
    String screen,
    String dataToken,
    ModelKey modelKey,
    BigDecimal dailyCost,
    byte[] body
) {
    /** 같은 머리말 재료에 본문만 바꾼 것 — 챗봇이 대화를 잊었을 때 다시 심는 본문으로 한 번 더 보낼 때. */
    public OutgoingCall withBody(byte[] other) {
        return new OutgoingCall(callerId, timezone, language, screen, dataToken, modelKey, dailyCost, other);
    }

    @Override
    public String toString() {
        return "OutgoingCall[hidden]";
    }
}
