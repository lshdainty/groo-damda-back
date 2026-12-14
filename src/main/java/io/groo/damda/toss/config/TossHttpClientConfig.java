package io.groo.damda.toss.config;

import io.groo.damda.common.time.Sleeper;
import io.groo.damda.securities.client.http.GzipResponseDecodingInterceptor;
import io.groo.damda.toss.client.TossRateLimiters;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.DefaultUriBuilderFactory;

import java.time.Clock;

/**
 * 토스증권 Open API 클라이언트 설정<br>
 * 토스증권 서버와의 HTTP 통신을 위한 RestTemplate 빈을 등록한다.
 * 기존 SSO 클라이언트({@code ssoRestTemplate}) 패턴을 그대로 따른다.
 *
 * <p>조회 호출이 지나는 그룹별 유량 조절기({@link TossRateLimiters})도 여기서 만든다.
 */
@Configuration
public class TossHttpClientConfig {

    @Bean
    @Qualifier("tossRestTemplate")
    public RestTemplate tossRestTemplate(TossProperties tossProperties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(tossProperties.getConnectTimeout());
        factory.setReadTimeout(tossProperties.getReadTimeout());

        RestTemplate restTemplate = new RestTemplate(factory);
        // gzip 으로 온 오류 본문이 로그 상세 칸에서 깨지던 자리 — 응답 자리에서 푼다. 이유는 인터셉터 주석.
        restTemplate.getInterceptors().add(new GzipResponseDecodingInterceptor());
        // baseUrl 이 비어 있어도 빈 생성 자체는 막지 않는다(미설정 시 호출 시점에 가드).
        if (tossProperties.getBaseUrl() != null && !tossProperties.getBaseUrl().isBlank()) {
            restTemplate.setUriTemplateHandler(
                    new DefaultUriBuilderFactory(tossProperties.getBaseUrl()));
        }
        return restTemplate;
    }

    /**
     * 토스 그룹별 유량 조절기 — 사용자마다 그룹({@code TossRateLimitGroup})의 문서 한도 − 1 건.
     * 토큰 발급은 지나지 않는다 — 이유는 {@code TossHttpClient} 주석.
     */
    @Bean
    public TossRateLimiters tossRateLimiters(Clock clock, Sleeper sleeper) {
        return new TossRateLimiters(clock, sleeper);
    }
}
