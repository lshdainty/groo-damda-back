package io.groo.damda.assistant;

import io.groo.damda.assistant.client.AnthropicKeyChecker;
import io.groo.damda.assistant.service.AssistantHistoryService;
import io.groo.damda.assistant.service.AssistantSettingService;
import io.groo.damda.security.controller.TokenExchangeController;
import io.groo.damda.security.jwt.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * 맞물림(손으로만 돌린다 · 13-④-h) — 이 백엔드 전체(톰캣 · 필터 · 이력 표 H2)를 챗봇 레포의 <b>진짜 서비스 방식 앱</b>
 * (가짜 모델 서버와 함께 루프백에 띄운 것)에 붙여 묻기 → 저장 → 목록 → 읽기 → 이어 묻기(흘려보내기) → 지우기 → 지운 대화에
 * 묻기를 돌린다. 진짜 모델 · Anthropic 호출 0번. CI 에서는 돌지 않는다({@code DAMDA_AGENT_INTERLOCK_URL} ·
 * {@code DAMDA_AGENT_INTERLOCK_SECRET} 이 있을 때만).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DAMDA_AGENT_INTERLOCK_URL", matches = "http://127\\.0\\.0\\.1:\\d+")
class AssistantHistoryInterlockTest {

    static final long USER = 41L;
    static final String KEY = "sk-ant-interlockMARK-" + "k".repeat(30);

    @DynamicPropertySource
    static void assistant(DynamicPropertyRegistry registry) {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        registry.add("app.security.encryption-key", () -> Base64.getEncoder().encodeToString(key));
        registry.add("app.assistant.enabled", () -> "true");
        registry.add("app.assistant.agent-url", () -> System.getenv("DAMDA_AGENT_INTERLOCK_URL"));
        registry.add("app.assistant.service-secret", () -> System.getenv("DAMDA_AGENT_INTERLOCK_SECRET"));
        registry.add("app.assistant.caller-secret", () -> "interlockCaller-" + "c".repeat(30));
        registry.add("app.assistant.audience", () -> "ALL");
        registry.add("app.assistant.request-timeout", () -> "30s");
    }

    @LocalServerPort int port;
    @Autowired JwtTokenProvider tokens;
    @Autowired AssistantSettingService settingService;
    @Autowired AssistantHistoryService historyService;
    @MockitoBean AnthropicKeyChecker keyChecker;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private final JsonMapper json = JsonMapper.builder().build();

    @AfterEach
    void tearDown() {
        historyService.deleteAllFor(USER);
        settingService.deleteAllFor(USER);
    }

    private HttpResponse<String> send(String method, String path, String body, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Origin", "http://localhost:3000").header("Cookie", cookie);
        if (body != null) {
            b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("묻기 → 저장 → 목록 → 읽기 → 이어 묻기(흘려보내기) → 지우기 → 지운 대화에 묻기")
    void wholeLifeAgainstTheRealAgent() throws Exception {
        given(keyChecker.check(any())).willReturn(AnthropicKeyChecker.Verdict.ACCEPTED);
        String cookie = TokenExchangeController.ACCESS_TOKEN_COOKIE + "="
            + tokens.createAccessToken("interlock", "맞물림", "i@porest.com", USER, "sess-" + UUID.randomUUID(), "sso-i");
        assertThat(send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":true,\"consent\":true}", cookie)
            .statusCode()).isEqualTo(200);
        assertThat(send("PUT", "/api/v1/users/me/assistant/key", "{\"apiKey\":\"" + KEY + "\"}", cookie).statusCode())
            .isEqualTo(200);

        HttpResponse<String> asked = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "안녕하세요")), cookie);
        assertThat(asked.statusCode()).as(asked.body()).isEqualTo(200);
        String id = json.readTree(asked.body()).get("data").get("conversation").asString();
        assertThat(id).hasSize(24);
        System.out.println("[맞물림] 묻기 200 · 표시 24글자 · outcome="
            + json.readTree(asked.body()).get("data").get("outcome").asString());

        JsonNode list = json.readTree(send("GET", "/api/v1/assistant/conversations", null, cookie).body()).get("data");
        assertThat(list.get("content").get(0).get("id").asString()).isEqualTo(id);
        JsonNode read = json.readTree(send("GET", "/api/v1/assistant/conversations/" + id, null, cookie).body()).get("data");
        assertThat(read.get("turns")).hasSize(1);
        assertThat(read.get("canContinue").asBoolean()).isTrue();
        System.out.println("[맞물림] 목록 1줄 · 읽기 턴 1");

        HttpResponse<String> streamed = send("POST", "/api/v1/assistant/chat/stream",
            json.writeValueAsString(Map.of("question", "이어서 물어요", "conversation", id)), cookie);
        assertThat(streamed.statusCode()).isEqualTo(200);
        assertThat(streamed.body()).contains("event: answer", "\"conversation\":\"" + id + "\"", "event: done");
        JsonNode reread = json.readTree(send("GET", "/api/v1/assistant/conversations/" + id, null, cookie).body()).get("data");
        assertThat(reread.get("turns")).hasSize(2);
        System.out.println("[맞물림] 이어 묻기(흘려보내기) · answer 의 conversation = 백엔드 표시 · 턴 2");

        assertThat(send("DELETE", "/api/v1/assistant/conversations/" + id, null, cookie).statusCode()).isEqualTo(200);
        HttpResponse<String> gone = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "또", "conversation", id)), cookie);
        assertThat(gone.statusCode()).isEqualTo(404);
        assertThat(json.readTree(gone.body()).get("code").asString()).isEqualTo("unknown_conversation");
        System.out.println("[맞물림] 지우기 200 · 지운 대화에 묻기 404 unknown_conversation");
    }
}
