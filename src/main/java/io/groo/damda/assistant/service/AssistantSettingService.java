package io.groo.damda.assistant.service;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.client.AnthropicKeyChecker;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.domain.UserAssistantCredential;
import io.groo.damda.assistant.domain.UserAssistantSetting;
import io.groo.damda.assistant.repository.UserAssistantCredentialRepository;
import io.groo.damda.assistant.repository.UserAssistantSettingRepository;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.RelayGrant;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.SettingsCommand;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.Status;
import io.groo.damda.assistant.service.dto.ModelKey;
import io.groo.damda.common.crypto.AesGcmCipher;
import io.groo.damda.common.exception.DeskErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 사람별 챗봇 설정 · 사용자 키(담다 챗봇 13-②).
 *
 * <p>막히는 쪽: 켜기 · 상한 바꾸기 · 키 넣기는 기능이 켜져 있고(ASSIST_001) 이 사람에게 열려 있어야(ASSIST_002) 한다.
 * <b>끄기 · 키 지우기 · 상태 보기는 언제나 된다</b> — 기능을 닫은 뒤에도 사람이 자기 키를 지우고 스위치를 내릴 수
 * 있어야 한다.
 *
 * <p>키는 넣을 때 모양 검사 뒤 Anthropic 의 모델 목록 조회로 한 번 확인하고, 받아들여진 것만 암호화해 저장한다.
 * 키 값 · 암호문은 로그 · 예외 문장 · 응답에 싣지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantSettingService {

    private final UserAssistantSettingRepository settingRepository;
    private final UserAssistantCredentialRepository credentialRepository;
    private final AssistantAccessService access;
    private final AssistantProperties properties;
    private final AesGcmCipher cipher;
    private final AnthropicKeyChecker keyChecker;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Status status(Long userRowId) {
        Optional<UserAssistantSetting> setting = settingRepository.findByUserRowId(userRowId);
        Optional<UserAssistantCredential> credential = credentialRepository.findByUserRowId(userRowId);
        BigDecimal custom = setting.map(UserAssistantSetting::getDailyCostLimit).orElse(null);
        return new Status(
            access.isAvailableFor(userRowId),
            setting.map(UserAssistantSetting::isOn).orElse(false),
            setting.map(UserAssistantSetting::getConsentAt).orElse(null),
            setting.map(UserAssistantSetting::needsConsent).orElse(true),
            custom != null ? custom : properties.effectiveDailyCostDefault(),
            custom != null,
            AssistantProperties.DAILY_COST_MAX,
            credential.isPresent(),
            credential.map(UserAssistantCredential::getRegisteredAt).orElse(null)
        );
    }

    /**
     * 설정을 바꾼다. 끄기만 하는 요청은 관문을 보지 않는다. 켜기 · 상한 바꾸기는 관문을 지나야 하고, 처음 켤 때는
     * 동의({@code consent=true})가 같이 와야 한다(ASSIST_004) — 그 시각을 남긴다.
     *
     * <p>동의의 판(H9): 판이 낮은 사람이 켜려면 다시 동의가 와야 한다(ASSIST_004). 이미 켜 둔 사람은 {@code consent=true}
     * 하나만 보내 다시 동의할 수 있다(그 시각 · 판을 새로 남긴다). 동의 시각은 [UTC] 다(서비스 시계).
     */
    @Transactional
    public Status updateSettings(Long userRowId, SettingsCommand command) {
        boolean turningOn = Boolean.TRUE.equals(command.enabled());
        boolean touchingLimit = command.dailyCostLimit() != null || command.resetDailyCostLimit();
        boolean consenting = Boolean.TRUE.equals(command.consent());
        if (turningOn || touchingLimit || consenting) {
            access.requireUsable();
            access.requireOpen(userRowId);
        }
        BigDecimal limit = command.resetDailyCostLimit() ? null : command.dailyCostLimit();
        if (limit != null) {
            requireCostInRange(limit);
        }

        UserAssistantSetting setting = settingRepository.findByUserRowId(userRowId)
            .orElseGet(() -> settingRepository.save(UserAssistantSetting.off(userRowId)));

        LocalDateTime now = LocalDateTime.now(clock);
        if (consenting && setting.needsConsent()) {
            setting.consent(now);
        }
        if (turningOn) {
            if (setting.needsConsent()) {
                throw new BusinessException(DeskErrorCode.ASSISTANT_CONSENT_REQUIRED);
            }
            setting.enable(now);
        } else if (Boolean.FALSE.equals(command.enabled())) {
            setting.disable();
        }
        if (command.resetDailyCostLimit()) {
            setting.changeDailyCostLimit(null);
        } else if (limit != null) {
            setting.changeDailyCostLimit(limit.setScale(2));
        }
        return status(userRowId);
    }

    /** 0 초과 ~ 1.00, 소수 둘째 자리까지(머리말 모양 {@code \d{1,3}(\.\d{1,2})?} 안). */
    static void requireCostInRange(BigDecimal limit) {
        if (limit.signum() <= 0 || limit.compareTo(AssistantProperties.DAILY_COST_MAX) > 0
                || limit.stripTrailingZeros().scale() > 2) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_COST_OUT_OF_RANGE);
        }
    }

    /**
     * 키를 넣는다(있으면 바꾼다). 모양(ASSIST_005) → 모델 목록 조회 한 번(거절 ASSIST_006 · 확인 못 함 ASSIST_007).
     * 받아들여진 키만 저장한다 — 틀린 키는 저장하지 않는다.
     */
    @Transactional
    public Status registerKey(Long userRowId, ModelKey key) {
        access.requireUsable();
        access.requireOpen(userRowId);
        if (key == null) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_FORMAT);
        }
        switch (keyChecker.check(key)) {
            case ACCEPTED -> { }
            case REJECTED -> throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_REJECTED);
            case UNKNOWN -> throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_CHECK_FAILED);
        }
        String encrypted = cipher.encrypt(key.reveal());
        LocalDateTime now = LocalDateTime.now();
        credentialRepository.findByUserRowId(userRowId).ifPresentOrElse(
            existing -> existing.replace(encrypted, now),
            () -> credentialRepository.save(UserAssistantCredential.verified(userRowId, encrypted, now)));
        log.info("챗봇 키 등록 (userRowId={})", userRowId);
        return status(userRowId);
    }

    /** 키를 행째 지운다. 언제나 된다 · 없어도 같은 답. */
    @Transactional
    public Status deleteKey(Long userRowId) {
        credentialRepository.deleteByUserRowId(userRowId);
        return status(userRowId);
    }

    /**
     * 중계에 쓸 값 — 스위치와 동의(ASSIST_003) → 키 있음(key_missing) → 키가 거절된 적 없음(key_invalid).
     * 키는 여기서 풀고, 부르는 쪽이 그 요청 하나에만 쓴다.
     */
    @Transactional(readOnly = true)
    public RelayGrant grantFor(Long userRowId) {
        UserAssistantSetting setting = settingRepository.findByUserRowId(userRowId)
            .filter(UserAssistantSetting::isOn)
            .orElseThrow(() -> new BusinessException(DeskErrorCode.ASSISTANT_NOT_ENABLED));
        if (setting.needsConsent()) {
            // 이력 저장을 알리기 전의 판에 동의한 사람 — 알림 한 장에 다시 동의한 뒤에 묻는다(H9)
            throw new BusinessException(DeskErrorCode.ASSISTANT_CONSENT_OUTDATED);
        }
        UserAssistantCredential credential = credentialRepository.findByUserRowId(userRowId)
            .orElseThrow(() -> new BusinessException(DeskErrorCode.ASSISTANT_KEY_MISSING));
        if (!credential.isUsable()) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_INVALID);
        }
        ModelKey key;
        try {
            key = ModelKey.parse(cipher.decrypt(credential.getApiKeyEnc()));
        } catch (IllegalStateException e) {
            // 암호화 키가 바뀌었거나 암호문이 깨졌다 — 원인 글은 싣지 않는다. 사람은 키를 다시 넣으면 된다
            log.error("챗봇 키를 풀지 못했다 (userRowId={})", userRowId);
            key = null;
        }
        if (key == null) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_KEY_INVALID);
        }
        BigDecimal limit = setting.getDailyCostLimit() != null
            ? setting.getDailyCostLimit() : properties.effectiveDailyCostDefault();
        return new RelayGrant(key, limit);
    }

    /** 챗봇이 {@code key_invalid} 를 돌려줬다 — 다시 넣을 때까지 챗봇을 부르지 않는다(13-contract §3). */
    @Transactional
    public void markKeyRejected(Long userRowId) {
        credentialRepository.findByUserRowId(userRowId).ifPresent(UserAssistantCredential::markRejected);
    }

    /** 해지(탈퇴) — 키 · 동의 · 설정을 행째 지운다. 해지 트랜잭션 안에서 불린다. */
    @Transactional
    public void deleteAllFor(Long userRowId) {
        credentialRepository.deleteByUserRowId(userRowId);
        settingRepository.deleteByUserRowId(userRowId);
    }
}
