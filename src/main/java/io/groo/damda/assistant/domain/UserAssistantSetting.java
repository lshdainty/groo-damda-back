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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 사람별 챗봇 설정 — 사람당 하나(담다 챗봇 13-②, 사용자 결정 5 · 12).
 *
 * <ul>
 *   <li><b>켜짐</b> — 기본 꺼짐. 끄면 중계 문이 {@code ASSIST_003} 으로 닫힌다(키는 그대로 — 지우는 것은 따로).</li>
 *   <li><b>동의 시각</b> — 처음 켤 때 동의가 같이 와야 켜지고, 그 시각을 남긴다. 끈 뒤 다시 켤 때는 다시 묻지 않는다.</li>
 *   <li><b>하루 요금 상한</b> — 달러, 0 초과 ~ 1.00, 소수 둘째 자리까지. 비어 있으면 설정의 기본값.</li>
 * </ul>
 * 해지(탈퇴) 때 행째 지운다.
 *
 * <p><b>동의의 판</b>(13-④-h, 사용자 결정 H9): 판 1 은 "무엇이 Anthropic 으로 가는가 · 요금 · 저장 안 됨"을 알린 것이고,
 * 판 2({@link #CONSENT_VERSION}) 는 "대화가 담다에 90일 보관된다 · 지울 수 있다"를 더한 것이다. 판이 낮은 사람은 다음
 * 묻기 전에 다시 동의해야 한다({@code ASSIST_012}). 이력 읽기 · 지우기는 판과 무관하다.
 */
@Entity
@Table(name = "user_assistant_setting",
    uniqueConstraints = @UniqueConstraint(name = "UK_user_assistant_setting_user", columnNames = "user_row_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAssistantSetting extends AuditingFieldsWithIp {
    /** 지금 알림의 판(H9). 알림 문구를 바꾸면 하나 올린다. */
    public static final int CONSENT_VERSION = 2;
    /** 칸의 기본값 — 이력 저장 전에 동의한 사람(그리고 아직 동의하지 않은 행). */
    static final int FIRST_CONSENT_VERSION = 1;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "user_row_id", nullable = false)
    private Long userRowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_enabled", nullable = false, length = 1)
    private YNType isEnabled;

    /** [UTC] 처음 켤 때 안내에 동의한 시각. 없으면 아직 동의하지 않았다. */
    @Column(name = "consent_at")
    private LocalDateTime consentAt;

    /** 동의한 알림의 판. 판 1 = 이력 저장 전의 알림. */
    @Column(name = "consent_version", nullable = false)
    private int consentVersion;

    /** 하루 요금 상한(달러). null 이면 설정의 기본값. */
    @Column(name = "daily_cost_limit", precision = 3, scale = 2)
    private BigDecimal dailyCostLimit;

    private UserAssistantSetting(Long userRowId) {
        this.userRowId = userRowId;
        this.isEnabled = YNType.N;
        this.consentVersion = FIRST_CONSENT_VERSION;
    }

    public static UserAssistantSetting off(Long userRowId) {
        return new UserAssistantSetting(userRowId);
    }

    /** 켠다. 동의가 지금 판이 아니면 이번에 받은 동의를 남긴다(부르는 쪽이 동의를 확인한다). */
    public void enable(LocalDateTime consentNow) {
        if (needsConsent()) {
            consent(consentNow);
        }
        this.isEnabled = YNType.Y;
    }

    /** 지금 판의 알림에 동의했다 — 시각 [UTC] 과 판을 같이 남긴다(다시 동의할 때도 시각이 바뀐다). */
    public void consent(LocalDateTime consentNow) {
        this.consentAt = consentNow;
        this.consentVersion = CONSENT_VERSION;
    }

    /** 동의가 없거나 낮은 판이다 — 묻기 전에 알림 한 장에 다시 동의해야 한다. */
    public boolean needsConsent() {
        return consentAt == null || consentVersion < CONSENT_VERSION;
    }

    public void disable() {
        this.isEnabled = YNType.N;
    }

    public void changeDailyCostLimit(BigDecimal limit) {
        this.dailyCostLimit = limit;
    }

    public boolean hasConsent() {
        return consentAt != null;
    }

    /** 켜져 있고 동의가 있다 — 중계해도 된다. */
    public boolean isOn() {
        return isEnabled == YNType.Y && consentAt != null;
    }
}
