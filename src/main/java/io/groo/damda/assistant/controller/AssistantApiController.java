package io.groo.damda.assistant.controller;

import io.groo.core.controller.ApiResponse;
import io.groo.core.controller.dto.PageRequest;
import io.groo.core.controller.dto.PageResponse;
import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.client.AgentContract;
import io.groo.damda.assistant.controller.dto.AssistantApiDto.ChatResponse;
import io.groo.damda.assistant.controller.dto.AssistantApiDto.ConversationResponse;
import io.groo.damda.assistant.controller.dto.AssistantApiDto.ConversationSummaryResponse;
import io.groo.damda.assistant.controller.dto.AssistantApiDto.SettingsRequest;
import io.groo.damda.assistant.controller.dto.AssistantApiDto.StatusResponse;
import io.groo.damda.assistant.service.AssistantHistoryService;
import io.groo.damda.assistant.service.AssistantRelayService;
import io.groo.damda.assistant.service.AssistantSettingService;
import io.groo.damda.assistant.service.dto.ModelKey;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.security.principal.JwtClaimsPrincipal;
import io.groo.damda.security.principal.JwtUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 담다 챗봇(13-②) — 중계 문 셋과 사람의 설정 · 키 문.
 *
 * <ul>
 *   <li>{@code POST /api/v1/assistant/chat} — 한 번에 답</li>
 *   <li>{@code POST /api/v1/assistant/chat/stream} — 흘려보내기(SSE 를 바이트 그대로 중계)</li>
 *   <li>{@code GET /api/v1/assistant/conversations} — 대화 목록(13-④-h · 최근 순 · 페이지)</li>
 *   <li>{@code GET /api/v1/assistant/conversations/{id}} — 대화 하나(턴들)</li>
 *   <li>{@code DELETE /api/v1/assistant/conversations/{id}} · {@code DELETE …/conversations} — 하나 · 전부 지우기(언제나 같은 성공)</li>
 *   <li>{@code GET /api/v1/users/me/assistant} — 상태(키는 등록 여부 · 시각만)</li>
 *   <li>{@code PUT /api/v1/users/me/assistant/settings} — 켜기(첫 켜기는 동의와 같이) · 끄기 · 하루 상한</li>
 *   <li>{@code PUT /api/v1/users/me/assistant/key} · {@code DELETE …/key} — 키 넣기(확인 뒤 저장) · 지우기</li>
 * </ul>
 *
 * <p>두 접두사({@code /api/v1/assistant} · {@code /api/v1/users/me/assistant})는 요청 · 응답 본문 로그에서 경로째
 * 빠진다(질문 · 답 · 대화 id · 키가 Loki 로 가지 않게 — {@code RequestResponseLoggingFilter}). 키 · 중계 본문은
 * 스프링의 본문 변환을 거치지 않고 직접 읽는다 — 변환 실패의 예외 글에 본문 조각이 실리는 길을 두지 않는다.
 *
 * <p>이 문들은 세션이 있는 access 토큰만 받는다(대리 표 · 임베드 · API 토큰은 서비스가 거절한다).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AssistantApiController {

    private static final String ACCEL_BUFFERING_HEADER = "X-Accel-Buffering";

    /** 키 본문 — 같은 칸 두 번을 거절한다. 칸은 {@code apiKey} 하나. */
    private static final ObjectMapper STRICT = JsonMapper.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .build();
    private static final int KEY_BODY_MAX_BYTES = 2 * 1024;

    private final AssistantRelayService relayService;
    private final AssistantSettingService settingService;
    private final AssistantHistoryService historyService;
    private final StreamRejectionWriter rejectionWriter;

    @PostMapping("/assistant/chat")
    public ApiResponse<ChatResponse> chat(HttpServletRequest request) throws IOException {
        return ApiResponse.success(ChatResponse.from(
            relayService.chat(caller(), screenOf(request), request.getContentType(), request.getInputStream())));
    }

    /**
     * 흘려보내기. 시작 전의 거절은 묻기와 같은 JSON 오류(아직 아무것도 쓰지 않았다). 시작 뒤에는 챗봇의 이벤트만.
     * 요청 스레드가 끝까지 쥔다(비동기 디스패치 없음 — 기한은 서비스가 센다).
     */
    @PostMapping("/assistant/chat/stream")
    public void stream(HttpServletRequest request, HttpServletResponse response) throws IOException {
        AssistantRelayService.OpenedRelay opened;
        try {
            opened = relayService.openStream(caller(), screenOf(request), request.getContentType(),
                request.getInputStream());
        } catch (RuntimeException rejected) {
            // 시작 전 거절 — Accept 가 무엇이든(text/event-stream 단독 포함) 묻기와 같은 상태 · JSON 봉투로(까닭은 그 클래스 주석)
            rejectionWriter.write(request, response, rejected);
            return;
        }
        try (opened) {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType("text/event-stream;charset=UTF-8");
            response.setHeader("Cache-Control", "no-cache");
            // 엣지 nginx 의 버퍼링을 이 응답만 끈다(알림 SSE 선례, INF-18). 머리는 바깥으로 나가지 않는다.
            response.setHeader(ACCEL_BUFFERING_HEADER, "no");
            response.flushBuffer();
            relayService.pump(opened, response.getOutputStream());
        }
    }

    // ── 대화 이력(13-④-h). 로그인 → 기능 켜짐(ASSIST_001)만 본다 — 스위치 · 동의의 판 · 게이트와 무관하다(H8 · H9) ──

    @GetMapping("/assistant/conversations")
    public ApiResponse<PageResponse<ConversationSummaryResponse>> conversations(PageRequest pageRequest) {
        Long userRowId = relayService.historyReader(caller());
        return ApiResponse.success(PageResponse.of(
            historyService.list(userRowId, pageRequest.toPageable()), ConversationSummaryResponse::from));
    }

    @GetMapping("/assistant/conversations/{id}")
    public ApiResponse<ConversationResponse> conversation(@PathVariable String id) {
        Long userRowId = relayService.historyReader(caller());
        return ApiResponse.success(ConversationResponse.from(historyService.read(userRowId, id)));
    }

    @DeleteMapping("/assistant/conversations/{id}")
    public ApiResponse<Void> deleteConversation(@PathVariable String id) {
        relayService.deleteConversation(caller(), id);
        return ApiResponse.success();
    }

    @DeleteMapping("/assistant/conversations")
    public ApiResponse<Void> deleteAllConversations() {
        relayService.deleteAllConversations(caller());
        return ApiResponse.success();
    }

    @GetMapping("/users/me/assistant")
    public ApiResponse<StatusResponse> status() {
        return ApiResponse.success(StatusResponse.from(settingService.status(accessUserRowId())));
    }

    @PutMapping("/users/me/assistant/settings")
    public ApiResponse<StatusResponse> updateSettings(@RequestBody SettingsRequest request) {
        return ApiResponse.success(StatusResponse.from(
            settingService.updateSettings(accessUserRowId(), request.toCommand())));
    }

    @PutMapping("/users/me/assistant/key")
    public ApiResponse<StatusResponse> registerKey(HttpServletRequest request) throws IOException {
        Long userRowId = accessUserRowId();
        ModelKey key = readKey(request);
        return ApiResponse.success(StatusResponse.from(settingService.registerKey(userRowId, key)));
    }

    @DeleteMapping("/users/me/assistant/key")
    public ApiResponse<StatusResponse> deleteKey() {
        return ApiResponse.success(StatusResponse.from(settingService.deleteKey(accessUserRowId())));
    }

    /** {@code {"apiKey": "sk-ant-…"}} 만. 어긋나면 ASSIST_005 — 무엇이 틀렸는지 · 받은 값은 싣지 않는다. */
    static ModelKey readKey(HttpServletRequest request) throws IOException {
        String type = request.getContentType();
        if (type == null || !type.toLowerCase().startsWith("application/json")) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_FORMAT);
        }
        byte[] raw = request.getInputStream().readNBytes(KEY_BODY_MAX_BYTES + 1);
        if (raw.length > KEY_BODY_MAX_BYTES) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_FORMAT);
        }
        JsonNode node;
        try {
            node = STRICT.readTree(new String(raw, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_FORMAT);
        }
        if (node == null || !node.isObject() || node.size() != 1) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_FORMAT);
        }
        JsonNode value = node.get("apiKey");
        ModelKey key = value != null && value.isString() ? ModelKey.parse(value.asString()) : null;
        if (key == null) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_FORMAT);
        }
        return key;
    }

    /**
     * 손님 화면 종류 — User-Agent 와 {@code X-Client-Layout} 을 낱말로 줄인다(모르면 null). UA 원문은 넘기지 않는다.
     */
    static String screenOf(HttpServletRequest request) {
        return AgentContract.screenOf(request.getHeader(HttpHeaders.USER_AGENT),
            request.getHeader(AgentContract.CLIENT_LAYOUT_HEADER));
    }

    /** 필터가 세운 주체. 없으면 401(보호된 경로라 실제로는 시큐리티가 먼저 끊는다). */
    static JwtClaimsPrincipal caller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof JwtUserPrincipal principal) {
            return principal.getClaims();
        }
        throw new BusinessException(DeskErrorCode.AUTH_INVALID_TOKEN);
    }

    /** 설정 · 키 문도 access 토큰만(대리 표 · 임베드 · API 토큰 거절). */
    static Long accessUserRowId() {
        JwtClaimsPrincipal principal = caller();
        if (!principal.isAccess() || principal.userRowId() == null) {
            throw new BusinessException(DeskErrorCode.AUTH_ACCESS_DENIED);
        }
        return principal.userRowId();
    }
}
