package io.groo.damda.toss.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 토스증권 Open API 연동 설정<br>
 * {@code app.toss.*} 프로퍼티를 바인딩한다. 인증정보(client_id/client_secret)는 서버 공용 키가 아니라
 * 사용자가 등록한 본인 키(암호화 저장)를 사용하므로 여기엔 base URL·타임아웃만 둔다.
 *
 * @see <a href="https://developers.tossinvest.com/docs">토스증권 Open API</a>
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.toss")
public class TossProperties {

    /** 토스증권 Open API base URL (예: https://openapi.tossinvest.com) */
    private String baseUrl;

    /** 연결 타임아웃 (ms) */
    private int connectTimeout = 5000;

    /** 응답 타임아웃 (ms) */
    private int readTimeout = 10000;

    /**
     * 유량 자리 하나를 기다릴 수 있는 최대 시간 (ms). 못 얻으면 <b>부르지 않고</b> 유량 제한(429)과 같은 예외를 낸다.
     *
     * <p>1200 인 근거는 나무와 같다 — 벌점이 없으면 창 하나(1초, 한도 1 그룹은 1.2초)가 지나면 자리는 반드시
     * 난다. 더 길게 두면 429 벌점 중에 톰캣 스레드를 붙잡는다.
     */
    private long rateLimitMaxWaitMs = 1200;

    /**
     * 상류 429 에 {@code Retry-After} 가 없거나 읽을 수 없을 때 그 사용자 · 그룹을 막는 시간 (ms).
     * 문서 권고가 "Retry-After 만큼 대기, 없으면 1초부터 지수 백오프" 라 첫 칸인 1초다.
     */
    private long rateLimitBackoffMs = 1000;

    /**
     * 연동에 필요한 필수 설정(base URL)이 주입되었는지 여부.
     * 미설정 시 토큰 발급을 시도하지 않고 명확한 에러를 던지기 위한 가드.
     */
    public boolean isConfigured() {
        return hasText(baseUrl);
    }

    private static boolean hasText(String v) {
        return v != null && !v.isBlank();
    }
}
