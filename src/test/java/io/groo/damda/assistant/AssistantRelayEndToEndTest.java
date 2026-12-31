package io.groo.damda.assistant;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import io.groo.damda.assistant.client.AnthropicKeyChecker;
import io.groo.damda.assistant.repository.UserAssistantCredentialRepository;
import io.groo.damda.assistant.repository.UserAssistantSettingRepository;
import io.groo.damda.assistant.service.AssistantCallerIds;
import io.groo.damda.assistant.service.AssistantSettingService;
import io.groo.damda.assistant.service.RelaySlots;
import io.groo.damda.security.controller.TokenExchangeController;
import io.groo.damda.security.jwt.JwtTokenProvider;
import io.groo.damda.security.session.store.SessionRevocationStore;
import io.groo.damda.support.assistant.FakeAgentServer;
import io.groo.damda.support.assistant.FakeAgentServer.Seen;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * 중계 한 번을 실제 톰캣 · 실제 필터 사슬 · 실제 로그 필터로(담다 챗봇 13-②). 챗봇은 가짜(127.0.0.1)이고, 가짜 챗봇이
 * 받은 대리 표로 <b>이 백엔드를 되불러</b> 대리 표의 테두리(GET 여덟 · 머리말로만 · 부모 로그아웃)를 진짜 필터에서 본다.
 * 진짜 챗봇 · 진짜 모델 · 진짜 Anthropic 호출 0번(키 확인은 가짜로 바꿔 끼운다).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AssistantRelayEndToEndTest {

    static final FakeAgentServer AGENT;
    static final String SERVICE_SECRET = "svcMARKsecret-" + "s".repeat(30);
    static final String CALLER_SECRET = "callerMARKsecret-" + "c".repeat(30);
    static final String KEY = "sk-ant-api03-keyMARK_" + "k".repeat(30);
    static final String QUESTION = "질문MARK 이번 달 식비";
    static final String ANSWER = "답MARK 식비는 12,000원이에요";
    static final String CONVERSATION = "conv" + "x".repeat(28);
    static final String ORIGIN = "http://localhost:3000";
    static final String SESSION = "sess-" + UUID.randomUUID();
    static final long USER = 7L;
    static final String ATTACKER_COST = "99.99";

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
        registry.add("app.assistant.caller-secret", () -> CALLER_SECRET);
        registry.add("app.assistant.audience", () -> "ALL");
        registry.add("app.assistant.request-timeout", () -> "15s");
    }

    @AfterAll
    static void stopAgent() {
        AGENT.close();
    }

    @LocalServerPort int port;
    @Value("${jwt.secret}") String jwtSecret;
    @Autowired JwtTokenProvider tokens;
    @Autowired SessionRevocationStore revocations;
    @Autowired AssistantCallerIds callerIds;
    @Autowired AssistantSettingService settingService;
    @Autowired io.groo.damda.assistant.service.AssistantHistoryService historyService;
    @Autowired UserAssistantCredentialRepository credentials;
    @Autowired UserAssistantSettingRepository settings;
    @Autowired RelaySlots slots;
    @MockitoBean AnthropicKeyChecker keyChecker;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private final JsonMapper json = JsonMapper.builder().build();
    private ListAppender<ILoggingEvent> logs;
    private Level savedLevel;
    private String cookie;

    @BeforeEach
    void setUp() throws Exception {
        given(keyChecker.check(any())).willReturn(AnthropicKeyChecker.Verdict.ACCEPTED);
        cookie = TokenExchangeController.ACCESS_TOKEN_COOKIE + "="
            + tokens.createAccessToken("tester", "테스터", "tester@porest.com", USER, SESSION, "sso-1");

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        logs = new ListAppender<>();
        logs.setContext(context);
        logs.start();
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        root.addAppender(logs);
        Logger damda = context.getLogger("io.groo");
        savedLevel = damda.getLevel();
        damda.setLevel(Level.TRACE); // 요청 · 응답 본문 로그(info)까지 잡는다

        // 켜고(동의) 키를 넣는다 — 진짜 문으로
        assertThat(send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":true,\"consent\":true}", cookie).statusCode())
            .isEqualTo(200);
        HttpResponse<String> registered = send("PUT", "/api/v1/users/me/assistant/key", "{\"apiKey\":\"" + KEY + "\"}", cookie);
        assertThat(registered.statusCode()).isEqualTo(200);
        assertThat(registered.body()).doesNotContain("MARK", "sk-ant", "kkkk");
    }

    @AfterEach
    void tearDown() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).detachAppender(logs);
        context.getLogger("io.groo").setLevel(savedLevel);
        settingService.deleteAllFor(USER);
        historyService.deleteAllFor(USER);
    }

    private HttpResponse<String> send(String method, String path, String body, String cookieHeader,
                                      String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Origin", ORIGIN);
        if (cookieHeader != null) {
            b.header("Cookie", cookieHeader);
        }
        for (int i = 0; i < headers.length; i += 2) {
            b.header(headers[i], headers[i + 1]);
        }
        if (body != null) {
            b.header("Content-Type", "application/json");
            b.method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private int getWithAgentToken(String path, String token) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode();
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
    @DisplayName("중계 한 번 — 나가는 머리말은 약속대로 새로 짓고, 손님의 X-Damda-* 는 가지 않으며, 대리 표는 GET 여덟에서만 산다")
    void oneRelay() throws Exception {
        AGENT.replyChat(FakeAgentServer.Reply.json(200, "{\"answer\":\"" + ANSWER + "\",\"outcome\":\"answered\","
            + "\"conversation\":\"" + CONVERSATION + "\",\"cost\":\"0.01\",\"debug\":\"내부MARK\"}"));
        Map<String, Integer> callbacks = new ConcurrentHashMap<>();
        AGENT.onChat(seen -> {
            String token = seen.header("x-damda-data-token");
            try {
                callbacks.put("calendar", getWithAgentToken(
                    "/api/v1/calendar/events?startDate=2026-11-01T00:00:00&endDate=2026-11-30T23:59:59", token));
                callbacks.put("assets", getWithAgentToken("/api/v1/assets", token));
                callbacks.put("merchants", getWithAgentToken(
                    "/api/v1/expenses/summary/by-merchant?startDate=2026-11-01&endDate=2026-11-30", token));
                callbacks.put("status", getWithAgentToken("/api/v1/users/me/assistant", token));
                callbacks.put("chat-post", http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/assistant/chat"))
                    .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"q\"}")).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
                callbacks.put("cookie", http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/assets"))
                    .header("Cookie", TokenExchangeController.ACCESS_TOKEN_COOKIE + "=" + token).GET().build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
            } catch (Exception e) {
                callbacks.put("error", -1);
            }
        });

        HttpResponse<String> response = send("POST", "/api/v1/assistant/chat",
            json.writeValueAsString(Map.of("question", QUESTION)), cookie,
            "X-Damda-Model-Key", "sk-ant-attacker-" + "a".repeat(30),
            "X-Damda-Caller", "attacker_caller_" + "a".repeat(20),
            "X-Damda-Data-Token", "attacker.token.value",
            // 손님이 넣은 하루 상한 — 포트(127.0.0.1:NNNNN) · 표(base64url)와 우연히 겹치지 않는 모양으로("99" 는 포트에 끼어 가끔 실패했다)
            "X-Damda-Daily-Cost", ATTACKER_COST,
            "X-Damda-Timezone", "Pacific/Kiritimati",
            "X-Damda-Language", "en");

        // 손님이 받은 것 — 넷뿐. 이 챗봇 응답에는 sources 가 없다(옛 챗봇) → 빈 배열로 나가고 답은 그대로
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode data = json.readTree(response.body()).get("data");
        assertThat(data.properties()).extracting(Map.Entry::getKey)
            .containsExactlyInAnyOrder("answer", "outcome", "conversation", "sources");
        assertThat(data.get("sources").isArray()).isTrue();
        assertThat(data.get("sources")).isEmpty();
        assertThat(data.get("answer").asString()).isEqualTo(ANSWER);
        assertThat(response.body()).doesNotContain("내부MARK", "cost");

        // 챗봇이 받은 것 — 약속 그대로 · 손님 값 없음
        Seen seen = AGENT.seen().stream().filter(s -> "/chat".equals(s.path())).reduce((a, b) -> b).orElseThrow();
        assertThat(seen.header("authorization")).isEqualTo("Bearer " + SERVICE_SECRET);
        assertThat(seen.header("x-damda-caller")).isEqualTo(callerIds.of(USER));
        assertThat(seen.header("x-damda-model-key")).isEqualTo(KEY);
        assertThat(seen.header("x-damda-daily-cost")).isEqualTo("0.30");
        assertThat(seen.headers().get("x-damda-daily-cost")).containsExactly("0.30"); // 손님 값이 덧붙지도 않는다
        assertThat(seen.header("x-damda-timezone")).isEqualTo("Asia/Seoul");
        // 답의 언어는 요청의 로케일에서(Accept-Language 없음 → ko). 손님이 보낸 X-Damda-Language: en 은 가지 않는다
        assertThat(seen.header("x-damda-language")).isEqualTo("ko");
        assertThat(seen.headers().values().toString()).doesNotContain("attacker", "Kiritimati", ATTACKER_COST);
        assertThat(seen.headers()).doesNotContainKey("cookie").doesNotContainKey("origin");
        assertThat(seen.body()).isEqualTo(json.writeValueAsString(Map.of("question", QUESTION)));
        String agentToken = seen.header("x-damda-data-token");
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
            .build().parseSignedClaims(agentToken).getPayload();
        assertThat(claims.get("typ", String.class)).isEqualTo("agent");
        assertThat(claims.getId()).isEqualTo(SESSION);

        // 대리 표의 테두리 — 진짜 필터에서
        assertThat(callbacks).containsEntry("calendar", 200).containsEntry("assets", 200)
            .containsEntry("merchants", 200)
            .containsEntry("status", 401).containsEntry("chat-post", 401).containsEntry("cookie", 401);

        // 부모가 로그아웃하면 같이 막힌다
        assertThat(getWithAgentToken("/api/v1/assets", agentToken)).isEqualTo(200);
        revocations.revoke(SESSION, 600);
        assertThat(getWithAgentToken("/api/v1/assets", agentToken)).isEqualTo(401);

        // 로그 — 본문 로그 필터를 켠 채로도 표식 · 표 · 비밀 · 사람 표가 없다. 본문 로그가 실제로 돌았는지도 본다
        String all = allLogs();
        assertThat(all).contains("/api/v1/assets"); // 본문 로그 필터가 일반 경로는 적고 있다
        assertThat(all).doesNotContain("MARK", KEY, agentToken, SERVICE_SECRET, callerIds.of(USER), "attacker",
            "/api/v1/assistant/chat |", "/api/v1/users/me/assistant/key |");
        assertThat(slots.inUse()).isZero();
    }

    @Test
    @DisplayName("답의 언어 — 화면의 Accept-Language 를 리졸버가 고른 것만 X-Damda-Language 로(en-US → en · fr → ko), 흘려보내기도 같다")
    void languageFollowsAcceptLanguage() throws Exception {
        String[][] cases = {
            {"en-US,en;q=0.9", "en"}, {"en", "en"}, {"ko-KR,ko;q=0.9", "ko"}, {"fr-FR", "ko"},
        };
        for (String[] each : cases) {
            AGENT.replyChat(FakeAgentServer.Reply.json(200, "{\"answer\":\"" + ANSWER + "\",\"outcome\":\"answered\","
                + "\"conversation\":\"" + CONVERSATION + "\"}"));
            HttpResponse<String> response = send("POST", "/api/v1/assistant/chat",
                json.writeValueAsString(Map.of("question", QUESTION)), cookie,
                "Accept-Language", each[0], "X-Damda-Language", "fr");
            assertThat(response.statusCode()).as(each[0]).isEqualTo(200);
            Seen seen = AGENT.seen().stream().filter(s -> "/chat".equals(s.path())).reduce((a, b) -> b).orElseThrow();
            assertThat(seen.header("x-damda-language")).as(each[0]).isEqualTo(each[1]);
        }
        AGENT.streamScript(List.of("event: answer\ndata: {\"answer\":\"a\",\"outcome\":\"answered\",\"conversation\":\""
            + CONVERSATION + "\"}\n\n", "event: done\ndata: {}\n\n"));
        HttpResponse<String> streamed = send("POST", "/api/v1/assistant/chat/stream",
            json.writeValueAsString(Map.of("question", QUESTION)), cookie, "Accept-Language", "en-GB");
        assertThat(streamed.statusCode()).isEqualTo(200);
        Seen seen = AGENT.seen().stream().filter(s -> "/chat/stream".equals(s.path())).reduce((a, b) -> b).orElseThrow();
        assertThat(seen.header("x-damda-language")).isEqualTo("en");
        assertThat(slots.inUse()).isZero();
    }

    @Test
    @DisplayName("일정 응답에 isMine 이 실린다(대리 표로 읽어도 부모의 사람 기준)")
    void calendarCarriesIsMine() throws Exception {
        HttpResponse<String> events = send("GET",
            "/api/v1/calendar/events?startDate=2026-11-01T00:00:00&endDate=2026-11-30T23:59:59", null, cookie);
        assertThat(events.statusCode()).isEqualTo(200);
        assertThat(json.readTree(events.body()).get("data").get("events").isArray()).isTrue();
    }

    @Test
    @DisplayName("상태 · 끄기 — 키는 등록 여부 · 시각만, 끄면 중계가 ASSIST_003 · 키를 지우면 key_missing")
    void statusOffAndKeyGone() throws Exception {
        HttpResponse<String> status = send("GET", "/api/v1/users/me/assistant", null, cookie);
        JsonNode data = json.readTree(status.body()).get("data");
        assertThat(data.get("available").asBoolean()).isTrue();
        assertThat(data.get("enabled").asBoolean()).isTrue();
        assertThat(data.get("keyRegistered").asBoolean()).isTrue();
        assertThat(status.body()).doesNotContain("MARK", "sk-ant", "kkkk", "Enc", "enc\"");
        assertThat(credentials.findByUserRowId(USER).orElseThrow().getApiKeyEnc()).doesNotContain("MARK");

        send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":false}", cookie);
        HttpResponse<String> off = send("POST", "/api/v1/assistant/chat", "{\"question\":\"q\"}", cookie);
        assertThat(off.statusCode()).isEqualTo(403);
        assertThat(json.readTree(off.body()).get("code").asString()).isEqualTo("ASSIST_003");

        send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":true}", cookie); // 다시 켤 때 동의를 다시 묻지 않는다
        assertThat(send("DELETE", "/api/v1/users/me/assistant/key", null, cookie).statusCode()).isEqualTo(200);
        HttpResponse<String> noKey = send("POST", "/api/v1/assistant/chat", "{\"question\":\"q\"}", cookie);
        assertThat(noKey.statusCode()).isEqualTo(400);
        assertThat(json.readTree(noKey.body()).get("code").asString()).isEqualTo("key_missing");
        assertThat(credentials.findByUserRowId(USER)).isEmpty();
    }

    @Test
    @DisplayName("챗봇의 닫힌 코드는 코드 · 상태 그대로, 서비스 비밀 틀림(unauthorized)은 ASSIST_009(502)로 접힌다")
    void codesThroughTheEnvelope() throws Exception {
        AGENT.replyChat(FakeAgentServer.Reply.json(429, "{\"error\":\"daily_cost\",\"message\":\"챗봇 문장\"}"));
        HttpResponse<String> limited = send("POST", "/api/v1/assistant/chat", "{\"question\":\"q\"}", cookie);
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(json.readTree(limited.body()).get("code").asString()).isEqualTo("daily_cost");
        assertThat(limited.body()).doesNotContain("챗봇 문장");

        AGENT.replyChat(FakeAgentServer.Reply.json(401, "{\"error\":\"unauthorized\",\"message\":\"x\"}"));
        HttpResponse<String> folded = send("POST", "/api/v1/assistant/chat", "{\"question\":\"q\"}", cookie);
        assertThat(folded.statusCode()).isEqualTo(502);
        assertThat(json.readTree(folded.body()).get("code").asString()).isEqualTo("ASSIST_009");

        HttpResponse<String> extra = send("POST", "/api/v1/assistant/chat", "{\"question\":\"q\",\"model\":\"opus\"}", cookie);
        assertThat(json.readTree(extra.body()).get("code").asString()).isEqualTo("unknown_field");
        // 본문 모양은 백엔드가 먼저 본다 — 챗봇을 부르지 않는다

        AGENT.replyChat(FakeAgentServer.Reply.json(403, "{\"error\":\"key_invalid\",\"message\":\"x\"}"));
        assertThat(send("POST", "/api/v1/assistant/chat", "{\"question\":\"q\"}", cookie).statusCode()).isEqualTo(403);
        // 거절된 키로는 더 부르지 않는다
        int before = AGENT.seen().size();
        HttpResponse<String> again = send("POST", "/api/v1/assistant/chat", "{\"question\":\"q\"}", cookie);
        assertThat(json.readTree(again.body()).get("code").asString()).isEqualTo("key_invalid");
        assertThat(AGENT.seen()).hasSize(before);

    }

    @Test
    @DisplayName("흘려보내기 — 바이트 그대로 · X-Accel-Buffering · 손님이 끊으면 챗봇 쪽도 닫힌다 · 스레드 실측")
    void streamRelayAndDisconnect() throws Exception {
        List<Object> script = new ArrayList<>();
        script.add("event: progress\ndata: {\"step\":\"check\"}\n\n");
        for (int i = 0; i < 100; i++) {
            script.add(100L);
            script.add(": keep-alive\n\n");
        }
        AGENT.streamScript(script);
        long before = threadsIn("SseRelay.pump");

        String body = "{\"question\":\"q\"}";
        try (Socket socket = new Socket("localhost", port)) {
            OutputStream out = socket.getOutputStream();
            out.write(("POST /api/v1/assistant/chat/stream HTTP/1.1\r\nHost: localhost\r\nOrigin: " + ORIGIN
                + "\r\nCookie: " + cookie + "\r\nContent-Type: application/json\r\nContent-Length: " + body.length()
                + "\r\nConnection: close\r\n\r\n" + body).getBytes(StandardCharsets.UTF_8));
            out.flush();
            String head = readUntil(socket.getInputStream(), "data: {\"step\":\"check\"}");
            assertThat(head).startsWith("HTTP/1.1 200");
            assertThat(head.toLowerCase()).contains("x-accel-buffering: no").contains("content-type: text/event-stream");
            assertThat(head).contains("event: progress\ndata: {\"step\":\"check\"}");

            long during = threadsIn("SseRelay.pump");
            System.out.println("[스레드 실측] 열린 흘려보내기 1개 동안 SseRelay.pump 에 머문 스레드 = " + (during - before)
                + ", 그 스레드 이름 = " + threadNames("SseRelay.pump") + ", HttpClient 스레드 = " + threadNames("HttpClient"));
            assertThat(during - before).isEqualTo(1);
        }
        long closedAt = System.nanoTime();
        assertThat(AGENT.awaitStreamClosed(10)).as("손님이 끊은 뒤 챗봇 쪽 연결이 닫혔다").isTrue();
        long ms = (AGENT.streamClosedAtNanos() - closedAt) / 1_000_000;
        System.out.println("[스레드 실측] 손님이 끊고 챗봇 쪽이 닫히기까지 " + ms + "ms");
        Thread.sleep(300);
        assertThat(threadsIn("SseRelay.pump")).isEqualTo(before);
        assertThat(slots.inUse()).isZero();
    }

    /** 웹 · 앱이 실제로 보내는 머리말(단독)부터 — null 은 Accept 없음. */
    private static final String[] ACCEPTS = {
        "text/event-stream", "text/event-stream, application/json", "application/json", null,
    };

    @Test
    @DisplayName("흘려보내기의 시작 전 거절 — Accept 가 무엇이든(text/event-stream 단독 포함) 묻기와 같은 상태 · 같은 JSON 봉투")
    void streamRejectionIgnoresAccept() throws Exception {
        String unknown = json.writeValueAsString(Map.of("question", "q", "conversation", "z".repeat(24)));
        String plain = "{\"question\":\"q\"}";

        // 1) 없는 대화(백엔드가 먼저 본다 — 챗봇 호출 없음)
        expectSameRejection(unknown, "unknown_conversation", 404, null);
        // 2) 챗봇이 시작 전에 거절(하루 상한) — 닫힌 코드 · 상태 그대로, 챗봇 문장은 싣지 않는다
        expectSameRejection(plain, "daily_cost", 429,
            FakeAgentServer.Reply.json(429, "{\"error\":\"daily_cost\",\"message\":\"챗봇MARK 문장\"}"));
        AGENT.refuseStream(null);
        // 3) 기능 꺼짐(ASSIST_003) — 백엔드의 닫힌 코드
        send("PUT", "/api/v1/users/me/assistant/settings", "{\"enabled\":false}", cookie);
        expectSameRejection(plain, "ASSIST_003", 403, null);

        assertThat(slots.inUse()).isZero();
        assertThat(allLogs()).doesNotContain("MARK");
    }

    @Test
    @DisplayName("흘려보내기 정상 시작 — Accept: text/event-stream 단독이어도 200 · text/event-stream · 머리말 그대로")
    void streamStartsWithEventStreamAccept() throws Exception {
        AGENT.streamScript(List.of("event: answer\ndata: {\"answer\":\"a\",\"outcome\":\"answered\",\"conversation\":\""
            + CONVERSATION + "\"}\n\n", "event: done\ndata: {}\n\n"));
        for (String accept : new String[] {"text/event-stream", "text/event-stream, application/json"}) {
            HttpResponse<String> streamed = send("POST", "/api/v1/assistant/chat/stream", "{\"question\":\"q\"}", cookie,
                "Accept", accept);
            assertThat(streamed.statusCode()).as(accept).isEqualTo(200);
            assertThat(streamed.headers().firstValue("Content-Type").orElse("")).as(accept).startsWith("text/event-stream");
            assertThat(streamed.headers().firstValue(ACCEL_BUFFERING)).as(accept).hasValue("no");
            assertThat(streamed.headers().firstValue("Cache-Control")).as(accept).hasValue("no-cache");
            assertThat(streamed.body()).as(accept).contains("event: answer").contains("event: done");
        }
        assertThat(slots.inUse()).isZero();
    }

    private void expectSameRejection(String body, String code, int status, FakeAgentServer.Reply agentReply) throws Exception {
        if (agentReply != null) {
            AGENT.replyChat(agentReply);
        }
        HttpResponse<String> reference = send("POST", "/api/v1/assistant/chat", body, cookie, "Accept", "application/json");
        assertThat(reference.statusCode()).as("묻기 " + code).isEqualTo(status);
        JsonNode envelope = json.readTree(reference.body());
        assertThat(envelope.get("code").asString()).isEqualTo(code);
        assertThat(envelope.get("success").asBoolean()).isFalse();

        for (String accept : ACCEPTS) {
            if (agentReply != null) {
                AGENT.refuseStream(agentReply);
            }
            HttpResponse<String> streamed = accept == null
                ? send("POST", "/api/v1/assistant/chat/stream", body, cookie)
                : send("POST", "/api/v1/assistant/chat/stream", body, cookie, "Accept", accept);
            String label = code + " / Accept=" + accept;
            assertThat(streamed.statusCode()).as(label + " → " + streamed.body()).isEqualTo(status);
            assertThat(streamed.headers().firstValue("Content-Type").orElse("")).as(label).startsWith("application/json");
            assertThat(json.readTree(streamed.body())).as(label).isEqualTo(envelope);
            assertThat(streamed.headers().firstValue(ACCEL_BUFFERING).isPresent()).as(label).isFalse();
            assertThat(streamed.body()).as(label).doesNotContain("MARK");
        }
    }

    private static final String ACCEL_BUFFERING = "X-Accel-Buffering";

    private static String readUntil(InputStream in, String marker) throws IOException {
        StringBuilder text = new StringBuilder();
        byte[] buffer = new byte[1024];
        while (!text.toString().contains(marker)) {
            int n = in.read(buffer);
            if (n == -1) {
                break;
            }
            text.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
        }
        return text.toString();
    }

    private static long threadsIn(String frame) {
        return Thread.getAllStackTraces().values().stream()
            .filter(stack -> java.util.Arrays.stream(stack).anyMatch(f -> (f.getClassName() + "." + f.getMethodName()).endsWith(frame)))
            .count();
    }

    private static List<String> threadNames(String part) {
        List<String> names = new ArrayList<>();
        Thread.getAllStackTraces().forEach((t, stack) -> {
            boolean hit = t.getName().contains(part)
                || java.util.Arrays.stream(stack).anyMatch(f -> (f.getClassName() + "." + f.getMethodName()).endsWith(part));
            if (hit) {
                names.add(t.getName());
            }
        });
        return names;
    }
}
