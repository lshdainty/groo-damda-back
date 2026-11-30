package io.groo.damda.assistant.domain;

import io.groo.damda.common.domain.AuditingFieldsWithIp;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 대화의 턴 하나 — 질문 글과 판정 뒤의 답 글(13-④-h, 사용자 결정 H2). 진행 코드 · 도구 결과 · 근거 조각 · 대리 표는 없다.
 *
 * <p>{@code answer} 이벤트(한 번에 답하는 문은 그 응답)가 온 턴은 outcome 과 같이 전부 남는다(answered · blocked ·
 * refused · empty · limit). 오류 · 끊김으로 답이 오지 않은 턴은 남지 않는다. Lombok {@code @ToString} 을 달지 않는다.
 */
@Entity
@Table(name = "user_assistant_turn",
    uniqueConstraints = @UniqueConstraint(name = "UK_user_assistant_turn_conversation_no",
        columnNames = {"conversation_row_id", "turn_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAssistantTurn extends AuditingFieldsWithIp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "conversation_row_id", nullable = false)
    private Long conversationRowId;

    @Column(name = "turn_no", nullable = false)
    private int turnNo;

    @Column(name = "question", nullable = false, columnDefinition = "TEXT")
    private String question;

    @Column(name = "answer", nullable = false, columnDefinition = "TEXT")
    private String answer;

    @Column(name = "outcome", nullable = false, length = 16)
    private String outcome;

    @Column(name = "answer_lang", nullable = false, length = 2)
    private String answerLang;

    /** [UTC] 답을 받은 시각. */
    @Column(name = "answered_at", nullable = false)
    private LocalDateTime answeredAt;

    private UserAssistantTurn(Long conversationRowId, int turnNo, String question, String answer, String outcome,
                              String answerLang, LocalDateTime answeredAt) {
        this.conversationRowId = conversationRowId;
        this.turnNo = turnNo;
        this.question = question;
        this.answer = answer;
        this.outcome = outcome;
        this.answerLang = answerLang;
        this.answeredAt = answeredAt;
    }

    public static UserAssistantTurn of(Long conversationRowId, int turnNo, String question, String answer,
                                       String outcome, String answerLang, LocalDateTime answeredAt) {
        return new UserAssistantTurn(conversationRowId, turnNo, question, answer, outcome, answerLang, answeredAt);
    }
}
