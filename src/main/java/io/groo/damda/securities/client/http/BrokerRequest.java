package io.groo.damda.securities.client.http;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 증권사 호출 한 건의 모양 — 메서드 · 경로 · 쿼리 · 헤더 · 본문 · 유량 그룹.
 *
 * <p>경로의 동적 값은 {@code {placeholder}} 와 {@link #pathVar} 로, 쿼리 값은 {@link #query} 로 넣는다.
 * 둘 다 URI 변수로 바인딩돼 RestTemplate 이 <b>정확히 한 번만</b> 인코딩한다 — 문자열로 직접 이으면
 * 인코딩이 빠지거나 템플릿 주입이 생긴다. null 쿼리 값은 싣지 않는다(문서의 "선택" 파라미터).
 *
 * <p>{@code rateLimitGroup} 은 같은 사용자 키 안에서 한도를 따로 세는 API 묶음이다(토스: 문서의
 * Rate Limits Group). 전 API 합산 한도인 증권사(나무)는 null 이다.
 */
public final class BrokerRequest {

    private final HttpMethod method;
    private final String pathTemplate;
    private final Map<String, Object> pathVars = new LinkedHashMap<>();
    private final MultiValueMap<String, String> query = new LinkedMultiValueMap<>();
    private final HttpHeaders headers = new HttpHeaders();
    private Object body;
    private String rateLimitGroup;
    private Duration maxWait;

    private BrokerRequest(HttpMethod method, String pathTemplate) {
        this.method = Objects.requireNonNull(method, "method");
        this.pathTemplate = Objects.requireNonNull(pathTemplate, "pathTemplate");
    }

    public static BrokerRequest get(String pathTemplate) {
        return new BrokerRequest(HttpMethod.GET, pathTemplate);
    }

    public static BrokerRequest post(String pathTemplate) {
        return new BrokerRequest(HttpMethod.POST, pathTemplate);
    }

    /** 경로 {@code {name}} 자리에 들어갈 값. */
    public BrokerRequest pathVar(String name, Object value) {
        pathVars.put(name, value);
        return this;
    }

    /** 쿼리 하나. 값이 null 이면 싣지 않는다. 숫자 · 불리언은 문자열로 바꿔 싣는다. */
    public BrokerRequest query(String name, Object value) {
        if (value != null) {
            query.add(name, String.valueOf(value));
        }
        return this;
    }

    /** 요청 헤더 하나(인증 헤더는 여기 넣지 않는다 — 토큰 담당자가 붙인다). 값이 null 이면 싣지 않는다. */
    public BrokerRequest header(String name, Object value) {
        if (value != null) {
            headers.set(name, String.valueOf(value));
        }
        return this;
    }

    /** JSON 본문. 있으면 {@code Content-Type: application/json} 이 붙는다. */
    public BrokerRequest body(Object body) {
        this.body = body;
        return this;
    }

    public BrokerRequest rateLimitGroup(String group) {
        this.rateLimitGroup = group;
        return this;
    }

    /** 유량 자리를 기다릴 상한. 설정값보다 길게 줘도 설정값을 넘지 않는다. null 이면 설정값. */
    public BrokerRequest maxWait(Duration maxWait) {
        this.maxWait = maxWait;
        return this;
    }

    public HttpMethod method() {
        return method;
    }

    public String pathTemplate() {
        return pathTemplate;
    }

    public Map<String, Object> pathVars() {
        return pathVars;
    }

    public MultiValueMap<String, String> query() {
        return query;
    }

    public HttpHeaders headers() {
        return headers;
    }

    public Object body() {
        return body;
    }

    public String rateLimitGroup() {
        return rateLimitGroup;
    }

    public Duration maxWait() {
        return maxWait;
    }
}
