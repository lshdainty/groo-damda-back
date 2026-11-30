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

import java.time.LocalDateTime;

/**
 * 사용자가 넣은 Anthropic 키 — 사람당 하나(담다 챗봇 13-②, 사용자 결정 3).
 *
 * <p>키는 AES-GCM 암호문으로만 둔다(증권사 키 선례 {@code user_securities_credential} · {@code AesGcmCipher}).
 * 백엔드가 질문마다 풀어 챗봇에 {@code X-Damda-Model-Key} 로만 넘긴다. 평문 · 암호문 · 끝 몇 자리 어느 것도
 * 응답에 싣지 않는다 — 상태는 "등록됨 여부와 등록 시각"뿐이다.
 *
 * <p><b>지우면 행째 지운다.</b> 증권사 키는 소프트 삭제(암호문이 남는다)지만, 이 키는 지운 뒤에 남겨 둘 까닭이
 * 없다 — 그래서 {@code is_deleted} 칸이 없다. 해지(탈퇴) 때도 행째 지운다.
 *
 * <p>Lombok {@code @ToString} · {@code @Data} 를 달지 않는다(암호문이 찍힌다).
 */
@Entity
@Table(name = "user_assistant_credential",
    uniqueConstraints = @UniqueConstraint(name = "UK_user_assistant_credential_user", columnNames = "user_row_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAssistantCredential extends AuditingFieldsWithIp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Column(name = "user_row_id", nullable = false)
    private Long userRowId;

    @Column(name = "api_key_enc", nullable = false, length = 1024)
    private String apiKeyEnc;

    /**
     * 모델 서버가 이 키를 받아들인다고 마지막으로 확인됐나. 등록 때 확인(모델 목록 조회)을 지나야 저장되므로 처음엔 Y,
     * 중계 중 챗봇이 {@code key_invalid} 를 돌려주면 N — 그 뒤로는 다시 넣을 때까지 챗봇을 부르지 않는다.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "is_verified", nullable = false, length = 1)
    private YNType isVerified;

    /** [UTC] 키를 넣은(바꾼) 시각 — 상태 응답에 나가는 유일한 시각. */
    @Column(name = "registered_at", nullable = false)
    private LocalDateTime registeredAt;

    /** [UTC] 모델 서버가 받아들인다고 마지막으로 확인된 시각. */
    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    private UserAssistantCredential(Long userRowId, String apiKeyEnc, LocalDateTime now) {
        this.userRowId = userRowId;
        this.apiKeyEnc = apiKeyEnc;
        this.isVerified = YNType.Y;
        this.registeredAt = now;
        this.verifiedAt = now;
    }

    /** 확인을 지난 새 키. */
    public static UserAssistantCredential verified(Long userRowId, String apiKeyEnc, LocalDateTime now) {
        return new UserAssistantCredential(userRowId, apiKeyEnc, now);
    }

    /** 키를 바꾼다(확인을 지난 것). */
    public void replace(String apiKeyEnc, LocalDateTime now) {
        this.apiKeyEnc = apiKeyEnc;
        this.isVerified = YNType.Y;
        this.registeredAt = now;
        this.verifiedAt = now;
    }

    /** 모델 서버가 키를 거절했다(중계 중 {@code key_invalid}). */
    public void markRejected() {
        this.isVerified = YNType.N;
    }

    public boolean isUsable() {
        return isVerified == YNType.Y;
    }
}
