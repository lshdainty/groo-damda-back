package io.groo.damda.securities.config;

import io.groo.damda.common.time.Sleeper;
import io.groo.damda.namu.client.NamuJson;
import io.groo.damda.securities.client.http.GzipResponseDecodingInterceptor;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.DefaultUriBuilderFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;

/**
 * 나무증권 Open API 클라이언트 설정. 토스({@code tossRestTemplate}) 패턴을 그대로 따르되
 * <b>템플릿이 둘</b>이다.
 *
 * <ul>
 *   <li>{@code namuRestTemplate} — 조회. 환경에 따라 운영·모의투자 도메인이 갈린다.</li>
 *   <li>{@code namuAuthRestTemplate} — 토큰 발급. <b>항상 운영</b>이다(모의투자 미제공).</li>
 * </ul>
 *
 * <p>하나로 합치면 환경을 모의로 돌리는 순간 토큰 발급까지 moapi 로 나가 인증부터 죽는다.
 *
 * <p>조회 호출이 지나는 유량 조절기({@code namuRateLimiter})도 여기서 만든다.
 */
@Slf4j
@Configuration
public class NamuHttpClientConfig {

    /** 나무 REST 한도 — AppKey 하나당 모든 API 합산 초당 5건. 이보다 크게 주면 429 를 부를 뿐이다. */
    static final int NAMU_MAX_PER_SECOND = 5;

    @Bean
    @Qualifier("namuRestTemplate")
    public RestTemplate namuRestTemplate(NamuProperties namuProperties) {
        return build(namuProperties, namuProperties.getBaseUrl());
    }

    @Bean
    @Qualifier("namuAuthRestTemplate")
    public RestTemplate namuAuthRestTemplate(NamuProperties namuProperties) {
        return build(namuProperties, namuProperties.getAuthBaseUrl());
    }

    /**
     * 나무 조회 유량 조절기 — 사용자(AppKey)마다 1초 창에 {@code app.namu.rate-limit-per-second} 건.
     * 토큰 발급({@code namuAuthRestTemplate})은 지나지 않는다 — 이유는 {@code NamuHttpClient} 주석.
     */
    @Bean
    @Qualifier("namuRateLimiter")
    public SlidingWindowRateLimiter namuRateLimiter(NamuProperties namuProperties, Clock clock, Sleeper sleeper) {
        int configured = namuProperties.getRateLimitPerSecond();
        int permits = Math.clamp(configured, 1, NAMU_MAX_PER_SECOND);
        if (permits != configured) {
            log.warn("나무증권 초당 호출 수(app.namu.rate-limit-per-second={})가 1~{} 밖이라 {} 로 맞춘다",
                configured, NAMU_MAX_PER_SECOND, permits);
        }
        return new SlidingWindowRateLimiter(permits, Duration.ofSeconds(1), clock, sleeper);
    }

    private static RestTemplate build(NamuProperties namuProperties, String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(namuProperties.getConnectTimeout());
        factory.setReadTimeout(namuProperties.getReadTimeout());

        RestTemplate restTemplate = new RestTemplate(factory);
        // JSON 변환기만 나무용 설정으로 바꾼다(객체/배열 혼동 · 문자열 숫자를 너그럽게) — 이유는 NamuJson 주석.
        restTemplate.getMessageConverters().replaceAll(c -> c instanceof JacksonJsonHttpMessageConverter
            ? new JacksonJsonHttpMessageConverter(NamuJson.configure(JsonMapper.builder()))
            : c);
        // gzip 으로 온 응답을 푼다 — 토큰 무효 판정(rsp_cd)이 오류 본문을 읽어야 해서다. 이유는 인터셉터 주석.
        restTemplate.getInterceptors().add(new GzipResponseDecodingInterceptor());
        // baseUrl 이 비어 있어도 빈 생성 자체는 막지 않는다(미설정 시 호출 시점에 가드).
        if (baseUrl != null && !baseUrl.isBlank()) {
            restTemplate.setUriTemplateHandler(new DefaultUriBuilderFactory(baseUrl));
        }
        return restTemplate;
    }
}
