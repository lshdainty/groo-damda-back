package io.groo.damda.assistant.service.dto;

import java.util.List;

/**
 * 챗봇의 답 — 손님에게 넘기는 칸은 이 넷뿐이다(허용 목록). 챗봇이 칸을 더 주더라도 버린다.
 *
 * @param answer       판정(guard.finish)을 지난 답 글
 * @param outcome      닫힌 묶음(answered · blocked · refused · empty · limit · error · cancelled)
 * @param conversation 다음 턴에 그대로 보낼 대화 id(32자)
 * @param sources      근거 목록(13-④-b) — 언제나 목록(없으면 빈 목록). 백엔드가 모양을 다시 본 것
 */
public record ChatAnswer(String answer, String outcome, String conversation, List<ChatSource> sources) {
    public ChatAnswer {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}
