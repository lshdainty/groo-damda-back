package io.groo.damda.securities.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 증권사 무관 설정. {@code app.securities.*} 를 바인딩한다.
 *
 * <p>{@code app.securities.token-store} 는 여기 두지 않는다 — 토큰 저장소 빈을 고르는
 * {@code @ConditionalOnProperty} 가 직접 읽는다.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.securities")
public class SecuritiesProperties {

    /**
     * 16시 평가 스냅샷이 시세가 빠진 종목을 다시 물을 때까지 쉬는 시간 (ms).
     *
     * <p>빠지는 이유는 대개 증권사 유량 제한이다(나무: 사용자당 초당 5건 · 429 뒤 2초 벌점). 1초 창이 두세 번
     * 지나면 확실히 풀리므로 3초를 쉰다. 짧으면 같은 제한에 또 걸리고, 길면 사용자가 많을 때 배치가 늘어진다
     * (사용자마다 최대 {@link #snapshotPriceRetries} 번).
     */
    private long snapshotRetryDelayMs = 3000;

    /** 스냅샷 시세 재시도 횟수(첫 조회 제외). 두 번이면 벌점(2초)이 끝난 뒤 두 번 더 묻는다. */
    private int snapshotPriceRetries = 2;
}
