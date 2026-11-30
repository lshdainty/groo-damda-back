package io.groo.damda.assistant.service;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.common.crypto.AesGcmCipher;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.subscription.service.SubscriptionEntitlementService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * 챗봇 문 앞의 두 관문 — 기능이 켜져 있나(ASSIST_001), 이 사람에게 열려 있나(ASSIST_002).
 *
 * <p>대상은 설정값이다({@code app.assistant.audience}, 사용자 결정 13). {@code ENTITLED} 는 증권 기능과 같은 구독
 * 게이트(활성 구독의 기능권한)를 {@value #FEATURE} 코드로 탄다 — 구독 플랜의 {@code features} 에 그 코드를 넣으면 열린다.
 * 구독 서비스는 지연 조회한다(슬라이스 테스트 · 기동 순서에서 JPA 를 끌어오지 않게 — 게이트 선례 그대로).
 */
@Service
@RequiredArgsConstructor
public class AssistantAccessService {

    /** 구독 플랜 features 에 넣는 기능권한 코드. */
    public static final String FEATURE = "ASSISTANT";

    private final AssistantProperties properties;
    private final AesGcmCipher cipher;
    private final ObjectProvider<SubscriptionEntitlementService> entitlements;

    /** 기능 스위치 · 챗봇 주소 · 두 비밀 · 암호화 키가 다 있나. */
    public boolean isUsable() {
        return properties.isUsable() && cipher.isConfigured();
    }

    public void requireUsable() {
        if (!isUsable()) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_UNAVAILABLE);
        }
    }

    /** 이 사람에게 열려 있나 — 설정의 대상으로만 가른다. */
    public boolean isOpenFor(Long userRowId) {
        if (userRowId == null) {
            return false;
        }
        return switch (properties.getAudience()) {
            case ALL -> true;
            case ENTITLED -> {
                SubscriptionEntitlementService service = entitlements.getIfAvailable();
                yield service != null && service.hasFeature(userRowId, FEATURE);
            }
            case NONE -> false;
        };
    }

    public void requireOpen(Long userRowId) {
        if (!isOpenFor(userRowId)) {
            throw new BusinessException(DeskErrorCode.ASSISTANT_NOT_OPEN);
        }
    }

    /** 켜져 있고 이 사람에게 열려 있다 — 상태 응답의 {@code available}. */
    public boolean isAvailableFor(Long userRowId) {
        return isUsable() && isOpenFor(userRowId);
    }
}
