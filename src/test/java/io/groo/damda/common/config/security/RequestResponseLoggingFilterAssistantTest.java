package io.groo.damda.common.config.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 담다 챗봇(13-②)의 문은 요청 · 응답 본문 로그에서 경로째 빠진다 — 질문 · 답 · 대화 id · 사용자 키가 Loki 로 가지 않게.
 * 원문 경로뿐 아니라 한 글자만 인코딩하거나 {@code ;} · {@code //} 를 끼운 요청(같은 컨트롤러에 닿는다)도 빠진다.
 */
class RequestResponseLoggingFilterAssistantTest {

    private final RequestResponseLoggingFilter sut = new RequestResponseLoggingFilter();

    private static MockHttpServletRequest request(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRequestURI(uri);
        return request;
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/assistant/chat", "/api/v1/assistant/chat/stream",
        // 대화 이력(13-④-h) — 질문 · 답 글이 응답 본문에 실린다
        "/api/v1/assistant/conversations", "/api/v1/assistant/conversations/zzzzzzzzzzzzzzzzzzzzzzzz",
        "/api/v1/%61ssistant/conversations",
        "/api/v1/users/me/assistant", "/api/v1/users/me/assistant/key", "/api/v1/users/me/assistant/settings",
        "/api/v1/%61ssistant/chat", "/api/v1/assistant/chat;x", "//api/v1/assistant/chat",
        "/api/v1/users/me/%61ssistant/key", "/api/v1/users//me/assistant/key"})
    void assistantDoorsAreNotLogged(String uri) {
        assertThat(sut.shouldNotFilter(request("POST", uri))).as(uri).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/assets", "/api/v1/calendar/events", "/api/v1/users/me"})
    void otherPathsAreStillLogged(String uri) {
        assertThat(sut.shouldNotFilter(request("GET", uri))).as(uri).isFalse();
    }
}
