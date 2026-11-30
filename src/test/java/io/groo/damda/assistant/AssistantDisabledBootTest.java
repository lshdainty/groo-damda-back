package io.groo.damda.assistant;

import io.groo.damda.security.controller.TokenExchangeController;
import io.groo.damda.security.jwt.JwtTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 챗봇 설정이 하나도 없는 채로(dev · 운영의 지금 모습) 실제 톰캣이 뜨고, 새 문들은 닫힌 코드 하나로 답한다.
 * 끄기 · 키 지우기 · 상태 보기는 그대로 된다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AssistantDisabledBootTest {

    @LocalServerPort int port;
    @Autowired JwtTokenProvider tokens;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private final JsonMapper json = JsonMapper.builder().build();

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        String cookie = TokenExchangeController.ACCESS_TOKEN_COOKIE + "="
            + tokens.createAccessToken("tester", "t", "t@porest.com", 9L, "sess-off", null);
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
    @DisplayName("설정이 없어도 뜬다 — 중계 · 켜기 · 키 넣기 · 대화 이력(목록 · 읽기 · 지우기) 문은 ASSIST_001(503)")
    void closedWithoutConfig() throws Exception {
        for (String[] door : new String[][]{
            {"POST", "/api/v1/assistant/chat", "{\"question\":\"q\"}"},
            {"POST", "/api/v1/assistant/chat/stream", "{\"question\":\"q\"}"},
            {"GET", "/api/v1/assistant/conversations", null},
            {"GET", "/api/v1/assistant/conversations/" + "z".repeat(24), null},
            {"DELETE", "/api/v1/assistant/conversations/" + "z".repeat(24), null},
            {"DELETE", "/api/v1/assistant/conversations", null},
            {"PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":true,\"consent\":true}"},
            {"PUT", "/api/v1/users/me/assistant/key", "{\"apiKey\":\"sk-ant-" + "k".repeat(30) + "\"}"}}) {
            HttpResponse<String> response = send(door[0], door[1], door[2]);
            assertThat(response.statusCode()).as(door[1]).isEqualTo(503);
            assertThat(json.readTree(response.body()).get("code").asString()).as(door[1]).isEqualTo("ASSIST_001");
        }
    }

    @Test
    @DisplayName("꺼져 있어도 상태 보기 · 끄기 · 키 지우기는 된다")
    void ownDataStillReachable() throws Exception {
        HttpResponse<String> status = send("GET", "/api/v1/users/me/assistant", null);
        JsonNode data = json.readTree(status.body()).get("data");
        assertThat(status.statusCode()).isEqualTo(200);
        assertThat(data.get("available").asBoolean()).isFalse();
        assertThat(data.get("enabled").asBoolean()).isFalse();

        assertThat(send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":false}").statusCode()).isEqualTo(200);
        assertThat(send("DELETE", "/api/v1/users/me/assistant/key", null).statusCode()).isEqualTo(200);
    }
}
