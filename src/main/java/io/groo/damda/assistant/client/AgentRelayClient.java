package io.groo.damda.assistant.client;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.dto.ChatAnswer;
import io.groo.damda.assistant.service.dto.OutgoingCall;
import io.groo.damda.common.exception.DeskErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.Locale;

/**
 * 챗봇으로 가는 HTTP(담다 챗봇 13-②). 문 셋: 묻기 · 흘려 묻기 · 지우기.
 *
 * <p><b>나가는 요청은 새로 짓는다.</b> 손님의 요청에서 옮기는 것은 없다 — 머리말은 {@link OutgoingCall} 의 값으로만,
 * 본문은 서비스가 다시 지은 것만. 그래서 손님이 보낸 {@code X-Damda-*} · {@code Authorization} · 쿠키가 챗봇으로 가는
 * 길이 없다.
 *
 * <p><b>받은 것은 허용 목록으로만 넘긴다.</b> 묻기의 200 은 answer · outcome · conversation 셋만 골라 모양을 보고,
 * 없어도 되는 sources(근거 목록, 13-④-b)는 {@link AgentContract#sourcesOf} 로 다시 본 것만 싣는다.
 * 오류는 {@code {"error": 코드}} 의 코드만 읽어 {@link AgentContract#PASSED_THROUGH} 면 같은 코드 · 상태로,
 * 아니면 {@code ASSIST_009} 로 접는다. 챗봇의 글(문장 · 본문)은 예외 · 로그 · 손님 어디에도 옮기지 않는다.
 */
@Slf4j
@Component
public class AgentRelayClient {

    /** 묻기 응답 본문의 상한 — 답 글(막는 층이 지난 것)에 비해 넉넉하다. 넘으면 모양이 어긋난 것으로 본다. */
    static final int ANSWER_MAX_BYTES = 256 * 1024;
    /** 오류 응답 본문은 코드 하나만 읽는다. */
    static final int ERROR_MAX_BYTES = 4 * 1024;

    private final HttpClient http;
    private final AssistantProperties properties;
    private final ObjectMapper objectMapper;

    public AgentRelayClient(@Qualifier("assistantAgentHttpClient") HttpClient http,
                            AssistantProperties properties,
                            ObjectMapper objectMapper) {
        this.http = http;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** 묻기. 200 이면 허용 목록의 셋, 아니면 닫힌 코드의 {@link BusinessException}. {@code keyRejected} 는 key_invalid 일 때 불린다. */
    public ChatAnswer ask(OutgoingCall call, Runnable keyRejected) {
        HttpResponse<InputStream> response = send(post(AgentContract.CHAT_PATH, call, "application/json"));
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw refusal(response.statusCode(), readCapped(body, ERROR_MAX_BYTES), keyRejected);
            }
            byte[] raw = readCapped(body, ANSWER_MAX_BYTES);
            if (raw == null) {
                throw folded("answer_too_large", response.statusCode());
            }
            return answerOf(raw);
        } catch (IOException e) {
            throw folded("answer_read", -1);
        }
    }

    /**
     * 흘려 묻기를 연다. 200 + {@code text/event-stream} 이면 열린 스트림(닫으면 챗봇 쪽 연결도 끊는다), 시작 전의
     * 거절은 묻기와 같은 닫힌 코드.
     */
    public UpstreamStream openStream(OutgoingCall call, Runnable keyRejected) {
        HttpResponse<InputStream> response = send(post(AgentContract.STREAM_PATH, call, "text/event-stream"));
        InputStream body = response.body();
        try {
            if (response.statusCode() != 200) {
                try (body) {
                    throw refusal(response.statusCode(), readCapped(body, ERROR_MAX_BYTES), keyRejected);
                }
            }
            String type = response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
            if (!type.startsWith("text/event-stream")) {
                body.close();
                throw folded("stream_type", response.statusCode());
            }
            return new UpstreamStream(body);
        } catch (IOException e) {
            closeQuietly(body);
            throw folded("stream_open", -1);
        }
    }

    /** 지우기. 챗봇은 언제나 204 — 그 밖은 접는다. */
    public void forget(String callerId, String conversation) {
        HttpRequest request = base(AgentContract.CHAT_PATH + "/" + conversation)
            .header(AgentContract.CALLER_HEADER, callerId)
            .DELETE()
            .build();
        HttpResponse<InputStream> response = send(request);
        try (InputStream body = response.body()) {
            if (response.statusCode() != 204) {
                throw refusal(response.statusCode(), readCapped(body, ERROR_MAX_BYTES), () -> { });
            }
        } catch (IOException e) {
            throw folded("forget_read", -1);
        }
    }

    // ── 요청 짓기 ──

    private HttpRequest.Builder base(String path) {
        return HttpRequest.newBuilder(URI.create(properties.agentBase() + path))
            .timeout(properties.getRequestTimeout())
            .header("Authorization", "Bearer " + properties.getServiceSecret());
    }

    private HttpRequest post(String path, OutgoingCall call, String accept) {
        requireShape(call);
        HttpRequest.Builder builder = base(path);
        if (call.screen() != null) {
            // 화면을 모르면 머리말 자체를 붙이지 않는다(챗봇은 지금처럼 답한다)
            builder.header(AgentContract.SCREEN_HEADER, call.screen());
        }
        return builder
            .header("Content-Type", "application/json")
            .header("Accept", accept)
            .header(AgentContract.CALLER_HEADER, call.callerId())
            .header(AgentContract.TIMEZONE_HEADER, call.timezone())
            .header(AgentContract.LANGUAGE_HEADER, call.language())
            .header(AgentContract.DATA_TOKEN_HEADER, call.dataToken())
            .header(AgentContract.MODEL_KEY_HEADER, call.modelKey().reveal())
            .header(AgentContract.DAILY_COST_HEADER, call.dailyCost().setScale(2).toPlainString())
            .POST(HttpRequest.BodyPublishers.ofByteArray(call.body()))
            .build();
    }

    /** 우리가 만든 값이 챗봇의 모양 안인가 — 아니면 보내지 않는다(보내 봐야 bad_caller). 어느 칸인지도 싣지 않는다. */
    private static void requireShape(OutgoingCall call) {
        boolean ok = AgentContract.CALLER_SHAPE.matcher(call.callerId()).matches()
            && AgentContract.TIMEZONE_SHAPE.matcher(call.timezone()).matches()
            && AgentContract.LANGUAGES.contains(call.language())
            && (call.screen() == null || AgentContract.SCREENS.contains(call.screen()))
            && AgentContract.DATA_TOKEN_SHAPE.matcher(call.dataToken()).matches()
            && AgentContract.MODEL_KEY_SHAPE.matcher(call.modelKey().reveal()).matches()
            && AgentContract.DAILY_COST_SHAPE.matcher(call.dailyCost().setScale(2).toPlainString()).matches();
        if (!ok) {
            throw folded("outgoing_shape", -1);
        }
    }

    private HttpResponse<InputStream> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException e) {
            log.warn("챗봇 중계 시간 초과");
            throw new BusinessException(DeskErrorCode.ASSISTANT_RELAY_TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw folded("interrupted", -1);
        } catch (IOException e) {
            // 예외 글은 싣지 않는다(주소 · 머리말이 들어 있을 수 있다) — 종류만
            log.warn("챗봇에 닿지 못했다: {}", e.getClass().getSimpleName());
            throw new BusinessException(DeskErrorCode.ASSISTANT_RELAY_FAILED);
        }
    }

    // ── 받은 것 읽기 ──

    private ChatAnswer answerOf(byte[] raw) {
        JsonNode node;
        try {
            node = objectMapper.readTree(raw);
        } catch (RuntimeException e) {
            throw folded("answer_json", 200);
        }
        if (node == null || !node.isObject()) {
            throw folded("answer_shape", 200);
        }
        JsonNode answer = node.get("answer");
        JsonNode outcome = node.get("outcome");
        JsonNode conversation = node.get("conversation");
        if (answer == null || !answer.isString()
                || outcome == null || !outcome.isString() || !AgentContract.OUTCOMES.contains(outcome.asString())
                || conversation == null || !conversation.isString()
                || !AgentContract.CONVERSATION_SHAPE.matcher(conversation.asString()).matches()) {
            throw folded("answer_shape", 200);
        }
        // 근거 목록(13-④-b)은 없어도 되는 칸 — 없거나 모양이 틀리면 빈 목록 · 틀린 줄만 뺀다(답은 그대로 넘긴다)
        return new ChatAnswer(answer.asString(), outcome.asString(), conversation.asString(),
            AgentContract.sourcesOf(node.get("sources")));
    }

    /** 챗봇의 거절 → 닫힌 코드. 코드 · 상태가 표와 맞으면 그대로, 아니면 접는다. */
    BusinessException refusal(int status, byte[] raw, Runnable keyRejected) {
        String code = codeOf(raw);
        DeskErrorCode passed = code == null ? null : AgentContract.PASSED_THROUGH.get(code);
        if (passed != null && passed.getHttpStatus().value() == status) {
            if (passed == DeskErrorCode.ASSISTANT_KEY_INVALID) {
                keyRejected.run();
            }
            log.info("챗봇이 거절했다: status={}, code={}", status, code);
            return new BusinessException(passed);
        }
        // 접는다. 코드는 닫힌 묶음일 때만 로그에 남긴다(챗봇이 보낸 글자를 옮기지 않는다)
        String shown = code != null && (AgentContract.FOLDED.contains(code) || AgentContract.PASSED_THROUGH.containsKey(code))
            ? code : "other";
        return folded(shown, status);
    }

    private String codeOf(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            JsonNode error = node == null ? null : node.get("error");
            return error != null && error.isString() ? error.asString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static BusinessException folded(String why, int status) {
        log.warn("챗봇 중계를 접었다: why={}, status={}", why, status);
        return new BusinessException(DeskErrorCode.ASSISTANT_RELAY_FAILED);
    }

    /** 상한까지 읽는다. 넘으면 null. */
    static byte[] readCapped(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            total += n;
            if (total > max) {
                return null;
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static void closeQuietly(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
            // 닫기 실패는 할 일이 없다
        }
    }

    /** 열린 흘려보내기. 닫으면 챗봇 쪽 연결이 끊긴다(남은 본문을 읽지 않는다). 여러 번 닫아도 된다. */
    public static final class UpstreamStream implements Closeable {
        private final InputStream body;
        private volatile boolean closed;

        public UpstreamStream(InputStream body) {
            this.body = body;
        }

        public InputStream body() {
            return body;
        }

        public boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                closeQuietly(body);
            }
        }
    }
}
