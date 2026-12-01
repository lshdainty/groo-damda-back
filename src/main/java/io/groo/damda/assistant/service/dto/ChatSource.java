package io.groo.damda.assistant.service.dto;

/**
 * 답 글의 근거 한 줄(13-④-b) — 답 글의 {@code [n]} 이 가리키는 조각의 번호 · 제목 · 출처 이름. 칸은 이 셋뿐이다.
 * 챗봇이 준 값을 {@link io.groo.damda.assistant.client.AgentContract#sourcesOf} 로 다시 본 것만 이 모양이 된다.
 *
 * @param n     답 글의 번호(1 ~ 99)
 * @param title 그 조각의 제목(1 ~ 80자 — 수집한 글에서 온 글자, 챗봇의 막는 층을 지난 것)
 * @param from  그 조각의 출처 이름(0 ~ 40자)
 */
public record ChatSource(int n, String title, String from) {
}
