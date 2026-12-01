package io.groo.damda.assistant;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import io.groo.damda.assistant.client.AnthropicKeyChecker;
import io.groo.damda.assistant.service.AssistantHistoryService;
import io.groo.damda.assistant.service.AssistantSettingService;
import io.groo.damda.assistant.service.RelaySlots;
import io.groo.damda.security.controller.TokenExchangeController;
import io.groo.damda.security.jwt.JwtTokenProvider;
import io.groo.damda.support.assistant.FakeAgentServer;
import io.groo.damda.support.assistant.FakeAgentServer.Seen;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * 대화 이력(13-④-h)을 실제 톰캣 · 필터 사슬 · 로그 필터로. 챗봇은 가짜(127.0.0.1) — 진짜 모델 호출 0번.
 * 묻기 → 목록 → 읽기 → 이어 묻기(흘려보내기) → 닫힘 → 지우기, 사람 둘, 동의 판 1, 로그, 챗봇 id 가 어떤 응답에도 없는지.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AssistantHistoryEndToEndTest {

    static final FakeAgentServer AGENT;
    static final String SERVICE_SECRET = "svcMARKsecret-" + "s".repeat(30);
    static final String KEY = "sk-ant-api03-keyMARK_" + "k".repeat(30);
    static final String QUESTION = "질문MARK 이번 달 식비";
    static final String ANSWER = "답MARK 식비는 12,000원이에요";
    /** 가짜 챗봇의 대화 id(32글자) — 손님에게 가는 어떤 바이트에도 나오면 안 된다. */
    static final String AGENT_ID = "agentMARK" + "q".repeat(23);
    static final String ORIGIN = "http://localhost:3000";
    static final long ALICE = 31L;
    static final long BOB = 32L;

    static {
        try {
            AGENT = new FakeAgentServer();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void assistant(DynamicPropertyRegistry registry) {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        registry.add("app.security.encryption-key", () -> Base64.getEncoder().encodeToString(key));
        registry.add("app.assistant.enabled", () -> "true");
        registry.add("app.assistant.agent-url", AGENT::url);
        registry.add("app.assistant.service-secret", () -> SERVICE_SECRET);
        registry.add("app.assistant.caller-secret", () -> "callerMARKsecret-" + "c".repeat(30));
        registry.add("app.assistant.audience", () -> "ALL");
        registry.add("app.assistant.request-timeout", () -> "15s");
    }

    @AfterAll
    static void stopAgent() {
        AGENT.close();
    }

    @LocalServerPort int port;
    @Autowired JwtTokenProvider tokens;
    @Autowired AssistantSettingService settingService;
    @Autowired AssistantHistoryService historyService;
    @Autowired RelaySlots slots;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AnthropicKeyChecker keyChecker;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<String> responses = new ArrayList<>();
    private ListAppender<ILoggingEvent> logs;
    private Level savedLevel;
    private String alice;
    private String bob;

    @BeforeEach
    void setUp() throws Exception {
        given(keyChecker.check(any())).willReturn(AnthropicKeyChecker.Verdict.ACCEPTED);
        alice = cookieFor(ALICE);
        bob = cookieFor(BOB);
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        logs = new ListAppender<>();
        logs.setContext(context);
        logs.start();
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(logs);
        Logger damda = context.getLogger("io.groo");
        savedLevel = damda.getLevel();
        damda.setLevel(Level.TRACE); // 요청 · 응답 본문 로그까지 잡는다
        for (String cookie : new String[]{alice, bob}) {
            assertThat(send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":true,\"consent\":true}", cookie)
                .statusCode()).isEqualTo(200);
            assertThat(send("PUT", "/api/v1/users/me/assistant/key", "{\"apiKey\":\"" + KEY + "\"}", cookie)
                .statusCode()).isEqualTo(200);
        }
    }

    @AfterEach
    void tearDown() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).detachAppender(logs);
        context.getLogger("io.groo").setLevel(savedLevel);
        for (long user : new long[]{ALICE, BOB}) {
            historyService.deleteAllFor(user);
            settingService.deleteAllFor(user);
        }
    }

    private String cookieFor(long user) {
        return TokenExchangeController.ACCESS_TOKEN_COOKIE + "="
            + tokens.createAccessToken("tester" + user, "테스터", "t" + user + "@porest.com", user,
            "sess-" + UUID.randomUUID(), "sso-" + user);
    }

    private HttpResponse<String> send(String method, String path, String body, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Origin", ORIGIN).header("Cookie", cookie);
        if (body != null) {
            b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> response = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        responses.add(response.body());
        return response;
    }

    private String answerJson(String outcome) {
        return "{\"answer\":\"" + ANSWER + "\",\"outcome\":\"" + outcome + "\",\"conversation\":\"" + AGENT_ID + "\"}";
    }

    private JsonNode data(HttpResponse<String> response) {
        return json.readTree(response.body()).get("data");
    }

    private String allLogs() {
        StringBuilder all = new StringBuilder();
        for (ILoggingEvent e : logs.list) {
            all.append(e.getFormattedMessage()).append('\n');
            if (e.getThrowableProxy() != null) {
                all.append(ThrowableProxyUtil.asString(e.getThrowableProxy())).append('\n');
            }
        }
        return all.toString();
    }

    @Test
    @DisplayName("묻기 → 목록 → 읽기 → 이어 묻기(흘려보내기) → 닫힘 → 지우기 — 챗봇 id 는 어떤 응답에도 없다 · 본문은 로그에 없다")
    void wholeLife() throws Exception {
        // 묻기(한 번에) — 새 대화. 답의 conversation 은 백엔드의 표시
        AGENT.replyChat(FakeAgentServer.Reply.json(200, answerJson("answered")));
        HttpResponse<String> asked = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", QUESTION)), alice);
        assertThat(asked.statusCode()).isEqualTo(200);
        String id = data(asked).get("conversation").asString();
        assertThat(id).hasSize(24).isNotEqualTo(AGENT_ID);
        Seen first = AGENT.seen().stream().filter(s -> "/chat".equals(s.path())).reduce((a, b) -> b).orElseThrow();
        assertThat(first.body()).isEqualTo(json.writeValueAsString(Map.of("question", QUESTION)));

        // 목록 · 읽기
        HttpResponse<String> list = send("GET", "/api/v1/assistant/conversations", null, alice);
        assertThat(list.statusCode()).isEqualTo(200);
        JsonNode row = data(list).get("content").get(0);
        assertThat(row.get("id").asString()).isEqualTo(id);
        assertThat(row.get("title").asString()).isEqualTo(QUESTION);
        assertThat(row.get("turnCount").asInt()).isEqualTo(1);
        assertThat(row.get("closed").asBoolean()).isFalse();
        HttpResponse<String> read = send("GET", "/api/v1/assistant/conversations/" + id, null, alice);
        JsonNode turn = data(read).get("turns").get(0);
        assertThat(turn.get("question").asString()).isEqualTo(QUESTION);
        assertThat(turn.get("answer").asString()).isEqualTo(ANSWER);
        assertThat(turn.get("outcome").asString()).isEqualTo("answered");
        assertThat(data(read).get("canContinue").asBoolean()).isTrue();

        // 이어 묻기(흘려보내기) — 챗봇에는 챗봇 id 로, 손님의 answer 이벤트에는 백엔드 표시로
        String event = "event: answer\ndata: " + answerJson("answered") + "\n\n";
        AGENT.streamScript(List.of("event: progress\ndata: {\"step\":\"check\"}\n\n", event, "event: done\ndata: {}\n\n"));
        HttpResponse<String> streamed = send("POST", "/api/v1/assistant/chat/stream",
            json.writeValueAsString(Map.of("question", "이어서MARK", "conversation", id)), alice);
        assertThat(streamed.statusCode()).isEqualTo(200);
        assertThat(streamed.body()).isEqualTo("event: progress\ndata: {\"step\":\"check\"}\n\n"
            + event.replace(AGENT_ID, id).replace("\"}\n\n", "\",\"sources\":[]}\n\n") + "event: done\ndata: {}\n\n");
        Seen continued = AGENT.seen().stream().filter(s -> "/chat/stream".equals(s.path())).reduce((a, b) -> b).orElseThrow();
        assertThat(continued.body()).contains("\"conversation\":\"" + AGENT_ID + "\"");
        assertThat(data(send("GET", "/api/v1/assistant/conversations/" + id, null, alice)).get("turns")).hasSize(2);

        // 닫힘 — 챗봇이 그 대화를 모른다(30분 · 재시작) → ASSIST_013 · 그 뒤로는 챗봇을 부르지 않는다
        AGENT.replyChat(FakeAgentServer.Reply.json(404, "{\"error\":\"unknown_conversation\",\"message\":\"x\"}"));
        HttpResponse<String> closed = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "또MARK", "conversation", id)), alice);
        assertThat(closed.statusCode()).isEqualTo(409);
        assertThat(json.readTree(closed.body()).get("code").asString()).isEqualTo("ASSIST_013");
        int seenBefore = AGENT.seen().size();
        HttpResponse<String> again = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "또", "conversation", id)), alice);
        assertThat(json.readTree(again.body()).get("code").asString()).isEqualTo("ASSIST_013");
        assertThat(AGENT.seen()).hasSize(seenBefore);
        JsonNode closedRead = data(send("GET", "/api/v1/assistant/conversations/" + id, null, alice));
        assertThat(closedRead.get("closed").asBoolean()).isTrue();
        assertThat(closedRead.get("turns")).hasSize(2);

        // 지우기 — 닫힌 대화라 챗봇의 지우기는 부르지 않는다. 지운 뒤에는 없는 것과 같다
        long deletesBefore = AGENT.seen().stream().filter(s -> "DELETE".equals(s.method())).count();
        assertThat(send("DELETE", "/api/v1/assistant/conversations/" + id, null, alice).statusCode()).isEqualTo(200);
        assertThat(AGENT.seen().stream().filter(s -> "DELETE".equals(s.method())).count()).isEqualTo(deletesBefore);
        assertThat(send("GET", "/api/v1/assistant/conversations/" + id, null, alice).statusCode()).isEqualTo(404);
        assertThat(send("DELETE", "/api/v1/assistant/conversations/" + id, null, alice).statusCode()).isEqualTo(200);

        // 챗봇 id 는 손님이 받은 어떤 응답에도 없다 · 질문 · 답 · 표시는 로그에 없다(새 문 넷 포함)
        assertThat(String.join("\n", responses)).doesNotContain(AGENT_ID, "agentMARK");
        assertThat(allLogs()).doesNotContain("MARK", AGENT_ID, id,
            "/api/v1/assistant/conversations |", "/api/v1/assistant/chat |");
        assertThat(slots.inUse()).isZero();
    }

    @Test
    @DisplayName("살아 있는 대화를 지우면 챗봇 기억도 지운다 · 전부 지우기")
    void deletingALiveConversationForgetsTheAgentToo() throws Exception {
        AGENT.replyChat(FakeAgentServer.Reply.json(200, answerJson("blocked")));
        String id = data(send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", QUESTION)), alice)).get("conversation").asString();
        assertThat(data(send("GET", "/api/v1/assistant/conversations/" + id, null, alice))
            .get("turns").get(0).get("outcome").asString()).isEqualTo("blocked");

        assertThat(send("DELETE", "/api/v1/assistant/conversations/" + id, null, alice).statusCode()).isEqualTo(200);
        Seen forgot = AGENT.seen().stream().filter(s -> "DELETE".equals(s.method())).reduce((a, b) -> b).orElseThrow();
        assertThat(forgot.path()).isEqualTo("/chat/" + AGENT_ID);

        send("POST", "/api/v1/assistant/chat", json.writeValueAsString(Map.of("question", "q1")), alice);
        send("POST", "/api/v1/assistant/chat", json.writeValueAsString(Map.of("question", "q2")), alice);
        assertThat(data(send("GET", "/api/v1/assistant/conversations", null, alice)).get("content")).hasSize(2);
        assertThat(send("DELETE", "/api/v1/assistant/conversations", null, alice).statusCode()).isEqualTo(200);
        assertThat(data(send("GET", "/api/v1/assistant/conversations", null, alice)).get("content")).isEmpty();
    }

    @Test
    @DisplayName("사람 둘 — 남의 대화 표시 = 없는 표시 = 같은 응답(읽기 · 이어 묻기) · 지우기는 남의 것을 건드리지 않는다")
    void twoPeople() throws Exception {
        AGENT.replyChat(FakeAgentServer.Reply.json(200, answerJson("answered")));
        String aliceId = data(send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", QUESTION)), alice)).get("conversation").asString();

        HttpResponse<String> bobReads = send("GET", "/api/v1/assistant/conversations/" + aliceId, null, bob);
        HttpResponse<String> nobody = send("GET", "/api/v1/assistant/conversations/" + "x".repeat(24), null, bob);
        assertThat(bobReads.statusCode()).isEqualTo(nobody.statusCode()).isEqualTo(404);
        assertThat(bobReads.body()).isEqualTo(nobody.body());

        HttpResponse<String> bobAsks = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "q", "conversation", aliceId)), bob);
        HttpResponse<String> bobAsksNobody = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "q", "conversation", "x".repeat(24))), bob);
        assertThat(bobAsks.statusCode()).isEqualTo(bobAsksNobody.statusCode()).isEqualTo(404);
        assertThat(bobAsks.body()).isEqualTo(bobAsksNobody.body());

        assertThat(send("DELETE", "/api/v1/assistant/conversations/" + aliceId, null, bob).statusCode()).isEqualTo(200);
        assertThat(send("DELETE", "/api/v1/assistant/conversations", null, bob).statusCode()).isEqualTo(200);
        assertThat(data(send("GET", "/api/v1/assistant/conversations", null, alice)).get("content")).hasSize(1);
        assertThat(data(send("GET", "/api/v1/assistant/conversations", null, bob)).get("content")).isEmpty();
    }

    @Test
    @DisplayName("동의 판 1 — 묻기는 ASSIST_012(챗봇을 부르지 않음) · 이력 읽기는 된다 · 다시 동의하면 통과")
    void consentVersionOne() throws Exception {
        AGENT.replyChat(FakeAgentServer.Reply.json(200, answerJson("answered")));
        send("POST", "/api/v1/assistant/chat", json.writeValueAsString(Map.of("question", QUESTION)), alice);
        jdbc.update("update user_assistant_setting set consent_version = 1 where user_row_id = ?", ALICE);

        assertThat(data(send("GET", "/api/v1/users/me/assistant", null, alice)).get("consentRequired").asBoolean()).isTrue();
        int seenBefore = AGENT.seen().size();
        HttpResponse<String> refused = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "q")), alice);
        assertThat(refused.statusCode()).isEqualTo(403);
        assertThat(json.readTree(refused.body()).get("code").asString()).isEqualTo("ASSIST_012");
        assertThat(AGENT.seen()).hasSize(seenBefore);
        assertThat(send("GET", "/api/v1/assistant/conversations", null, alice).statusCode()).isEqualTo(200);

        assertThat(send("PUT", "/api/v1/users/me/assistant/settings", "{\"consent\":true}", alice).statusCode()).isEqualTo(200);
        assertThat(data(send("GET", "/api/v1/users/me/assistant", null, alice)).get("consentRequired").asBoolean()).isFalse();
        assertThat(send("POST", "/api/v1/assistant/chat", json.writeValueAsString(Map.of("question", "q")), alice)
            .statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("스위치를 꺼도 이력 읽기 · 지우기는 된다(H8) — 묻기만 ASSIST_003")
    void switchedOffStillReadsAndDeletes() throws Exception {
        AGENT.replyChat(FakeAgentServer.Reply.json(200, answerJson("answered")));
        String id = data(send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", QUESTION)), alice)).get("conversation").asString();
        assertThat(send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":false}", alice).statusCode()).isEqualTo(200);
        assertThat(send("DELETE", "/api/v1/users/me/assistant/key", null, alice).statusCode()).isEqualTo(200);

        assertThat(json.readTree(send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", "q")), alice).body()).get("code").asString()).isEqualTo("ASSIST_003");
        assertThat(data(send("GET", "/api/v1/assistant/conversations/" + id, null, alice)).get("turns")).hasSize(1);
        assertThat(send("DELETE", "/api/v1/assistant/conversations/" + id, null, alice).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("근거 목록(13-④-b) — 두 문의 답에 다시 본 목록 · 이력의 턴마다 저장 · 옛 챗봇 응답은 [] · 제목은 로그에 없다")
    void sourcesFlowThroughAndStayOutOfLogs() throws Exception {
        String sources = "[{\"n\":1,\"title\":\"근거MARK 예산 정하기\",\"from\":\"출처MARK\",\"url\":\"https://x\"},"
            + "{\"n\":100,\"title\":\"틀림\",\"from\":\"\"}]";
        AGENT.replyChat(FakeAgentServer.Reply.json(200, answerJson("answered").replace("\"}", "\",\"sources\":" + sources + "}")));
        HttpResponse<String> asked = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", QUESTION)), alice);
        assertThat(asked.statusCode()).isEqualTo(200);
        JsonNode line = data(asked).get("sources").get(0);
        assertThat(data(asked).get("sources")).hasSize(1);
        assertThat(line.get("n").asInt()).isEqualTo(1);
        assertThat(line.get("title").asString()).isEqualTo("근거MARK 예산 정하기");
        assertThat(line.get("from").asString()).isEqualTo("출처MARK");
        assertThat(line.has("url")).isFalse();
        String id = data(asked).get("conversation").asString();

        // 흘려보내기 — 옛 챗봇(칸 없음)이면 [] 로 나가고 턴은 그대로 저장된다
        AGENT.streamScript(List.of("event: answer\ndata: " + answerJson("answered") + "\n\n", "event: done\ndata: {}\n\n"));
        HttpResponse<String> streamed = send("POST", "/api/v1/assistant/chat/stream",
            json.writeValueAsString(Map.of("question", "이어서MARK", "conversation", id)), alice);
        assertThat(streamed.body()).contains("\"sources\":[]").doesNotContain(AGENT_ID);

        JsonNode turns = data(send("GET", "/api/v1/assistant/conversations/" + id, null, alice)).get("turns");
        assertThat(turns).hasSize(2);
        assertThat(turns.get(0).get("sources").get(0).get("title").asString()).isEqualTo("근거MARK 예산 정하기");
        assertThat(turns.get(1).get("sources").isArray()).isTrue();
        assertThat(turns.get(1).get("sources")).isEmpty();
        // 목록 문에는 싣지 않는다
        JsonNode row = data(send("GET", "/api/v1/assistant/conversations", null, alice)).get("content").get(0);
        assertThat(row.has("sources")).isFalse();

        // 로그 — 본문 로그(TRACE)를 켠 채로도 제목 · 출처 이름이 없다
        assertThat(allLogs()).doesNotContain("근거MARK", "출처MARK");
    }
}
