package io.groo.damda.assistant.service.dto;

/**
 * 챗봇의 답 — 손님에게 넘기는 칸은 이 셋뿐이다(허용 목록). 챗봇이 칸을 더 주더라도 버린다.
 *
 * @param answer       판정(guard.finish)을 지난 답 글
 * @param outcome      닫힌 묶음(answered · blocked · refused · empty · limit · error · cancelled)
 * @param conversation 다음 턴에 그대로 보낼 대화 id(32자)
 */
public record ChatAnswer(String answer, String outcome, String conversation) {
}
