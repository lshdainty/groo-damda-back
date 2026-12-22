package io.groo.damda.assistant.client;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.config.AssistantHttpConfig;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.dto.ChatAnswer;
import io.groo.damda.assistant.service.dto.ModelKey;
import io.groo.damda.assistant.service.dto.OutgoingCall;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.support.assistant.FakeAgentServer;
import io.groo.damda.support.assistant.FakeAgentServer.Reply;
import io.groo.damda.support.assistant.FakeAgentServer.Seen;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 챗봇으로 가는 HTTP — 가짜 챗봇(127.0.0.1)으로 본다. 진짜 챗봇 · 진짜 모델 호출 0번.
 *
 * <p>나가는 머리말이 약속 그대로인가 · 손님 것이 끼어들 길이 없는가 · 챗봇의 닫힌 코드가 코드 · 상태 그대로 넘어가고
 * 백엔드 ↔ 챗봇 사이의 일은 접히는가 · 다시 보내기를 따라가지 않는가 · 흘려보내기를 닫으면 챗봇 쪽 연결이 끊기는가.
 */
class AgentRelayClientTest {

    static final String SECRET = "service-secret-MARK-" + "s".repeat(20);
    static final String CALLER = "callerMARK_" + "c".repeat(32);
    static final String TOKEN = "eyJhbGciOiJIUzI1NiJ9.tokenMARK.sig";
    static final ModelKey KEY = ModelKey.parse("sk-ant-keyMARK-" + "k".repeat(30));

    private FakeAgentServer agent;
    private AgentRelayClient client;
    private AssistantProperties properties;

    @BeforeEach
    void setUp() throws Exception {
        agent = new FakeAgentServer();
        properties = new AssistantProperties();
        properties.setEnabled(true);
        properties.setAgentUrl(agent.url() + "/");
        properties.setServiceSecret(SECRET);
        properties.setCallerSecret("x".repeat(40));
        properties.setRequestTimeout(Duration.ofSeconds(3));
        client = new AgentRelayClient(new AssistantHttpConfig().assistantAgentHttpClient(properties), properties,
            JsonMapper.builder().build());
    }

    @AfterEach
    void tearDown() {
        agent.close();
    }

    private static OutgoingCall call() {
        return call(null);
    }

    private static OutgoingCall call(String screen) {
        return new OutgoingCall(CALLER, "Asia/Seoul", "ko", screen, TOKEN, KEY, new BigDecimal("0.3"),
            "{\"question\":\"이번 달 식비\"}".getBytes(StandardCharsets.UTF_8));
    }

    /** JDK HttpClient 가 스스로 붙이는 머리말 — 이 밖의 머리말은 우리가 지은 것뿐이어야 한다. */
    private static final Set<String> TRANSPORT = Set.of("content-length", "host", "user-agent", "connection");

    @Test
    @DisplayName("나가는 머리말은 약속 그대로 — 서비스 비밀 · 사람 표 · 시간대 · 대리 표 · 키 · 하루 상한 + 본문 종류")
    void outgoingHeadersMatchTheContract() {
        ChatAnswer answer = client.ask(call(), () -> { });

        Seen seen = agent.last();
        assertThat(seen.method()).isEqualTo("POST");
        assertThat(seen.path()).isEqualTo("/chat");
        assertThat(seen.header("authorization")).isEqualTo("Bearer " + SECRET);
        assertThat(seen.header("x-damda-caller")).isEqualTo(CALLER);
        assertThat(seen.header("x-damda-timezone")).isEqualTo("Asia/Seoul");
        assertThat(seen.header("x-damda-language")).isEqualTo("ko");
        assertThat(seen.header("x-damda-data-token")).isEqualTo(TOKEN);
        assertThat(seen.header("x-damda-model-key")).isEqualTo(KEY.reveal());
        assertThat(seen.header("x-damda-daily-cost")).isEqualTo("0.30");
        assertThat(seen.header("content-type")).isEqualTo("application/json");
        assertThat(seen.body()).isEqualTo("{\"question\":\"이번 달 식비\"}");
        // 머리말마다 하나씩 — 같은 머리말 둘이면 챗봇이 bad_caller
        seen.headers().forEach((name, values) -> assertThat(values).as(name).hasSize(1));
        assertThat(seen.headers().keySet())
            .filteredOn(name -> !TRANSPORT.contains(name))
            .containsExactlyInAnyOrder("authorization", "content-type", "accept", "x-damda-caller",
                "x-damda-timezone", "x-damda-language", "x-damda-data-token", "x-damda-model-key",
                "x-damda-daily-cost");
        assertThat(seen.headers()).doesNotContainKey("cookie");
        assertThat(answer).isEqualTo(new ChatAnswer("가짜 답", "answered", "c".repeat(32), List.of()));
        // 화면을 모르면 화면 머리말 자체가 없다
        assertThat(seen.headers()).doesNotContainKey("x-damda-screen");
    }

    @ParameterizedTest
    @ValueSource(strings = {"app", "desktop", "mobile_web", "web"})
    @DisplayName("화면 종류를 알면 X-Damda-Screen 하나가 더 붙는다 — 묻기 · 흘려 묻기 둘 다")
    void screenHeaderWhenKnown(String screen) {
        client.ask(call(screen), () -> { });
        Seen asked = agent.last();
        assertThat(asked.header("x-damda-screen")).isEqualTo(screen);
        asked.headers().forEach((name, values) -> assertThat(values).as(name).hasSize(1));
        assertThat(asked.headers().keySet())
            .filteredOn(name -> !TRANSPORT.contains(name))
            .containsExactlyInAnyOrder("authorization", "content-type", "accept", "x-damda-caller",
                "x-damda-timezone", "x-damda-language", "x-damda-screen", "x-damda-data-token",
                "x-damda-model-key", "x-damda-daily-cost");

        try (AgentRelayClient.UpstreamStream ignored = client.openStream(call(screen), () -> { })) {
            assertThat(agent.last().path()).isEqualTo("/chat/stream");
            assertThat(agent.last().header("x-damda-screen")).isEqualTo(screen);
        }
    }

    @Test
    @DisplayName("답은 허용 목록의 셋만 — 챗봇이 더 준 칸(내부 값)은 버린다")
    void answerKeepsOnlyThreeFields() {
        agent.replyChat(Reply.json(200, "{\"answer\":\"a\",\"outcome\":\"answered\",\"conversation\":\""
            + "d".repeat(32) + "\",\"cost\":\"0.01\",\"trace\":\"x\",\"tools\":[\"my_data\"]}"));

        assertThat(client.ask(call(), () -> { })).isEqualTo(new ChatAnswer("a", "answered", "d".repeat(32), List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"answer\":1,\"outcome\":\"answered\",\"conversation\":\"cccccccccccccccccccccccccccccccc\"}",
        "{\"answer\":\"a\",\"outcome\":\"hacked\",\"conversation\":\"cccccccccccccccccccccccccccccccc\"}",
        "{\"answer\":\"a\",\"outcome\":\"answered\",\"conversation\":\"../x\"}",
        "[1,2]",
        "not json"
    })
    @DisplayName("200 이라도 모양이 어긋나면 ASSIST_009 로 접는다")
    void malformedAnswerIsFolded(String body) {
        agent.replyChat(Reply.json(200, body));

        assertCode(() -> client.ask(call(), () -> { }), DeskErrorCode.ASSISTANT_RELAY_FAILED);
    }

    @Test
    @DisplayName("챗봇의 닫힌 코드는 코드 · 상태 그대로 넘어간다(15개 전부)")
    void passedThroughCodesKeepCodeAndStatus() {
        for (Map.Entry<String, DeskErrorCode> entry : AgentContract.PASSED_THROUGH.entrySet()) {
            DeskErrorCode expected = entry.getValue();
            agent.replyChat(Reply.json(expected.getHttpStatus().value(),
                "{\"error\":\"" + entry.getKey() + "\",\"message\":\"챗봇 문장 MARK\"}"));

            BusinessException e = catchBusiness(() -> client.ask(call(), () -> { }));
            assertThat(e.getErrorCode()).as(entry.getKey()).isEqualTo(expected);
            assertThat(e.getErrorCode().getCode()).isEqualTo(entry.getKey());
            assertThat(e.getMessage()).doesNotContain("MARK");
        }
    }

    @Test
    @DisplayName("코드는 맞는데 상태값이 표와 다르면 넘기지 않고 접는다")
    void statusMismatchIsFolded() {
        agent.replyChat(Reply.json(500, "{\"error\":\"key_missing\",\"message\":\"x\"}"));

        assertCode(() -> client.ask(call(), () -> { }), DeskErrorCode.ASSISTANT_RELAY_FAILED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unauthorized:401", "bad_caller:400", "bad_host:400", "unknown_field:400",
        "too_large:413", "not_found:404", "method_not_allowed:405", "bad_history:400", "made_up:418"})
    @DisplayName("백엔드 ↔ 챗봇 사이의 일(서비스 비밀 · 머리말 · 본문 모양 · 모르는 코드)은 ASSIST_009 하나로 접는다")
    void backendSideCodesAreFolded(String pair) {
        String[] parts = pair.split(":");
        agent.replyChat(Reply.json(Integer.parseInt(parts[1]), "{\"error\":\"" + parts[0] + "\",\"message\":\"x\"}"));

        BusinessException e = catchBusiness(() -> client.ask(call(), () -> { }));
        assertThat(e.getErrorCode()).isEqualTo(DeskErrorCode.ASSISTANT_RELAY_FAILED);
        // unauthorized 가 401 로 손님에게 가면 화면이 로그인으로 보낸다 — 502 여야 한다
        assertThat(e.getErrorCode().getHttpStatus().value()).isEqualTo(502);
    }

    @Test
    @DisplayName("key_invalid 면 알린다(키를 '확인 안 됨'으로) — 다른 코드에서는 알리지 않는다")
    void keyInvalidNotifies() {
        AtomicInteger notified = new AtomicInteger();
        agent.replyChat(Reply.json(403, "{\"error\":\"key_invalid\",\"message\":\"x\"}"));
        assertCode(() -> client.ask(call(), notified::incrementAndGet), DeskErrorCode.ASSISTANT_KEY_INVALID);
        agent.replyChat(Reply.json(429, "{\"error\":\"key_limited\",\"message\":\"x\"}"));
        assertCode(() -> client.ask(call(), notified::incrementAndGet), DeskErrorCode.ASSISTANT_KEY_LIMITED);

        assertThat(notified).hasValue(1);
    }

    @Test
    @DisplayName("다시 보내기(302)를 따라가지 않는다 — 접고, 다른 주소는 부르지 않는다")
    void redirectsAreNotFollowed() {
        agent.replyChat(Reply.json(302, "{}"));

        assertCode(() -> client.ask(call(), () -> { }), DeskErrorCode.ASSISTANT_RELAY_FAILED);
        assertThat(agent.seen()).extracting(Seen::path).containsExactly("/chat");
    }

    @Test
    @DisplayName("시간 한도를 넘기면 ASSIST_010")
    void timeoutIsItsOwnCode() {
        properties.setRequestTimeout(Duration.ofMillis(300));
        agent.delayChat(1500);

        assertCode(() -> client.ask(call(), () -> { }), DeskErrorCode.ASSISTANT_RELAY_TIMEOUT);
    }

    @Test
    @DisplayName("챗봇에 닿지 못하면 ASSIST_009 — 예외 글(주소)을 싣지 않는다")
    void unreachableIsFolded() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        properties.setAgentUrl("http://127.0.0.1:" + port);

        BusinessException e = catchBusiness(() -> client.ask(call(), () -> { }));
        assertThat(e.getErrorCode()).isEqualTo(DeskErrorCode.ASSISTANT_RELAY_FAILED);
        assertThat(e.getMessage()).doesNotContain(String.valueOf(port));
    }

    @Test
    @DisplayName("우리가 만든 값이 챗봇의 모양 밖이면 보내지 않는다")
    void outOfShapeValuesAreNotSent() {
        OutgoingCall bad = new OutgoingCall("short", "Asia/Seoul", "ko", null, TOKEN, KEY, new BigDecimal("0.30"), new byte[0]);
        // 답의 언어도 닫힌 묶음 밖이면 보내지 않는다(챗봇은 bad_caller)
        OutgoingCall badLanguage = new OutgoingCall(CALLER, "Asia/Seoul", "en-US", null, TOKEN, KEY,
            new BigDecimal("0.30"), new byte[0]);
        // 화면 종류도 닫힌 묶음 밖이면 보내지 않는다
        OutgoingCall badScreen = new OutgoingCall(CALLER, "Asia/Seoul", "ko", "mobile", TOKEN, KEY,
            new BigDecimal("0.30"), new byte[0]);

        assertCode(() -> client.ask(bad, () -> { }), DeskErrorCode.ASSISTANT_RELAY_FAILED);
        assertCode(() -> client.ask(badLanguage, () -> { }), DeskErrorCode.ASSISTANT_RELAY_FAILED);
        assertCode(() -> client.ask(badScreen, () -> { }), DeskErrorCode.ASSISTANT_RELAY_FAILED);
        assertThat(agent.seen()).isEmpty();
    }

    @Test
    @DisplayName("지우기 — DELETE /chat/{id} 에 서비스 비밀 + 사람 표만(키 · 대리 표는 보내지 않는다)")
    void forgetSendsOnlySecretAndCaller() {
        client.forget(CALLER, "e".repeat(32));

        Seen seen = agent.last();
        assertThat(seen.method()).isEqualTo("DELETE");
        assertThat(seen.path()).isEqualTo("/chat/" + "e".repeat(32));
        assertThat(seen.header("authorization")).isEqualTo("Bearer " + SECRET);
        assertThat(seen.header("x-damda-caller")).isEqualTo(CALLER);
        assertThat(seen.headers()).doesNotContainKeys("x-damda-model-key", "x-damda-data-token");
    }

    @Test
    @DisplayName("지우기에서 204 가 아니면 접는다")
    void forgetFailureIsFolded() {
        agent.replyDelete(Reply.json(401, "{\"error\":\"unauthorized\",\"message\":\"x\"}"));

        assertCode(() -> client.forget(CALLER, "e".repeat(32)), DeskErrorCode.ASSISTANT_RELAY_FAILED);
    }

    @Test
    @DisplayName("흘려보내기 — 시작 전의 거절은 묻기와 같은 닫힌 코드")
    void streamRefusalUsesSameCodes() {
        agent.refuseStream(Reply.json(429, "{\"error\":\"daily_cost\",\"message\":\"x\"}"));

        assertCode(() -> client.openStream(call(), () -> { }), DeskErrorCode.ASSISTANT_DAILY_COST);
        assertThat(agent.last().header("accept")).isEqualTo("text/event-stream");
    }

    @Test
    @DisplayName("흘려보내기 — 200 인데 event-stream 이 아니면 접는다")
    void streamWithWrongTypeIsFolded() {
        agent.refuseStream(Reply.json(200, "{}"));

        assertCode(() -> client.openStream(call(), () -> { }), DeskErrorCode.ASSISTANT_RELAY_FAILED);
    }

    @Test
    @DisplayName("흘려보내기를 닫으면 챗봇 쪽 연결도 끊긴다(챗봇의 쓰기가 실패한다)")
    void closingTheStreamClosesTheAgentConnection() throws Exception {
        agent.streamScript(List.of("event: progress\ndata: {\"step\":\"check\"}\n\n",
            100L, ": keep-alive\n\n", 100L, ": keep-alive\n\n", 100L, ": keep-alive\n\n",
            100L, ": keep-alive\n\n", 100L, ": keep-alive\n\n", 100L, ": keep-alive\n\n",
            100L, ": keep-alive\n\n", 100L, ": keep-alive\n\n", 100L, ": keep-alive\n\n"));

        AgentRelayClient.UpstreamStream stream = client.openStream(call(), () -> { });
        InputStream body = stream.body();
        byte[] first = new byte[10];
        assertThat(body.read(first)).isPositive();
        stream.close();

        assertThat(agent.awaitStreamClosed(3)).as("챗봇이 끊김을 알아챘다").isTrue();
        assertThat(stream.isClosed()).isTrue();
    }

    private static BusinessException catchBusiness(Runnable action) {
        try {
            action.run();
        } catch (BusinessException e) {
            return e;
        }
        throw new AssertionError("닫힌 코드가 나와야 한다");
    }

    private static void assertCode(Runnable action, DeskErrorCode expected) {
        assertThatThrownBy(action::run)
            .isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(expected))
            .satisfies(e -> assertThat(e.getMessage().toLowerCase(Locale.ROOT)).doesNotContain("mark"));
    }

    @Test
    @DisplayName("근거 목록(13-④-b) — 다시 본 줄만 싣고, 모양이 틀린 값이어도 답은 그대로 넘긴다")
    void sourcesAreCheckedNotTrusted() {
        agent.replyChat(Reply.json(200, "{\"answer\":\"a [1]\",\"outcome\":\"answered\",\"conversation\":\""
            + "d".repeat(32) + "\",\"sources\":[{\"n\":1,\"title\":\"예산 정하기\",\"from\":\"담다 사용 안내\",\"url\":\"x\"},"
            + "{\"n\":0,\"title\":\"틀림\",\"from\":\"\"},{\"n\":2,\"title\":\"" + "가".repeat(81) + "\",\"from\":\"\"}]}"));
        assertThat(client.ask(call(), () -> { })).isEqualTo(new ChatAnswer("a [1]", "answered", "d".repeat(32),
            List.of(new io.groo.damda.assistant.service.dto.ChatSource(1, "예산 정하기", "담다 사용 안내"))));

        agent.replyChat(Reply.json(200, "{\"answer\":\"a\",\"outcome\":\"answered\",\"conversation\":\""
            + "d".repeat(32) + "\",\"sources\":\"[1] 예산\"}"));
        assertThat(client.ask(call(), () -> { })).isEqualTo(new ChatAnswer("a", "answered", "d".repeat(32), List.of()));
    }
}
