package io.groo.damda.assistant.service;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.client.AgentContract;
import io.groo.damda.assistant.domain.UserAssistantConversation;
import io.groo.damda.assistant.domain.UserAssistantTurn;
import io.groo.damda.assistant.repository.UserAssistantConversationRepository;
import io.groo.damda.assistant.repository.UserAssistantTurnRepository;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.Detail;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.PastTurn;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.Summary;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.Thread;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.TurnRecord;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.TurnView;
import io.groo.damda.assistant.service.dto.ChatSource;
import io.groo.damda.common.exception.DeskErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 담다 챗봇의 대화 이력(13-④-h, 사용자 결정 H1 ~ H11). 담다 백엔드가 중계하면서 담다 DB 에 적는다 — 챗봇은 모른다.
 *
 * <ul>
 *   <li><b>대화 표시</b>: 화면이 쓰는 값은 {@link #PUBLIC_ID_SHAPE}(무작위 24글자). 챗봇 대화 id(32글자)는 표에만 있고
 *       어떤 응답에도 실리지 않는다. 주인 확인은 DB 에서 — 남의 것 · 없는 것은 같은 {@code unknown_conversation}.</li>
 *   <li><b>저장</b>: 답이 온 턴은 outcome 과 같이 전부(H2). 질문 글 · 답 글 · 근거 목록(13-④-b — 번호 · 제목 · 출처 이름만,
 *       턴과 같은 행의 JSON 글이라 읽을 때 쿼리가 늘지 않는다). 답 글이 {@link #ANSWER_MAX_BYTES} 를 넘으면
 *       그 턴은 저장하지 않는다(자르지 않는다 — 잘린 답은 모델이 한 말이 아니다). 첫 턴이 대화 행을 만들고 제목을 정한다.</li>
 *   <li><b>닫힘</b>: 턴이 {@link #AGENT_TURNS} 개 찼다 — 그 하나뿐이다(2026-12-22). 챗봇이 대화를 잊었으면(30분 · 재시작)
 *       중계가 {@link #recentTurns} 로 앞 턴을 다시 심어 새 챗봇 대화로 잇고, 저장할 때 챗봇 id 를 갈아 끼운다.
 *       옛 {@code is_closed} 칸은 읽지도 쓰지도 않는다(그 칸이 Y 인 옛 대화도 20턴 안이면 다시 이어진다).</li>
 *   <li><b>지우기</b>: 행째(H7). 사람(하나 · 전부) · 마지막 턴 뒤 90일({@link #KEEP}) · 해지.</li>
 * </ul>
 * 글 · 챗봇 id · 대화 표시는 로그 · 예외에 싣지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantHistoryService {

    /** 화면의 대화 표시 — 18바이트 무작위 → base64url 24글자. 챗봇 id(32글자)와 모양이 갈린다. */
    public static final Pattern PUBLIC_ID_SHAPE = Pattern.compile("[A-Za-z0-9_-]{24}");
    static final int PUBLIC_ID_BYTES = 18;

    /**
     * 답 글의 상한(UTF-8 바이트). 컬럼은 {@code TEXT}(65,535바이트). 챗봇의 답은 모델 출력 한 번(많아야 4,000토큰 —
     * 챗봇 {@code config.MAX_TOKENS})이라 한글로도 2만 바이트 안팎이다. 넘으면 저장하지 않고 넘긴다(답은 손님에게 그대로 간다).
     */
    public static final int ANSWER_MAX_BYTES = 60_000;
    /** 질문 글의 상한(UTF-8 바이트) — 본문 8KB 가 먼저 막지만 컬럼 앞에서 한 번 더. */
    public static final int QUESTION_MAX_BYTES = AgentContract.BODY_MAX_BYTES;

    /** 마지막 턴 뒤 이만큼 지나면 지운다(H6). */
    public static final Duration KEEP = Duration.ofDays(90);
    /**
     * 챗봇이 대화를 쥐는 시간(챗봇 {@code API_CONVERSATION_IDLE_SECONDS}). 마지막 턴 뒤 이만큼 지났으면 챗봇이 잊었다고
     * 보고 처음부터 다시 심는 길로 보낸다 · 지우기에서 챗봇 기억을 지울지의 어림.
     */
    public static final Duration AGENT_IDLE = Duration.ofMinutes(30);
    /** 한 대화의 턴 수 상한 — 사람에게 보이는 닫힘의 기준 하나(챗봇 {@code API_CONVERSATION_TURNS} 와 같은 값). */
    public static final int AGENT_TURNS = 20;
    /** 다시 심는 앞 턴의 outcome — 답이 된 턴만 기억으로 넘긴다. */
    static final String SEED_OUTCOME = "answered";
    /** 90일 삭제가 한 번에 지우는 대화 수. */
    static final int PURGE_BATCH = 500;

    private static final Sort NEWEST = Sort.by(Sort.Order.desc("lastTurnAt"), Sort.Order.desc("rowId"));

    private final UserAssistantConversationRepository conversations;
    private final UserAssistantTurnRepository turns;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    private final SecureRandom random = new SecureRandom();

    // ── 중계가 부르는 것 ──

    /**
     * 손님이 보낸 대화 표시 → 이어 묻는 대화. null 이면 새 대화(null). 모양이 아니면 {@code bad_conversation},
     * 남의 것 · 없는 것은 같은 {@code unknown_conversation}, 20턴이 찼으면 {@code ASSIST_013}(챗봇을 부르지 않는다).
     * 챗봇 id 가 없거나 마지막 턴 뒤 {@link #AGENT_IDLE} 가 지났으면 돌려주는 {@link Thread#agentId()} 가 null 이다(다시 심는 길).
     */
    @Transactional(readOnly = true)
    public Thread resolve(Long userRowId, String publicId) {
        if (publicId == null) {
            return null;
        }
        if (!PUBLIC_ID_SHAPE.matcher(publicId).matches()) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_BAD_CONVERSATION);
        }
        UserAssistantConversation found = conversations.findByPublicIdAndUserRowId(publicId, userRowId)
            .orElseThrow(() -> new BusinessException(DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION));
        if (full(found)) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_CONVERSATION_CLOSED);
        }
        return new Thread(found.getRowId(), found.getPublicId(), liveAgentId(found));
    }

    /**
     * 다시 심을 앞 턴 — 그 대화의 answered 턴 가운데 최근 {@link AgentContract#SEED_PAIRS_MAX} 개를 쿼리 한 번으로,
     * 오래된 것부터. 질문은 DB 의 원문, 답은 저장된 글 그대로(거르지 않는다 — 챗봇이 다시 거른다).
     */
    @Transactional(readOnly = true)
    public List<PastTurn> recentTurns(Thread thread) {
        List<PastTurn> newestFirst = new ArrayList<>();
        for (UserAssistantTurn t : turns.findByConversationRowIdAndOutcomeOrderByTurnNoDesc(thread.rowId(),
                SEED_OUTCOME, PageRequest.of(0, AgentContract.SEED_PAIRS_MAX))) {
            newestFirst.add(new PastTurn(t.getQuestion(), t.getAnswer()));
        }
        Collections.reverse(newestFirst);
        return List.copyOf(newestFirst);
    }

    /** 새 대화의 표시를 미리 만든다 — 흘려보내기는 답 이벤트를 손님에게 쓰기 전에 표시가 있어야 한다(행은 그 뒤에). */
    public String newPublicId() {
        String id;
        do {
            byte[] bytes = new byte[PUBLIC_ID_BYTES];
            random.nextBytes(bytes);
            id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } while (conversations.existsByPublicId(id));
        return id;
    }

    /**
     * 턴 하나를 적는다. thread 가 null 이면 첫 턴 — publicId 로 대화 행을 만들고 제목을 정한다. 이 사람의 대화가 아니면
     * 아무것도 하지 않는다. 적지 않은 까닭(상한 · 20턴)은 낱말 하나로 돌려준다(기록 · 검사용). 글은 로그에 없다.
     */
    @Transactional
    public String record(Long userRowId, Thread thread, String publicId, TurnRecord turn) {
        if (turn.answer() == null || turn.answer().getBytes(StandardCharsets.UTF_8).length > ANSWER_MAX_BYTES) {
            return "answer_too_large";
        }
        if (turn.question() == null || turn.question().getBytes(StandardCharsets.UTF_8).length > QUESTION_MAX_BYTES) {
            return "question_too_large";
        }
        LocalDateTime now = LocalDateTime.now(clock);
        UserAssistantConversation conversation;
        if (thread == null) {
            conversation = conversations.save(UserAssistantConversation.open(
                userRowId, publicId, turn.agentId(), turn.question(), now));
        } else {
            Optional<UserAssistantConversation> found = conversations.findById(thread.rowId())
                .filter(c -> c.getUserRowId().equals(userRowId));
            if (found.isEmpty()) {
                return "gone"; // 묻는 사이 지웠다(지우기 · 90일) — 되살리지 않는다
            }
            conversation = found.get();
        }
        if (full(conversation)) {
            return "full";
        }
        if (thread != null && turn.agentId() != null) {
            // 다시 심은 길이면 챗봇이 새 대화 id 를 줬다 — 같은 대화 행에 갈아 끼운다(평소 길이면 같은 값)
            conversation.continueWith(turn.agentId());
        }
        int number = conversation.nextTurn(now);
        turns.save(UserAssistantTurn.of(conversation.getRowId(), number, turn.question(), turn.answer(),
            turn.outcome(), turn.language(), sourcesText(turn.sources()), now));
        return "kept";
    }

    // ── 화면의 문 ──

    /** 목록 — 최근 순. 쿼리는 고정(대화 표 한 번 + 셈 한 번) — 턴을 읽지 않는다. */
    @Transactional(readOnly = true)
    public Page<Summary> list(Long userRowId, Pageable requested) {
        Pageable pageable = PageRequest.of(requested.getPageNumber(), requested.getPageSize(), NEWEST);
        return conversations.findByUserRowId(userRowId, pageable).map(c -> new Summary(
            c.getPublicId(), c.getTitle(), c.getTurnCount(), c.getLastTurnAt(), full(c)));
    }

    /** 대화 하나 — 대화 한 번 + 턴 한 번. 남의 것 · 없는 것 · 모양이 아닌 것은 같은 {@code unknown_conversation}. */
    @Transactional(readOnly = true)
    public Detail read(Long userRowId, String publicId) {
        UserAssistantConversation c = owned(userRowId, publicId)
            .orElseThrow(() -> new BusinessException(DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION));
        List<TurnView> views = turns.findByConversationRowIdOrderByTurnNoAsc(c.getRowId()).stream()
            .map(t -> new TurnView(t.getTurnNo(), t.getQuestion(), t.getAnswer(), t.getOutcome(), t.getAnswerLang(),
                t.getAnsweredAt(), sourcesOf(t.getSources())))
            .toList();
        boolean closed = full(c);
        return new Detail(c.getPublicId(), c.getTitle(), closed, !closed, c.getLastTurnAt(), views);
    }

    /**
     * 대화 하나를 행째 지운다. 돌려주는 것은 챗봇 기억을 지울 챗봇 id(살아 있을 수 있을 때만 — 아니면 null).
     * 없든 남의 것이든 같은 결과(아무 일 없음 · null).
     */
    @Transactional
    public String delete(Long userRowId, String publicId) {
        Optional<UserAssistantConversation> found = owned(userRowId, publicId);
        if (found.isEmpty()) {
            return null;
        }
        UserAssistantConversation c = found.get();
        String live = liveAgentId(c);
        removeAll(List.of(c.getRowId()));
        return live;
    }

    /** 그 사람의 대화를 전부 행째 지운다. 돌려주는 것은 챗봇 기억이 살아 있을 수 있는 대화의 챗봇 id 들. */
    @Transactional
    public List<String> deleteAll(Long userRowId) {
        List<String> live = conversations.findLiveAgentIds(userRowId, LocalDateTime.now(clock).minus(AGENT_IDLE));
        removeAll(conversations.findRowIdsByUserRowId(userRowId));
        return live;
    }

    /** 해지(탈퇴) — 해지 트랜잭션 안에서 행째 지운다. 챗봇은 부르지 않는다(챗봇 기억은 30분 뒤 스스로 사라진다). */
    @Transactional
    public int deleteAllFor(Long userRowId) {
        return removeAll(conversations.findRowIdsByUserRowId(userRowId));
    }

    /** 90일 삭제 — 마지막 턴이 cutoff 앞인 대화를 묶음으로 지운다. 지운 대화 수. */
    @Transactional
    public int purgeIdleBefore(LocalDateTime cutoff) {
        int removed = 0;
        while (true) {
            List<Long> batch = conversations.findRowIdsIdleBefore(cutoff, PageRequest.of(0, PURGE_BATCH));
            if (batch.isEmpty()) {
                return removed;
            }
            removed += removeAll(batch);
        }
    }

    /** 90일 삭제의 기준 시각 [UTC]. */
    public LocalDateTime purgeCutoff() {
        return LocalDateTime.now(clock).minus(KEEP);
    }

    // ── 안 ──

    private Optional<UserAssistantConversation> owned(Long userRowId, String publicId) {
        if (publicId == null || !PUBLIC_ID_SHAPE.matcher(publicId).matches()) {
            return Optional.empty();
        }
        return conversations.findByPublicIdAndUserRowId(publicId, userRowId);
    }

    /** 닫힘의 뜻 — 20턴이 찼다. 옛 {@code is_closed} 는 보지 않는다. */
    private static boolean full(UserAssistantConversation c) {
        return c.getTurnCount() >= AGENT_TURNS;
    }

    /** 챗봇 기억이 아직 살아 있을 수 있는 챗봇 id — 없거나 마지막 턴 뒤 {@link #AGENT_IDLE} 가 지났으면 null. */
    private String liveAgentId(UserAssistantConversation c) {
        boolean fresh = c.getLastTurnAt().isAfter(LocalDateTime.now(clock).minus(AGENT_IDLE));
        return fresh ? c.getAgentConversationId() : null;
    }

    /** 근거 목록 → 저장할 JSON 배열 글(13-④-b). 비었으면 NULL(칸을 쓰지 않는다). 줄은 다시 본 셋 칸뿐이다. */
    public String sourcesText(List<ChatSource> sources) {
        if (sources == null || sources.isEmpty()) {
            return null;
        }
        ArrayNode lines = objectMapper.createArrayNode();
        for (ChatSource source : sources) {
            lines.addObject().put("n", source.n()).put("title", source.title()).put("from", source.from());
        }
        return objectMapper.writeValueAsString(lines);
    }

    /** 저장된 글 → 근거 목록. NULL(옛 턴) · 깨진 글은 빈 목록이고, 줄의 모양은 챗봇 응답과 같은 규칙으로 다시 본다. */
    public List<ChatSource> sourcesOf(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            return AgentContract.sourcesOf(objectMapper.readTree(text));
        } catch (RuntimeException e) {
            log.warn("챗봇 턴의 근거 목록을 읽지 못해 빈 목록으로 준다: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private int removeAll(List<Long> rowIds) {
        if (rowIds.isEmpty()) {
            return 0;
        }
        turns.deleteByConversationRowIds(rowIds);
        return conversations.deleteByRowIds(rowIds);
    }
}
