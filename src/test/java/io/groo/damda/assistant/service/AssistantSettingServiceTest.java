package io.groo.damda.assistant.service;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.client.AnthropicKeyChecker;
import io.groo.damda.assistant.client.AnthropicKeyChecker.Verdict;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.domain.UserAssistantCredential;
import io.groo.damda.assistant.domain.UserAssistantSetting;
import io.groo.damda.assistant.repository.UserAssistantCredentialRepository;
import io.groo.damda.assistant.repository.UserAssistantSettingRepository;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.RelayGrant;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.SettingsCommand;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.Status;
import io.groo.damda.assistant.service.dto.ModelKey;
import io.groo.damda.common.config.properties.AppProperties;
import io.groo.damda.common.crypto.AesGcmCipher;
import io.groo.damda.common.exception.DeskErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 사람별 설정 · 키 — 동의 · 상한 범위 · 키 확인 · 저장 · 상태에 키가 없음 · 지우기. */
class AssistantSettingServiceTest {

    private static final Long USER = 7L;
    private static final String MARK = "sk-ant-keyMARK-" + "k".repeat(30);

    private UserAssistantSettingRepository settingRepository;
    private UserAssistantCredentialRepository credentialRepository;
    private AssistantAccessService access;
    private AssistantProperties properties;
    private AesGcmCipher cipher;
    private AnthropicKeyChecker checker;
    private AssistantSettingService sut;

    @BeforeEach
    void setUp() {
        settingRepository = mock(UserAssistantSettingRepository.class);
        credentialRepository = mock(UserAssistantCredentialRepository.class);
        access = mock(AssistantAccessService.class);
        properties = new AssistantProperties();
        AppProperties app = new AppProperties();
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        app.getSecurity().setEncryptionKey(Base64.getEncoder().encodeToString(key));
        cipher = new AesGcmCipher(app);
        checker = mock(AnthropicKeyChecker.class);
        sut = new AssistantSettingService(settingRepository, credentialRepository, access, properties, cipher, checker,
            java.time.Clock.systemUTC());
        given(settingRepository.findByUserRowId(USER)).willReturn(Optional.empty());
        given(credentialRepository.findByUserRowId(USER)).willReturn(Optional.empty());
        given(settingRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
        given(credentialRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
    }

    private static void assertCode(Runnable action, DeskErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(code));
    }

    private UserAssistantSetting stored(UserAssistantSetting setting) {
        given(settingRepository.findByUserRowId(USER)).willReturn(Optional.of(setting));
        return setting;
    }

    @Test
    @DisplayName("아무것도 없으면 꺼짐 · 기본 상한 · 키 없음")
    void emptyStatus() {
        Status status = sut.status(USER);

        assertThat(status.enabled()).isFalse();
        assertThat(status.consentAt()).isNull();
        assertThat(status.dailyCostLimit()).isEqualByComparingTo("0.30");
        assertThat(status.dailyCostCustom()).isFalse();
        assertThat(status.dailyCostMax()).isEqualByComparingTo("1.00");
        assertThat(status.keyRegistered()).isFalse();
    }

    @Test
    @DisplayName("처음 켤 때 동의가 없으면 ASSIST_004 — 켜지지 않는다")
    void enableNeedsConsent() {
        assertCode(() -> sut.updateSettings(USER, new SettingsCommand(true, null, null, false)),
            DeskErrorCode.ASSISTANT_CONSENT_REQUIRED);
        assertCode(() -> sut.updateSettings(USER, new SettingsCommand(true, false, null, false)),
            DeskErrorCode.ASSISTANT_CONSENT_REQUIRED);
    }

    @Test
    @DisplayName("동의와 같이 켜면 켜지고 동의 시각이 남는다 · 끈 뒤 다시 켤 때는 다시 묻지 않는다")
    void enableWithConsent() {
        UserAssistantSetting setting = stored(UserAssistantSetting.off(USER));

        sut.updateSettings(USER, new SettingsCommand(true, true, null, false));
        LocalDateTime consent = setting.getConsentAt();
        assertThat(setting.isOn()).isTrue();
        assertThat(consent).isNotNull();

        sut.updateSettings(USER, new SettingsCommand(false, null, null, false));
        assertThat(setting.isOn()).isFalse();
        sut.updateSettings(USER, new SettingsCommand(true, null, null, false));
        assertThat(setting.isOn()).isTrue();
        assertThat(setting.getConsentAt()).isEqualTo(consent);
    }

    @Test
    @DisplayName("켜기 · 상한 바꾸기는 관문을 지나야 한다 — 끄기는 기능이 꺼져 있어도 된다")
    void gatesForTurningOnButNotOff() {
        willThrow(new BusinessException(DeskErrorCode.ASSISTANT_UNAVAILABLE)).given(access).requireUsable();
        UserAssistantSetting setting = stored(UserAssistantSetting.off(USER));
        setting.enable(LocalDateTime.now());

        assertCode(() -> sut.updateSettings(USER, new SettingsCommand(true, true, null, false)),
            DeskErrorCode.ASSISTANT_UNAVAILABLE);
        assertCode(() -> sut.updateSettings(USER, new SettingsCommand(null, null, new BigDecimal("0.5"), false)),
            DeskErrorCode.ASSISTANT_UNAVAILABLE);

        sut.updateSettings(USER, new SettingsCommand(false, null, null, false));
        assertThat(setting.isOn()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-0.10", "1.01", "2", "0.001", "100"})
    @DisplayName("하루 상한은 0 초과 ~ 1.00, 소수 둘째 자리까지")
    void costOutOfRange(String value) {
        assertCode(() -> sut.updateSettings(USER, new SettingsCommand(null, null, new BigDecimal(value), false)),
            DeskErrorCode.ASSISTANT_COST_OUT_OF_RANGE);
    }

    @Test
    @DisplayName("상한을 고르면 두 자리로 남고, 되돌리면 기본값")
    void costSetAndReset() {
        UserAssistantSetting setting = stored(UserAssistantSetting.off(USER));

        sut.updateSettings(USER, new SettingsCommand(null, null, new BigDecimal("0.5"), false));
        assertThat(setting.getDailyCostLimit()).isEqualTo(new BigDecimal("0.50"));
        sut.updateSettings(USER, new SettingsCommand(null, null, new BigDecimal("1.000"), false));
        assertThat(setting.getDailyCostLimit()).isEqualTo(new BigDecimal("1.00"));
        assertThat(sut.status(USER).dailyCostCustom()).isTrue();

        sut.updateSettings(USER, new SettingsCommand(null, null, null, true));
        assertThat(setting.getDailyCostLimit()).isNull();
        assertThat(sut.status(USER).dailyCostLimit()).isEqualByComparingTo("0.30");
    }

    @Test
    @DisplayName("키 — 관문(001 · 002)과 모양(005)을 먼저 본다")
    void keyGates() {
        assertCode(() -> sut.registerKey(USER, null), DeskErrorCode.ASSISTANT_KEY_FORMAT);
        willThrow(new BusinessException(DeskErrorCode.ASSISTANT_NOT_OPEN)).given(access).requireOpen(USER);
        assertCode(() -> sut.registerKey(USER, ModelKey.parse(MARK)), DeskErrorCode.ASSISTANT_NOT_OPEN);
        verify(checker, never()).check(any());
    }

    @Test
    @DisplayName("키 — Anthropic 이 거절하면 ASSIST_006, 확인 못 하면 ASSIST_007 — 둘 다 저장하지 않는다")
    void keyRejectedIsNotStored() {
        given(checker.check(any())).willReturn(Verdict.REJECTED);
        assertCode(() -> sut.registerKey(USER, ModelKey.parse(MARK)), DeskErrorCode.ASSISTANT_KEY_REJECTED);
        given(checker.check(any())).willReturn(Verdict.UNKNOWN);
        assertCode(() -> sut.registerKey(USER, ModelKey.parse(MARK)), DeskErrorCode.ASSISTANT_KEY_CHECK_FAILED);

        verify(credentialRepository, never()).save(any());
    }

    @Test
    @DisplayName("키 — 받아들여지면 암호문으로만 저장하고, 상태에는 등록 여부 · 시각만")
    void keyAcceptedIsStoredEncrypted() {
        given(checker.check(any())).willReturn(Verdict.ACCEPTED);

        sut.registerKey(USER, ModelKey.parse(MARK));

        ArgumentCaptor<UserAssistantCredential> saved = ArgumentCaptor.forClass(UserAssistantCredential.class);
        verify(credentialRepository).save(saved.capture());
        UserAssistantCredential credential = saved.getValue();
        assertThat(credential.getApiKeyEnc()).doesNotContain("MARK").isNotEqualTo(MARK);
        assertThat(cipher.decrypt(credential.getApiKeyEnc())).isEqualTo(MARK);
        assertThat(credential.isUsable()).isTrue();

        given(credentialRepository.findByUserRowId(USER)).willReturn(Optional.of(credential));
        Status status = sut.status(USER);
        assertThat(status.keyRegistered()).isTrue();
        assertThat(status.keyRegisteredAt()).isNotNull();
        assertThat(status.toString()).doesNotContain("MARK", credential.getApiKeyEnc(), "kkkk");
    }

    @Test
    @DisplayName("키 — 이미 있으면 바꾼다(거절 표시도 풀린다)")
    void keyReplace() {
        given(checker.check(any())).willReturn(Verdict.ACCEPTED);
        UserAssistantCredential existing = UserAssistantCredential.verified(USER, cipher.encrypt("old"), LocalDateTime.now());
        existing.markRejected();
        given(credentialRepository.findByUserRowId(USER)).willReturn(Optional.of(existing));

        sut.registerKey(USER, ModelKey.parse(MARK));

        assertThat(cipher.decrypt(existing.getApiKeyEnc())).isEqualTo(MARK);
        assertThat(existing.isUsable()).isTrue();
        verify(credentialRepository, never()).save(any());
    }

    @Test
    @DisplayName("키 지우기 · 해지 지우기는 관문을 보지 않고 행째 지운다")
    void deletes() {
        willThrow(new BusinessException(DeskErrorCode.ASSISTANT_UNAVAILABLE)).given(access).requireUsable();

        sut.deleteKey(USER);
        sut.deleteAllFor(USER);

        verify(credentialRepository, org.mockito.Mockito.times(2)).deleteByUserRowId(USER);
        verify(settingRepository).deleteByUserRowId(USER);
    }

    @Test
    @DisplayName("중계 허가 — 꺼짐 · 동의 없음은 ASSIST_003, 키 없음은 key_missing, 거절된 키는 key_invalid")
    void grantRefusals() {
        assertCode(() -> sut.grantFor(USER), DeskErrorCode.ASSISTANT_NOT_ENABLED);

        UserAssistantSetting setting = stored(UserAssistantSetting.off(USER));
        assertCode(() -> sut.grantFor(USER), DeskErrorCode.ASSISTANT_NOT_ENABLED);

        setting.enable(LocalDateTime.now());
        assertCode(() -> sut.grantFor(USER), DeskErrorCode.ASSISTANT_KEY_MISSING);

        UserAssistantCredential credential = UserAssistantCredential.verified(USER, cipher.encrypt(MARK), LocalDateTime.now());
        given(credentialRepository.findByUserRowId(USER)).willReturn(Optional.of(credential));
        RelayGrant grant = sut.grantFor(USER);
        assertThat(grant.key().reveal()).isEqualTo(MARK);
        assertThat(grant.dailyCostLimit()).isEqualByComparingTo("0.30");
        assertThat(grant.toString()).doesNotContain("MARK");

        sut.markKeyRejected(USER);
        assertCode(() -> sut.grantFor(USER), DeskErrorCode.ASSISTANT_KEY_INVALID);
    }

    @Test
    @DisplayName("중계 허가 — 암호문을 풀 수 없으면(암호화 키가 바뀜) key_invalid · 사람이 고른 상한을 쓴다")
    void grantUndecryptable() {
        UserAssistantSetting setting = stored(UserAssistantSetting.off(USER));
        setting.enable(LocalDateTime.now());
        setting.changeDailyCostLimit(new BigDecimal("0.75"));
        UserAssistantCredential broken = UserAssistantCredential.verified(USER, "bm90LWNpcGhlcnRleHQtYXQtYWxs", LocalDateTime.now());
        given(credentialRepository.findByUserRowId(USER)).willReturn(Optional.of(broken));
        assertCode(() -> sut.grantFor(USER), DeskErrorCode.ASSISTANT_KEY_INVALID);

        given(credentialRepository.findByUserRowId(USER)).willReturn(Optional.of(
            UserAssistantCredential.verified(USER, cipher.encrypt(MARK), LocalDateTime.now())));
        assertThat(sut.grantFor(USER).dailyCostLimit()).isEqualByComparingTo("0.75");
    }

    @Test
    @DisplayName("기본 상한 설정이 범위 밖이면 0.30")
    void defaultFallback() {
        properties.setDailyCostDefault(new BigDecimal("5"));
        assertThat(properties.effectiveDailyCostDefault()).isEqualByComparingTo("0.30");
        properties.setDailyCostDefault(new BigDecimal("0.10"));
        assertThat(properties.effectiveDailyCostDefault()).isEqualByComparingTo("0.10");
    }
}
