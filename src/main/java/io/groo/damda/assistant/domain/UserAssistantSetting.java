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
 */
@Entity
@Table(name = "user_assistant_setting",
    uniqueConstraints = @UniqueConstraint(name = "UK_user_assistant_setting_user", columnNames = "user_row_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAssistantSetting extends AuditingFieldsWithIp {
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

    /** 하루 요금 상한(달러). null 이면 설정의 기본값. */
    @Column(name = "daily_cost_limit", precision = 3, scale = 2)
    private BigDecimal dailyCostLimit;

    private UserAssistantSetting(Long userRowId) {
        this.userRowId = userRowId;
        this.isEnabled = YNType.N;
    }

    public static UserAssistantSetting off(Long userRowId) {
        return new UserAssistantSetting(userRowId);
    }

    /** 켠다. 동의 시각이 없으면 이번에 받은 동의 시각을 남긴다(부르는 쪽이 동의를 확인한다). */
    public void enable(LocalDateTime consentNow) {
        if (this.consentAt == null) {
            this.consentAt = consentNow;
        }
        this.isEnabled = YNType.Y;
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
