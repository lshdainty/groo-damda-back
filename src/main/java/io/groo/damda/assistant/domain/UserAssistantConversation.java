package io.groo.damda.assistant.domain;

import io.groo.core.type.YNType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 담다 챗봇의 대화 하나(13-④-h, 사용자 결정 H1 · H3 · H4 · H7 · H10).
 *
 * <ul>
 *   <li><b>대화 표시</b>({@code public_id}) — 화면이 쓰는 값. 무작위 24글자({@code [A-Za-z0-9_-]})이고 행 번호를 내보내지
 *       않는다. 챗봇이 만든 대화 id({@code agent_conversation_id}, 32글자)는 백엔드만 쥐고 어떤 응답에도 싣지 않는다.</li>
 *   <li><b>제목</b> — 첫 질문의 앞 40글자(코드가 자른다 · 줄바꿈은 빈칸 하나로). 이름 바꾸기 문은 없다.</li>
 *   <li><b>닫힘</b> — 챗봇이 그 대화를 더 잇지 못한다고 답했다({@code unknown_conversation} — 30분 · 재시작, 또는
 *       {@code conversation_full} — 20턴). 닫힌 대화는 보기 · 지우기만 된다.</li>
 *   <li>지우면(사람 · 90일 · 해지) 행째 지운다 — 그래서 {@code is_deleted} 가 없다(지운 대화의 글을 남기지 않는다).</li>
 * </ul>
 * 글(질문 · 답)은 {@link UserAssistantTurn} 에 있다. Lombok {@code @ToString} · {@code @Data} 를 달지 않는다.
 */
@Entity
@Table(name = "user_assistant_conversation",
    uniqueConstraints = @UniqueConstraint(name = "UK_user_assistant_conversation_public", columnNames = "public_id"),
    indexes = {
        @Index(name = "IX_user_assistant_conversation_user_last", columnList = "user_row_id, last_turn_at, row_id"),
        @Index(name = "IX_user_assistant_conversation_last", columnList = "last_turn_at")
    })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAssistantConversation extends AuditingFieldsWithIp {

    /** 제목에 쓰는 첫 질문의 글자 수(H3). */
    public static final int TITLE_CHARS = 40;
    /** 제목 끝에 붙이는 표시(잘렸을 때만). */
    static final String TITLE_CUT = "…";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "user_row_id", nullable = false)
    private Long userRowId;

    @Column(name = "public_id", nullable = false, length = 24)
    private String publicId;

    @Column(name = "agent_conversation_id", length = 64)
    private String agentConversationId;

    @Column(name = "title", nullable = false, length = 100)
    private String title;

    @Column(name = "turn_count", nullable = false)
    private int turnCount;

    /** [UTC] 마지막 턴을 저장한 시각 — 목록 정렬 · 90일 기한의 기준. */
    @Column(name = "last_turn_at", nullable = false)
    private LocalDateTime lastTurnAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_closed", nullable = false, length = 1)
    private YNType isClosed;

    private UserAssistantConversation(Long userRowId, String publicId, String agentConversationId, String title,
                                      LocalDateTime now) {
        this.userRowId = userRowId;
        this.publicId = publicId;
        this.agentConversationId = agentConversationId;
        this.title = title;
        this.turnCount = 0;
        this.lastTurnAt = now;
        this.isClosed = YNType.N;
    }

    public static UserAssistantConversation open(Long userRowId, String publicId, String agentConversationId,
                                                 String firstQuestion, LocalDateTime now) {
        return new UserAssistantConversation(userRowId, publicId, agentConversationId, titleOf(firstQuestion), now);
    }

    /** 첫 질문 → 제목. 앞뒤 빈칸을 걷고, 줄바꿈 · 탭 · 겹친 빈칸은 빈칸 하나로, 글자(코드포인트) 40개에서 자른다. */
    public static String titleOf(String question) {
        String flat = question == null ? "" : question.strip().replaceAll("\\s+", " ");
        if (flat.codePointCount(0, flat.length()) <= TITLE_CHARS) {
            return flat;
        }
        return flat.substring(0, flat.offsetByCodePoints(0, TITLE_CHARS)).stripTrailing() + TITLE_CUT;
    }

    /** 턴 하나를 더했다. 다음 턴 번호를 돌려준다(1부터). */
    public int nextTurn(LocalDateTime now) {
        this.turnCount += 1;
        this.lastTurnAt = now;
        return turnCount;
    }

    public void close() {
        this.isClosed = YNType.Y;
    }

    public boolean closed() {
        return isClosed == YNType.Y;
    }
}
