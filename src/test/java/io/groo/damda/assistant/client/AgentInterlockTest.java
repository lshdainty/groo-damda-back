package io.groo.damda.assistant.client;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.config.AssistantHttpConfig;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.SseRelay;
import io.groo.damda.assistant.service.dto.ChatAnswer;
import io.groo.damda.assistant.service.dto.ModelKey;
import io.groo.damda.assistant.service.dto.OutgoingCall;
import io.groo.damda.common.exception.DeskErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 맞물림(손으로만 돌린다) — 챗봇 레포의 <b>진짜 서비스 방식 앱</b>(가짜 모델 서버와 함께 루프백에 띄운 것)에 백엔드의 중계
 * 클라이언트가 만든 요청을 실제로 보낸다. 챗봇이 서비스 비밀 · 머리말 모양 · 본문을 받아들이고 약속의 모양으로 답하는지 본다.
 * 진짜 모델 · Anthropic 호출 0번(모델 주소는 챗봇의 가짜 모델 서버).
 *
 * <p>CI 에서는 돌지 않는다({@code DAMDA_AGENT_INTERLOCK_URL} · {@code DAMDA_AGENT_INTERLOCK_SECRET} 이 있을 때만).
 */
@EnabledIfEnvironmentVariable(named = "DAMDA_AGENT_INTERLOCK_URL", matches = "http://127\\.0\\.0\\.1:\\d+")
class AgentInterlockTest {

    static final ModelKey KEY = ModelKey.parse(System.getenv().getOrDefault("DAMDA_AGENT_INTERLOCK_KEY",
        "sk-ant-interlockMARK-" + "k".repeat(30)));

    private AgentRelayClient client;
    private AssistantProperties properties;

    @BeforeEach
    void setUp() {
        properties = new AssistantProperties();
        properties.setEnabled(true);
        properties.setAgentUrl(System.getenv("DAMDA_AGENT_INTERLOCK_URL"));
        properties.setServiceSecret(System.getenv("DAMDA_AGENT_INTERLOCK_SECRET"));
        properties.setRequestTimeout(Duration.ofSeconds(30));
        client = new AgentRelayClient(new AssistantHttpConfig().assistantAgentHttpClient(properties), properties,
            JsonMapper.builder().build());
    }

    private static OutgoingCall call(String body) {
        return new OutgoingCall("interlock_caller_" + "a".repeat(20), "Asia/Seoul", "ko", null,
            "eyJhbGciOiJIUzI1NiJ9.interlock.signature", KEY, new BigDecimal("0.30"),
            body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("묻기 → 지우기 — 챗봇이 받아들이고 answer · outcome · conversation 셋으로 답한다")
    void askAndForget() {
        ChatAnswer first = client.ask(call("{\"question\":\"안녕하세요\"}"), () -> { });
        assertThat(first.outcome()).isIn(AgentContract.OUTCOMES);
        assertThat(AgentContract.CONVERSATION_SHAPE.matcher(first.conversation()).matches()).isTrue();
        System.out.println("[맞물림] ask outcome=" + first.outcome() + " answerChars=" + first.answer().length());

        ChatAnswer second = client.ask(call("{\"question\":\"이어서\",\"conversation\":\"" + first.conversation() + "\"}"), () -> { });
        assertThat(second.conversation()).isEqualTo(first.conversation());

        client.forget("interlock_caller_" + "a".repeat(20), first.conversation());
        assertThatThrownBy(() -> client.ask(call("{\"question\":\"또\",\"conversation\":\"" + first.conversation() + "\"}"), () -> { }))
            .isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION));
    }

    @Test
    @DisplayName("흘려 묻기 — 이벤트 넷 안에서 answer · done 까지(바이트 그대로)")
    void stream() {
        try (AgentRelayClient.UpstreamStream upstream = client.openStream(call("{\"question\":\"안녕하세요\"}"), () -> { })) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            SseRelay.End end = new SseRelay(JsonMapper.builder().build(), Clock.systemUTC())
                .pump(upstream.body(), out, Instant.now().plusSeconds(30), code -> { });
            String text = out.toString(StandardCharsets.UTF_8);
            System.out.println("[맞물림] stream end=" + end + " events=" + text.lines().filter(l -> l.startsWith("event:")).toList());
            assertThat(end).isEqualTo(SseRelay.End.FINISHED);
            assertThat(text).contains("event: progress").contains("event: answer").contains("event: done");
        }
    }

    @Test
    @DisplayName("서비스 비밀이 틀리면 챗봇은 unauthorized — 백엔드는 ASSIST_009 로 접는다")
    void wrongSecret() {
        properties.setServiceSecret("w".repeat(40));

        assertThatThrownBy(() -> client.ask(call("{\"question\":\"q\"}"), () -> { }))
            .isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(DeskErrorCode.ASSISTANT_RELAY_FAILED));
    }

    @Test
    @DisplayName("본문 칸을 더하면 챗봇은 unknown_field — 백엔드가 먼저 막지만 챗봇도 막는다(접힘)")
    void unknownFieldAtAgent() {
        assertThatThrownBy(() -> client.ask(call("{\"question\":\"q\",\"model\":\"x\"}"), () -> { }))
            .isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(DeskErrorCode.ASSISTANT_RELAY_FAILED));
    }
}
