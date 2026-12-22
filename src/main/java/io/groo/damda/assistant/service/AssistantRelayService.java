package io.groo.damda.assistant.service;

import io.groo.core.exception.BusinessException;
import io.groo.core.time.UserClock;
import io.groo.damda.assistant.client.AgentContract;
import io.groo.damda.assistant.client.AgentRelayClient;
import io.groo.damda.assistant.client.AgentRelayClient.UpstreamStream;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.PastTurn;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.Thread;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.TurnRecord;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.RelayGrant;
import io.groo.damda.assistant.service.dto.ChatAnswer;
import io.groo.damda.assistant.service.dto.ChatSource;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * 챗봇 중계(담다 챗봇 13-②) — 손님은 백엔드만 부르고, 백엔드가 확인한 뒤 안쪽 망의 챗봇을 부른다(사용자 결정 1).
 *
 * <p><b>중계 전에 차례로</b>(각각 닫힌 코드 하나): 로그인(필터 — 그리고 여기서 세션이 있는 access 토큰만) →
 * 기능 켜짐(ASSIST_001) → 게이트(ASSIST_002) → 사람의 스위치와 동의(ASSIST_003) → 동의의 판(ASSIST_012) → 키 있음
 * (key_missing · 거절된 키는 key_invalid) → 본문 모양(not_json · too_large · bad_json · unknown_field · bad_question ·
 * bad_conversation) → 이어 묻는 대화(unknown_conversation · 닫힘 ASSIST_013) → 동시 자리(ASSIST_011) → 같은 대화의 자리(conversation_busy). 그 뒤에야 대리
 * 표를 만들고 키를 풀어 챗봇을 부른다.
 *
 * <p><b>대화 이력(13-④-h)</b>: 손님 ↔ 백엔드의 {@code conversation} 은 백엔드의 대화 표시다. 백엔드가 그것을 챗봇의 대화
 * id 로 바꿔 넘기고, 답의 {@code conversation} 도 백엔드의 것으로 바꿔 돌려준다(흘려보내기는 answer 이벤트를 허용 목록의
 * 네 칸으로 다시 짓는다 — 근거 목록 {@code sources} 는 다시 본 것, 13-④-b). 챗봇 ↔ 백엔드의 약속은 그대로다. 답이 온 턴은 {@link AssistantHistoryService} 가 적는다 — 한 번에 답하는
 * 문과 흘려보내기가 같은 {@link #keep} 을 지나고, 저장 실패는 답을 막지 않는다(예외 이름만 로그).
 *
 * <p><b>이어 묻기를 다시 심는 길(2026-12-22)</b>: 챗봇의 대화 기억은 프로세스 안 · 30분이다. 이어 묻는 대화에 챗봇 id 가
 * 없거나 마지막 턴 뒤 30분이 지났으면 처음부터 DB 의 최근 answered 턴(≤ 4쌍)을 {@code history} 로 실어 보낸다
 * ({@link #seedBody} — {@code conversation} 칸 없음, 챗봇이 새 대화를 열고 새 id 를 준다). 아니면 지금 길({@code conversation}
 * = 챗봇 id). 지금 길에서 챗봇이 그 대화를 더 잇지 못한다고 하면(unknown_conversation — 재배포 직후 · conversation_full —
 * 챗봇 안쪽 셈이 먼저 찼다) 대화를 닫지 않고 그 자리에서 <b>한 번만</b> 다시 심는 길로 보낸다. 다시 보낸 것도 대화 오류면
 * ASSIST_013. 흘려보내기는 손님에게 한 바이트도 나가기 전(시작 전 거절)에만 다시 보낸다. 사람에게 보이는 닫힘은 백엔드의
 * 20턴 하나다.
 *
 * <p><b>대리 표로 대리 표를 만들 수 없다</b> — 이 문들은 access 토큰만 받는다(임베드 · 대리 표 · API 토큰 거절).
 *
 * <p>대리 표 · 키 · 사람 표 · 챗봇 대화 id · 질문 · 답은 요청 하나에만 쓰고 쥐고 있지 않는다. 로그 · 예외 · 응답에 싣지 않는다.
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
    private final AssistantHistoryService history;
    private final AssistantCallerIds callerIds;
    private final AgentRelayClient client;
    private final JwtTokenProvider tokens;
    private final UserClock userClock;
    private final RelaySlots slots;
    private final AssistantProperties properties;
    private final SseRelay sseRelay;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AssistantRelayService(AssistantAccessService access, AssistantSettingService settings,
                                 AssistantHistoryService history, AssistantCallerIds callerIds,
                                 AgentRelayClient client, JwtTokenProvider tokens, UserClock userClock,
                                 RelaySlots slots, AssistantProperties properties, ObjectMapper objectMapper,
                                 Clock clock) {
        this.access = access;
        this.settings = settings;
        this.history = history;
        this.callerIds = callerIds;
        this.client = client;
        this.tokens = tokens;
        this.userClock = userClock;
        this.slots = slots;
        this.properties = properties;
        this.sseRelay = new SseRelay(objectMapper, clock);
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 묻기 — 한 번에 답. 돌려주는 conversation 은 백엔드의 대화 표시다.
     * {@code screen} 은 컨트롤러가 {@link AgentContract#screenOf} 로 가린 화면 낱말(모르면 null) — 저장하지 않는다.
     */
    public ChatAnswer chat(JwtClaimsPrincipal principal, String screen, String contentType, InputStream body) {
        Prepared prepared = prepare(principal, screen, contentType, body);
        Long userRowId = principal.userRowId();
        acquire(prepared);
        ChatAnswer answer;
        try {
            answer = continuing(prepared, call -> client.ask(call, () -> markRejected(userRowId)));
        } finally {
            release(prepared);
        }
        String publicId = prepared.publicId();
        keep(prepared, answer.answer(), answer.outcome(), answer.conversation(), answer.sources());
        return new ChatAnswer(answer.answer(), answer.outcome(), publicId, answer.sources());
    }

    /** 흘려 묻기를 연다. 시작 전의 거절은 묻기와 같은 닫힌 코드. 연 것은 반드시 닫는다(try-with-resources). */
    public OpenedRelay openStream(JwtClaimsPrincipal principal, String screen, String contentType, InputStream body) {
        Prepared prepared = prepare(principal, screen, contentType, body);
        Long userRowId = principal.userRowId();
        acquire(prepared);
        try {
            UpstreamStream upstream = continuing(prepared,
                call -> client.openStream(call, () -> markRejected(userRowId)));
            return new OpenedRelay(upstream, prepared, clock.instant().plus(properties.getRequestTimeout()));
        } catch (RuntimeException e) {
            release(prepared);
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
            }, new Tap(opened.prepared()));
            if (end != SseRelay.End.FINISHED) {
                log.info("챗봇 흘려보내기가 끝났다: end={}", end);
            }
            return end;
        } finally {
            opened.close();
        }
    }

    /**
     * 대화 하나를 지운다(13-④-h) — 백엔드 행을 지우고, 챗봇 기억이 살아 있을 수 있으면 챗봇의 지우기도 부른다.
     * 챗봇이 죽어 있어도 백엔드 지우기는 된다(챗봇 기억은 30분 뒤 스스로 사라진다). 없든 남의 것이든 같은 결과.
     */
    public void deleteConversation(JwtClaimsPrincipal principal, String publicId) {
        requireAccessToken(principal);
        access.requireUsable();
        Long userRowId = principal.userRowId();
        String live = history.delete(userRowId, publicId);
        if (live != null) {
            forgetQuietly(userRowId, live);
        }
    }

    /** 대화를 전부 지운다. 챗봇 기억이 살아 있을 수 있는 대화마다 챗봇의 지우기를 부른다(실패해도 백엔드 쪽은 지운다). */
    public void deleteAllConversations(JwtClaimsPrincipal principal) {
        requireAccessToken(principal);
        access.requireUsable();
        Long userRowId = principal.userRowId();
        List<String> live = history.deleteAll(userRowId);
        live.forEach(agentId -> forgetQuietly(userRowId, agentId));
    }

    /** 이력 읽기의 차례 — 로그인(세션이 있는 access 토큰) → 기능 켜짐. 스위치 · 동의의 판 · 게이트와 무관하다(H8 · H9). */
    public Long historyReader(JwtClaimsPrincipal principal) {
        requireAccessToken(principal);
        access.requireUsable();
        return principal.userRowId();
    }

    // ── 준비 ──

    /**
     * 요청 하나의 재료. thread 가 null 이면 새 대화이고, publicId 는 그때 미리 만든 표시다(답과 함께 손님에게 간다).
     * {@code toString} 은 값을 내지 않는다(질문 · 대화 표시가 로그에 실리지 않게).
     */
    record Prepared(OutgoingCall call, Long userRowId, String question, Thread thread, String publicId,
                    String language, boolean seeded) {
        @Override
        public String toString() {
            return "Prepared[hidden]";
        }
    }

    /** 손님의 본문 두 칸 — 질문과 (있으면) 백엔드의 대화 표시. */
    record Body(String question, String conversation) {
        @Override
        public String toString() {
            return "Body[hidden]";
        }
    }

    private Prepared prepare(JwtClaimsPrincipal principal, String screen, String contentType, InputStream body) {
        requireAccessToken(principal);
        Long userRowId = principal.userRowId();
        access.requireUsable();
        access.requireOpen(userRowId);
        RelayGrant grant = settings.grantFor(userRowId);
        Body parsed = readBody(contentType, body);
        Thread thread = history.resolve(userRowId, parsed.conversation());
        String publicId = thread != null ? thread.publicId() : history.newPublicId();
        String language = AgentContract.languageOf(LocaleContextHolder.getLocale());
        OutgoingCall call = new OutgoingCall(
            callerIds.of(userRowId),
            zoneOf(userRowId),
            // 답의 언어 — 화면이 보낸 Accept-Language 를 core 의 리졸버가 고른 것(손님의 X-Damda-Language 는 옮기지 않는다)
            language,
            // 손님 화면 종류 — 닫힌 낱말만 싣는다(그 밖은 모름으로 접어 머리말을 보내지 않는다). TurnRecord 에는 넣지 않는다
            screen != null && AgentContract.SCREENS.contains(screen) ? screen : null,
            tokens.createAgentToken(principal),
            grant.key(),
            grant.dailyCostLimit(),
            // 새 대화 · 지금 길(챗봇 id) · 다시 심는 길(챗봇이 모를 대화) 가운데 하나
            thread == null || thread.agentId() != null
                ? agentBody(parsed.question(), thread == null ? null : thread.agentId())
                : seedBody(parsed.question(), history.recentTurns(thread)));
        boolean seeded = thread != null && thread.agentId() == null;
        return new Prepared(call, userRowId, parsed.question(), thread, publicId, language, seeded);
    }

    /**
     * 챗봇을 부른다. 저장된 대화를 지금 길로 보냈는데 챗봇이 "그 대화를 더 잇지 못한다"(unknown_conversation ·
     * conversation_full)고 하면 대화를 닫지 않고 한 번만 다시 심는 길로 보낸다. 다시 심은 것(처음부터든 다시 보낸 것이든)도
     * 대화 오류면 ASSIST_013. 새 대화의 거절 · 그 밖의 코드는 그대로.
     */
    private <T> T continuing(Prepared prepared, Function<OutgoingCall, T> call) {
        try {
            return call.apply(prepared.call());
        } catch (BusinessException e) {
            if (prepared.thread() == null || !forgotten(e)) {
                throw e;
            }
            if (prepared.seeded()) {
                throw new BusinessException(DeskErrorCode.ASSISTANT_CONVERSATION_CLOSED);
            }
        }
        log.info("챗봇이 이어 묻는 대화를 잊어 앞 턴을 다시 심어 보낸다");
        OutgoingCall again = prepared.call().withBody(seedBody(prepared.question(), history.recentTurns(prepared.thread())));
        try {
            return call.apply(again);
        } catch (BusinessException e) {
            if (forgotten(e)) {
                throw new BusinessException(DeskErrorCode.ASSISTANT_CONVERSATION_CLOSED);
            }
            throw e;
        }
    }

    /** 챗봇이 그 대화를 더 잇지 못한다는 거절인가. */
    private static boolean forgotten(BusinessException e) {
        return e.getErrorCode() == DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION
            || e.getErrorCode() == DeskErrorCode.ASSISTANT_CONVERSATION_FULL;
    }

    /**
     * 답이 온 턴을 적는다 — 두 문이 같은 길. 실패해도 답은 이미 나갔거나 나간다(예외 이름만 로그). 걸린 시간은 debug 로만.
     */
    void keep(Prepared prepared, String answer, String outcome, String agentId, List<ChatSource> sources) {
        long started = System.nanoTime();
        try {
            String result = history.record(prepared.userRowId(), prepared.thread(), prepared.publicId(),
                new TurnRecord(prepared.question(), answer, outcome, agentId, prepared.language(), sources));
            if (!"kept".equals(result)) {
                log.info("챗봇 턴을 이력에 남기지 않았다: why={}", result);
            }
        } catch (RuntimeException e) {
            log.error("챗봇 턴을 이력에 적지 못했다: {}", e.getClass().getSimpleName());
        } finally {
            log.debug("챗봇 턴 저장 {}µs", (System.nanoTime() - started) / 1_000);
        }
    }

    /**
     * 흘려보내기의 answer 이벤트를 쥐는 손 — 받은 칸을 다시 보고 이벤트를 새로 지어 넘기고, 넘긴 뒤에 적는다.
     *
     * <p>손님에게 가는 answer 이벤트는 허용 목록의 네 칸으로 다시 짓는다: answer · outcome 은 받은 그대로, conversation 은
     * 백엔드의 대화 표시(13-④-h), sources 는 {@link AgentContract#sourcesOf} 로 다시 본 목록(13-④-b — 언제나 배열).
     * 챗봇이 준 그 밖의 칸 · 바이트는 넘기지 않는다. 필수 셋의 모양이 어긋나면 넘기지 않는다(null).
     */
    private final class Tap implements SseRelay.AnswerTap {
        private final Prepared prepared;
        private String answer;
        private String outcome;
        private String agentId;
        private List<ChatSource> sources;

        Tap(Prepared prepared) {
            this.prepared = prepared;
        }

        @Override
        public byte[] rewrite(byte[] event, String data) {
            JsonNode node;
            try {
                node = objectMapper.readTree(data);
            } catch (RuntimeException e) {
                return null;
            }
            JsonNode a = node == null ? null : node.get("answer");
            JsonNode o = node == null ? null : node.get("outcome");
            JsonNode c = node == null ? null : node.get("conversation");
            if (a == null || !a.isString() || o == null || !o.isString()
                    || !AgentContract.OUTCOMES.contains(o.asString())
                    || c == null || !c.isString() || !AgentContract.CONVERSATION_SHAPE.matcher(c.asString()).matches()) {
                log.warn("챗봇 answer 이벤트의 모양이 어긋나 넘기지 않았다");
                return null;
            }
            if (a.asString().contains(c.asString())) {
                // 챗봇 대화 id 가 답 글에 든 이벤트는 넘기지 않는다(백엔드만 쥐는 값 — 13-④-h 의 바꿔 쓰기가 막던 길 그대로)
                log.warn("챗봇 answer 이벤트의 답 글에 대화 id 가 있어 넘기지 않았다");
                return null;
            }
            List<ChatSource> checked = AgentContract.sourcesOf(node.get("sources"));
            byte[] rebuilt = SseRelay.answerEvent(objectMapper, a.asString(), o.asString(), prepared.publicId(), checked);
            this.answer = a.asString();
            this.outcome = o.asString();
            this.agentId = c.asString();
            this.sources = checked;
            return rebuilt;
        }

        @Override
        public void kept() {
            if (answer != null) {
                keep(prepared, answer, outcome, agentId, sources);
                answer = null;
            }
        }
    }

    private void forgetQuietly(Long userRowId, String agentId) {
        try {
            client.forget(callerIds.of(userRowId), agentId);
        } catch (RuntimeException e) {
            log.warn("챗봇 대화 기억을 지우지 못했다(백엔드 이력은 지웠다): {}", e.getClass().getSimpleName());
        }
    }

    /** 키를 "확인 안 됨"으로 — 실패해도 중계의 답(닫힌 코드 · 흘려보내기)을 가리지 않는다. 원인 글은 싣지 않는다. */
    private void markRejected(Long userRowId) {
        try {
            settings.markKeyRejected(userRowId);
        } catch (RuntimeException e) {
            log.error("챗봇 키를 '확인 안 됨'으로 돌리지 못했다 (userRowId={}): {}", userRowId, e.getClass().getSimpleName());
        }
    }

    /**
     * 자리를 잡는다 — 사람당 · 전체(ASSIST_011), 그다음 이어 묻는 대화면 그 대화 행(conversation_busy). 대화 자리를 못 잡으면
     * 잡은 사람당 자리를 돌려준다(어느 쪽도 남지 않는다). 잡았으면 반드시 {@link #release} 한다.
     */
    private void acquire(Prepared prepared) {
        Long userRowId = prepared.userRowId();
        if (!slots.tryAcquire(userRowId)) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_TOO_MANY_RELAYS);
        }
        if (prepared.thread() != null && !slots.tryHoldConversation(prepared.thread().rowId())) {
            slots.release(userRowId);
            throw new BusinessException(DeskErrorCode.ASSISTANT_CONVERSATION_BUSY);
        }
    }

    /** {@link #acquire} 로 잡은 자리를 돌려준다 — 한 번에 답하는 문의 끝 · 흘려보내기의 시작 전 실패 · 흘려보내기 닫기가 모두 여기로. */
    private void release(Prepared prepared) {
        try {
            if (prepared.thread() != null) {
                slots.releaseConversation(prepared.thread().rowId());
            }
        } finally {
            slots.release(prepared.userRowId());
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
     * 손님의 본문을 읽는다 — 약속의 두 칸(question · conversation)만. 모양이 어긋나면 챗봇과 같은 코드로 거절한다.
     * conversation 은 백엔드의 대화 표시(모양은 이력 서비스가 본다). 받은 값 · 칸 이름은 예외에 싣지 않는다.
     */
    static Body readBody(String contentType, InputStream body) {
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
        JsonNode conversation = node.get("conversation");
        String publicId = null;
        if (conversation != null && !conversation.isNull()) {
            if (!conversation.isString()
                    || !AssistantHistoryService.PUBLIC_ID_SHAPE.matcher(conversation.asString()).matches()) {
                throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_CONVERSATION);
            }
            publicId = conversation.asString();
        }
        return new Body(question.asString(), publicId);
    }

    /** 챗봇에 보낼 본문 — 두 칸만 새로 짓는다. conversation 은 챗봇의 대화 id(이어 물을 때만). */
    static byte[] agentBody(String question, String agentConversationId) {
        ObjectNode out = STRICT.createObjectNode();
        out.put("question", question);
        if (agentConversationId != null) {
            out.put("conversation", agentConversationId);
        }
        return STRICT.writeValueAsBytes(out);
    }

    /**
     * 다시 심는 본문 — {@code {"question": 글, "history": [{"question": 글, "answer": 글}, …]}}, {@code conversation} 칸 없음.
     * {@code past} 는 오래된 것부터(많아야 {@link AgentContract#SEED_PAIRS_MAX} 개 — 넘으면 최근 것만). 직렬화한 본문이
     * {@link AgentContract#SEED_BODY_MAX_BYTES} 를 넘으면 오래된 쌍부터 뺀다. 쌍이 하나도 남지 않으면 {@code history} 칸
     * 없이 {@code question} 만(새 챗봇 대화). 쌍의 글은 거르지 않는다(챗봇이 다시 거른다).
     */
    static byte[] seedBody(String question, List<PastTurn> past) {
        List<PastTurn> kept = new ArrayList<>(
            past.subList(Math.max(0, past.size() - AgentContract.SEED_PAIRS_MAX), past.size()));
        while (!kept.isEmpty()) {
            ObjectNode out = STRICT.createObjectNode();
            out.put("question", question);
            ArrayNode pairs = out.putArray("history");
            for (PastTurn turn : kept) {
                pairs.addObject().put("question", turn.question()).put("answer", turn.answer());
            }
            byte[] bytes = STRICT.writeValueAsBytes(out);
            if (bytes.length <= AgentContract.SEED_BODY_MAX_BYTES) {
                return bytes;
            }
            kept.remove(0);
        }
        return agentBody(question, null);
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
        private final Prepared prepared;
        private final Instant deadline;
        private boolean closed;

        OpenedRelay(UpstreamStream upstream, Prepared prepared, Instant deadline) {
            this.upstream = upstream;
            this.prepared = prepared;
            this.deadline = deadline;
        }

        UpstreamStream upstream() {
            return upstream;
        }

        Prepared prepared() {
            return prepared;
        }

        Long userRowId() {
            return prepared.userRowId();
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
                release(prepared);
            }
        }
    }
}
