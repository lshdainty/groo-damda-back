package io.groo.damda.assistant.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;

/**
 * 챗봇 · Anthropic 으로 나가는 HTTP 클라이언트(담다 챗봇 13-②).
 *
 * <p><b>왜 다른 외부 연동처럼 {@code RestTemplate + SimpleClientHttpRequestFactory} 가 아닌가.</b> 흘려보내기는 손님이
 * 끊으면 챗봇 쪽 연결도 닫아야 한다. {@code SimpleClientHttpResponse.close()} 는 닫기 전에 남은 본문을 끝까지 읽어
 * 버리고(drain) — 챗봇은 최대 60초 동안 답을 만들므로 닫기가 그만큼 걸린다 — {@code HttpURLConnection} 은 GET 에서
 * 리다이렉트를 따라가고 시스템 프록시 설정을 읽는다. JDK 의 {@link HttpClient} 는 본문 스트림을 닫으면 연결을
 * 끊고(남은 본문을 읽지 않는다), 리다이렉트를 따라가지 않게 · 프록시를 쓰지 않게 못 박을 수 있다. JDK 안의 것이라
 * 새 의존성이 아니다.
 *
 * <ul>
 *   <li>리다이렉트 {@link HttpClient.Redirect#NEVER} — 3xx 는 그대로 실패로 본다.</li>
 *   <li>프록시 {@link HttpClient.Builder#NO_PROXY} — 환경의 프록시 설정을 읽지 않는다.</li>
 *   <li>HTTP/1.1 고정 — {@code http://} 에 h2c 업그레이드 머리말을 붙이지 않는다.</li>
 *   <li>연결 시간 한도는 설정값. 응답 시간 한도는 요청마다 건다.</li>
 * </ul>
 * 클라이언트는 둘이다 — 챗봇(안쪽 망)과 Anthropic(바깥) 이 서로의 연결을 나눠 쓰지 않게.
 */
@Configuration
public class AssistantHttpConfig {

    @Bean
    @Qualifier("assistantAgentHttpClient")
    public HttpClient assistantAgentHttpClient(AssistantProperties properties) {
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(properties.getConnectTimeout())
            .build();
    }

    @Bean
    @Qualifier("assistantModelCheckHttpClient")
    public HttpClient assistantModelCheckHttpClient(AssistantProperties properties) {
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(properties.getModelCheckTimeout())
            .build();
    }
}
