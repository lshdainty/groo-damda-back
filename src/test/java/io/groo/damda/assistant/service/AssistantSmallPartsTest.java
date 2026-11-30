package io.groo.damda.assistant.service;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.client.AgentContract;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.dto.ModelKey;
import io.groo.damda.assistant.type.AssistantAudience;
import io.groo.damda.common.config.properties.AppProperties;
import io.groo.damda.common.crypto.AesGcmCipher;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.subscription.service.SubscriptionEntitlementService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 관문 · 사람 표 · 자리 · 키 값 — 작은 부품들. */
class AssistantSmallPartsTest {

    private static AssistantProperties usable() {
        AssistantProperties p = new AssistantProperties();
        p.setEnabled(true);
        p.setAgentUrl("http://damda-agent:8712");
        p.setServiceSecret("s".repeat(32));
        p.setCallerSecret("c".repeat(32));
        return p;
    }

    private static AesGcmCipher cipher(boolean configured) {
        AppProperties app = new AppProperties();
        if (configured) {
            app.getSecurity().setEncryptionKey(Base64.getEncoder().encodeToString(new byte[32]));
        }
        return new AesGcmCipher(app);
    }

    @SuppressWarnings("unchecked")
    private static AssistantAccessService access(AssistantProperties p, boolean cipherOk, SubscriptionEntitlementService subs) {
        ObjectProvider<SubscriptionEntitlementService> provider = mock(ObjectProvider.class);
        given(provider.getIfAvailable()).willReturn(subs);
        return new AssistantAccessService(p, cipher(cipherOk), provider);
    }

    @Test
    @DisplayName("기본 설정(아무 값 없음)은 쓸 수 없다 — 하나라도 빠지면 ASSIST_001")
    void usableNeedsEverything() {
        assertThat(new AssistantProperties().isUsable()).isFalse();
        assertThat(access(usable(), true, null).isUsable()).isTrue();
        assertThat(access(usable(), false, null).isUsable()).as("암호화 키 없음").isFalse();

        AssistantProperties off = usable();
        off.setEnabled(false);
        AssistantProperties noUrl = usable();
        noUrl.setAgentUrl("");
        AssistantProperties ftp = usable();
        ftp.setAgentUrl("ftp://x");
        AssistantProperties shortSecret = usable();
        shortSecret.setServiceSecret("s".repeat(31));
        AssistantProperties noCaller = usable();
        noCaller.setCallerSecret(null);
        for (AssistantProperties p : new AssistantProperties[]{off, noUrl, ftp, shortSecret, noCaller}) {
            AssistantAccessService a = access(p, true, null);
            assertThat(a.isUsable()).isFalse();
            assertThatThrownBy(a::requireUsable).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(DeskErrorCode.ASSISTANT_UNAVAILABLE));
        }
    }

    @Test
    @DisplayName("게이트 — 기본 NONE 은 아무도 · ALL 은 모두 · ENTITLED 는 구독 기능권한 ASSISTANT")
    void audience() {
        SubscriptionEntitlementService subs = mock(SubscriptionEntitlementService.class);
        given(subs.hasFeature(1L, "ASSISTANT")).willReturn(true);
        AssistantProperties p = usable();

        AssistantAccessService a = access(p, true, subs);
        assertThat(p.getAudience()).isEqualTo(AssistantAudience.NONE);
        assertThat(a.isOpenFor(1L)).isFalse();
        assertThatThrownBy(() -> a.requireOpen(1L)).isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(DeskErrorCode.ASSISTANT_NOT_OPEN));

        p.setAudience(AssistantAudience.ENTITLED);
        assertThat(a.isOpenFor(1L)).isTrue();
        assertThat(a.isOpenFor(2L)).isFalse();
        assertThat(access(p, true, null).isOpenFor(1L)).as("구독 서비스가 없으면 닫힘").isFalse();

        p.setAudience(AssistantAudience.ALL);
        assertThat(a.isOpenFor(2L)).isTrue();
        assertThat(a.isOpenFor(null)).isFalse();
        assertThat(a.isAvailableFor(2L)).isTrue();
        a.requireOpen(2L);
    }

    @Test
    @DisplayName("사람 표 — 같은 사람은 같은 표 · 사람마다 다름 · 비밀마다 다름 · 약속 모양 · 번호가 보이지 않음")
    void callerIds() {
        AssistantCallerIds ids = new AssistantCallerIds(usable());
        String a = ids.of(12345L);

        assertThat(ids.of(12345L)).isEqualTo(a);
        assertThat(ids.of(12346L)).isNotEqualTo(a);
        assertThat(AgentContract.CALLER_SHAPE.matcher(a).matches()).isTrue();
        assertThat(a).hasSize(43).doesNotContain("12345");

        AssistantProperties other = usable();
        other.setCallerSecret("d".repeat(32));
        assertThat(new AssistantCallerIds(other).of(12345L)).isNotEqualTo(a);

        assertThatThrownBy(() -> ids.of(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantCallerIds(new AssistantProperties()).of(1L))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("자리 — 사람당 · 전체 상한, 돌려주면 다시 잡힌다")
    void slots() {
        AssistantProperties p = new AssistantProperties();
        p.setMaxRelaysPerUser(2);
        p.setMaxRelaysTotal(3);
        RelaySlots slots = new RelaySlots(p);

        assertThat(slots.tryAcquire(1L)).isTrue();
        assertThat(slots.tryAcquire(1L)).isTrue();
        assertThat(slots.tryAcquire(1L)).as("사람당 2").isFalse();
        assertThat(slots.tryAcquire(2L)).isTrue();
        assertThat(slots.tryAcquire(3L)).as("전체 3").isFalse();
        assertThat(slots.inUseBy(1L)).isEqualTo(2);

        slots.release(1L);
        slots.release(9L); // 없는 사람 — 아무 일 없음
        assertThat(slots.tryAcquire(3L)).isTrue();
        slots.release(1L);
        slots.release(2L);
        slots.release(3L);
        assertThat(slots.inUse()).isZero();
        assertThat(slots.inUseBy(1L)).isZero();
    }

    @Test
    @DisplayName("키 값 — sk-ant- 앞머리 · 약속 모양 · 공백 정리 · toString 에 값이 없다")
    void modelKey() {
        ModelKey key = ModelKey.parse("  sk-ant-api03-MARK_" + "a".repeat(20) + "\n");

        assertThat(key).isNotNull();
        assertThat(key.reveal()).startsWith("sk-ant-api03-MARK_");
        assertThat(AgentContract.MODEL_KEY_SHAPE.matcher(key.reveal()).matches()).isTrue();
        assertThat(key.toString()).doesNotContain("MARK", "sk-ant");
        assertThat(key).isEqualTo(ModelKey.parse("sk-ant-api03-MARK_" + "a".repeat(20)));
        assertThat(key.hashCode()).isEqualTo(ModelKey.parse("sk-ant-api03-MARK_" + "a".repeat(20)).hashCode());

        assertThat(ModelKey.parse(null)).isNull();
        assertThat(ModelKey.parse("sk-ant-short")).isNull();
        assertThat(ModelKey.parse("ghp_" + "a".repeat(30))).as("다른 서비스의 비밀").isNull();
        assertThat(ModelKey.parse("sk-ant-" + "a".repeat(20) + " x")).isNull();
        assertThat(ModelKey.parse("sk-ant-" + "a".repeat(250))).as("256자 넘음").isNull();
    }
}
