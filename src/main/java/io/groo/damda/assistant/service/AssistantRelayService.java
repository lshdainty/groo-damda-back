package io.groo.damda.assistant.service;

import io.groo.core.exception.BusinessException;
import io.groo.core.time.UserClock;
import io.groo.damda.assistant.client.AgentContract;
import io.groo.damda.assistant.client.AgentRelayClient;
import io.groo.damda.assistant.client.AgentRelayClient.UpstreamStream;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.RelayGrant;
import io.groo.damda.assistant.service.dto.ChatAnswer;
import io.groo.damda.assistant.service.dto.OutgoingCall;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.security.jwt.JwtTokenProvider;
import io.groo.damda.security.principal.JwtClaimsPrincipal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

/**
 * 챗봇 중계(담다 챗봇 13-②) — 손님은 백엔드만 부르고, 백엔드가 확인한 뒤 안쪽 망의 챗봇을 부른다(사용자 결정 1).
 *
 * <p><b>중계 전에 차례로</b>(각각 닫힌 코드 하나): 로그인(필터 — 그리고 여기서 세션이 있는 access 토큰만) →
 * 기능 켜짐(ASSIST_001) → 게이트(ASSIST_002) → 사람의 스위치와 동의(ASSIST_003) → 키 있음(key_missing ·
 * 거절된 키는 key_invalid) → 본문 모양(not_json · too_large · bad_json · unknown_field · bad_question ·
 * bad_conversation) → 동시 자리(ASSIST_011). 그 뒤에야 대리 표를 만들고 키를 풀어 챗봇을 부른다.
 *
 * <p><b>대리 표로 대리 표를 만들 수 없다</b> — 이 문들은 access 토큰만 받는다(임베드 · 대리 표 · API 토큰 거절).
 * 필터가 대리 표를 GET 일곱 밖에서 인증하지 않으니 여기까지 오지도 않지만, 한 번 더 본다.
 *
 * <p>대리 표 · 키 · 사람 표는 요청 하나에만 쓰고 쥐고 있지 않는다. 로그 · 예외 · 응답에 싣지 않는다.
 */
@Slf4j
@Service
public class AssistantRelayService {

    /** 사용자 시간대가 약속의 모양(IANA 이름) 밖일 때 — UserClock 의 서비스 기준과 같다. */
    private static final String FALLBACK_ZONE = "Asia/Seoul";

    /** 본문 읽기 — 같은 칸 두 번 · 뒤에 남은 글을 거절한다. 공유 ObjectMapper 를 바꾸지 않으려고 따로 둔다. */
    private static final ObjectMapper STRICT = JsonMapper.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .build();

    private final AssistantAccessService access;
    private final AssistantSettingService settings;
    private final AssistantCallerIds callerIds;
    private final AgentRelayClient client;
    private final JwtTokenProvider tokens;
    private final UserClock userClock;
    private final RelaySlots slots;
    private final AssistantProperties properties;
    private final SseRelay sseRelay;
    private final Clock clock;

    public AssistantRelayService(AssistantAccessService access, AssistantSettingService settings,
                                 AssistantCallerIds callerIds, AgentRelayClient client, JwtTokenProvider tokens,
                                 UserClock userClock, RelaySlots slots, AssistantProperties properties,
                                 ObjectMapper objectMapper, Clock clock) {
        this.access = access;
        this.settings = settings;
        this.callerIds = callerIds;
        this.client = client;
        this.tokens = tokens;
        this.userClock = userClock;
        this.slots = slots;
        this.properties = properties;
        this.sseRelay = new SseRelay(objectMapper, clock);
        this.clock = clock;
    }

    /** 묻기 — 한 번에 답. */
    public ChatAnswer chat(JwtClaimsPrincipal principal, String contentType, InputStream body) {
        Prepared prepared = prepare(principal, contentType, body);
        Long userRowId = principal.userRowId();
        acquire(userRowId);
        try {
            return client.ask(prepared.call(), () -> markRejected(userRowId));
        } finally {
            slots.release(userRowId);
        }
    }

    /** 흘려 묻기를 연다. 시작 전의 거절은 묻기와 같은 닫힌 코드. 연 것은 반드시 닫는다(try-with-resources). */
    public OpenedRelay openStream(JwtClaimsPrincipal principal, String contentType, InputStream body) {
        Prepared prepared = prepare(principal, contentType, body);
        Long userRowId = principal.userRowId();
        acquire(userRowId);
        try {
            UpstreamStream upstream = client.openStream(prepared.call(), () -> markRejected(userRowId));
            return new OpenedRelay(upstream, userRowId, clock.instant().plus(properties.getRequestTimeout()));
        } catch (RuntimeException e) {
            slots.release(userRowId);
            throw e;
        }
    }

    /** 연 흘려보내기를 손님에게 흘린다. 끝나면(어떤 까닭이든) 위쪽을 닫는다. */
    public SseRelay.End pump(OpenedRelay opened, OutputStream downstream) {
        try {
            SseRelay.End end = sseRelay.pump(opened.upstream().body(), downstream, opened.deadline(), code -> {
                if ("key_invalid".equals(code)) {
                    markRejected(opened.userRowId());
                }
            });
            if (end != SseRelay.End.FINISHED) {
                log.info("챗봇 흘려보내기가 끝났다: end={}", end);
            }
            return end;
        } finally {
            opened.close();
        }
    }

    /** 대화 지우기 — 챗봇은 언제나 204. 스위치 · 키는 보지 않는다(꺼진 뒤에도 지울 수 있게). */
    public void forget(JwtClaimsPrincipal principal, String conversation) {
        requireAccessToken(principal);
        access.requireUsable();
        if (conversation == null || !AgentContract.CONVERSATION_SHAPE.matcher(conversation).matches()) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_CONVERSATION);
        }
        client.forget(callerIds.of(principal.userRowId()), conversation);
    }

    // ── 준비 ──

    record Prepared(OutgoingCall call) {
    }

    private Prepared prepare(JwtClaimsPrincipal principal, String contentType, InputStream body) {
        requireAccessToken(principal);
        Long userRowId = principal.userRowId();
        access.requireUsable();
        access.requireOpen(userRowId);
        RelayGrant grant = settings.grantFor(userRowId);
        byte[] rebuilt = rebuildBody(contentType, body);
        OutgoingCall call = new OutgoingCall(
            callerIds.of(userRowId),
            zoneOf(userRowId),
            // 답의 언어 — 화면이 보낸 Accept-Language 를 core 의 리졸버가 고른 것(손님의 X-Damda-Language 는 옮기지 않는다)
            AgentContract.languageOf(LocaleContextHolder.getLocale()),
            tokens.createAgentToken(principal),
            grant.key(),
            grant.dailyCostLimit(),
            rebuilt);
        return new Prepared(call);
    }

    /** 키를 "확인 안 됨"으로 — 실패해도 중계의 답(닫힌 코드 · 흘려보내기)을 가리지 않는다. 원인 글은 싣지 않는다. */
    private void markRejected(Long userRowId) {
        try {
            settings.markKeyRejected(userRowId);
        } catch (RuntimeException e) {
            log.error("챗봇 키를 '확인 안 됨'으로 돌리지 못했다 (userRowId={}): {}", userRowId, e.getClass().getSimpleName());
        }
    }

    private void acquire(Long userRowId) {
        if (!slots.tryAcquire(userRowId)) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_TOO_MANY_RELAYS);
        }
    }

    /** 세션이 있는 access 토큰만 — 임베드 · 대리 표 · API 토큰 · 세션 없는 옛 토큰은 거절. */
    static void requireAccessToken(JwtClaimsPrincipal principal) {
        if (principal == null || principal.userRowId() == null) {
            throw new BusinessException(DeskErrorCode.AUTH_INVALID_TOKEN);
        }
        if (!principal.isAccess() || !principal.hasSession()) {
            throw new BusinessException(DeskErrorCode.AUTH_ACCESS_DENIED);
        }
    }

    private String zoneOf(Long userRowId) {
        String id = userClock.zoneOf(userRowId).getId();
        return AgentContract.TIMEZONE_SHAPE.matcher(id).matches() ? id : FALLBACK_ZONE;
    }

    /**
     * 손님의 본문을 읽어 약속의 두 칸만으로 <b>다시 짓는다</b>. 모양이 어긋나면 챗봇과 같은 코드로 거절한다.
     * 받은 값 · 칸 이름은 예외에 싣지 않는다.
     */
    static byte[] rebuildBody(String contentType, InputStream body) {
        if (!isJson(contentType)) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_NOT_JSON);
        }
        byte[] raw;
        try {
            raw = body.readNBytes(AgentContract.BODY_MAX_BYTES + 1);
        } catch (IOException e) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_JSON);
        }
        if (raw.length > AgentContract.BODY_MAX_BYTES) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_TOO_LARGE);
        }
        JsonNode node;
        try {
            node = STRICT.readTree(new String(raw, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_JSON);
        }
        if (node == null || !node.isObject()) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_JSON);
        }
        for (var entry : node.properties()) {
            if (!AgentContract.BODY_FIELDS.contains(entry.getKey())) {
                throw new BusinessException(DeskErrorCode.ASSISTANT_UNKNOWN_FIELD);
            }
        }
        JsonNode question = node.get("question");
        if (question == null || !question.isString() || question.asString().isBlank()) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_QUESTION);
        }
        ObjectNode out = STRICT.createObjectNode();
        out.put("question", question.asString());
        JsonNode conversation = node.get("conversation");
        if (conversation != null && !conversation.isNull()) {
            if (!conversation.isString() || !AgentContract.CONVERSATION_SHAPE.matcher(conversation.asString()).matches()) {
                throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_CONVERSATION);
            }
            out.put("conversation", conversation.asString());
        }
        return STRICT.writeValueAsBytes(out);
    }

    /** {@code application/json} (+ {@code charset=utf-8} 만). */
    static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        String[] parts = contentType.toLowerCase(Locale.ROOT).split(";");
        if (!parts[0].strip().equals("application/json")) {
            return false;
        }
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i].strip().replace("\"", "");
            if (!p.isEmpty() && !p.equals("charset=utf-8")) {
                return false;
            }
        }
        return true;
    }

    /** 열린 흘려보내기 하나 — 닫으면 위쪽 연결을 끊고 자리를 돌려준다(여러 번 닫아도 한 번). */
    public final class OpenedRelay implements AutoCloseable {
        private final UpstreamStream upstream;
        private final Long userRowId;
        private final Instant deadline;
        private boolean closed;

        OpenedRelay(UpstreamStream upstream, Long userRowId, Instant deadline) {
            this.upstream = upstream;
            this.userRowId = userRowId;
            this.deadline = deadline;
        }

        UpstreamStream upstream() {
            return upstream;
        }

        Long userRowId() {
            return userRowId;
        }

        Instant deadline() {
            return deadline;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                upstream.close();
            } finally {
                slots.release(userRowId);
            }
        }
    }
}
