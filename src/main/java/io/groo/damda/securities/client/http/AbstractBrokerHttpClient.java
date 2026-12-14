package io.groo.damda.securities.client.http;

import io.groo.core.exception.ExternalServiceException;
import io.groo.core.logging.UpstreamErrorLog;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.BrokerTokenManager;
import io.groo.damda.securities.client.ratelimit.RateLimitKey;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 증권사 통신 공통 틀(L0). 증권사 API 를 부르는 모든 호출이 이 한 자리({@link #exchange})를 지난다.
 *
 * <h2>여기서 하는 일 — 증권사와 무관한 것</h2>
 * <ol>
 *   <li><b>설정 검사</b> — base URL 이 비었으면 부르지 않고 {@code SECURITIES_NOT_CONFIGURED}.</li>
 *   <li><b>유량</b> — {@link SlidingWindowRateLimiter} 의 자리를 얻은 뒤에만 나간다. 키는 증권사 × 사용자 × 그룹
 *       ({@link RateLimitKey}). 못 얻으면 부르지 않고 {@link BrokerRateLimitException#selfThrottled}.</li>
 *   <li><b>인증 헤더</b> — {@link BrokerTokenManager#authHeaders}. 구성은 토큰 담당자가 정한다.</li>
 *   <li><b>토큰 거절</b> — 401, 또는 증권사가 따로 정한 "토큰 무효" 응답({@link #tokenRejection} 훅. 나무는
 *       400 + {@code IGW40043} 등). {@link BrokerTokenManager#invalidateOnUnauthorized} 가 true 일 때만 1회 재시도.
 *       방금 발급한 토큰으로도 거절되면 담당자가 거절한다(쿨다운) — 무조건 버리고 다시 치면 같은 거절에 재발급만
 *       쌓인다(나무는 발급 한 번이 사용자 알림톡 한 건). 예전 토스 클라이언트는 무조건 버렸는데 이 규칙으로 맞췄다.</li>
 *   <li><b>오류 변환</b> — 토큰 거절 · 403 → {@code SECURITIES_AUTH_EXPIRED}(다시 연결 안내), 429 →
 *       {@link BrokerRateLimitException}(+ 그 키 벌점), 나머지 → {@code SECURITIES_API_ERROR}.</li>
 *   <li><b>비밀값 가림</b> — 로그와 cause 는 {@link UpstreamErrorLog} 를 지난다. Spring 은 응답 본문을 예외
 *       메시지에 통째로 싣고 core 의 예외 핸들러는 {@code ExternalServiceException} 을 객체째 찍는다 — 가리지
 *       않으면 계좌번호 · 고객번호가 {@code Caused by:} 줄에 그대로 남는다.</li>
 * </ol>
 *
 * <h2>증권사 구현이 하는 일 — 봉투만</h2>
 * 성공 봉투를 벗기고(토스 {@code {result}} · 나무 {@code Output_0}), 본문으로 성공을 판정하고(나무는 200 으로도
 * 실패한다 — {@link #verifyBody}), 그 증권사만의 헤더를 붙인다(토스 계좌 헤더 · 나무 연속조회 헤더).
 * 한도와 429 뒤 쉬는 시간은 증권사 문서가 다르므로 훅으로 받는다.
 *
 * <p>로그는 구현 클래스 이름으로 남는다({@code getClass()}) — 운영 로그에서 어느 증권사인지 바로 보이게.
 */
public abstract class AbstractBrokerHttpClient {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    private final SecuritiesBroker broker;
    private final RestTemplate restTemplate;
    private final BrokerTokenManager tokenManager;

    protected AbstractBrokerHttpClient(SecuritiesBroker broker, RestTemplate restTemplate,
                                       BrokerTokenManager tokenManager) {
        this.broker = broker;
        this.restTemplate = restTemplate;
        this.tokenManager = tokenManager;
    }

    // ─────────────── 증권사 구현이 채우는 자리 ───────────────

    /** 로그에 쓸 이름(예: 토스증권). */
    protected abstract String brokerLabel();

    /** 필수 설정(base URL)이 들어왔는지. */
    protected abstract boolean isConfigured();

    /** 설정 키 안내(로그용, 예: {@code app.toss.base-url}). */
    protected abstract String configKey();

    /** 이 그룹의 유량 조절기. 그룹이 없는 증권사는 null 을 받는다. */
    protected abstract SlidingWindowRateLimiter rateLimiter(String group);

    /** 자리 대기 상한(설정값). 요청이 더 짧게 달라고 하면 그만큼만 기다린다. */
    protected abstract Duration defaultMaxWait();

    /** 상류 429 뒤 그 키를 막을 시간. 토스는 {@code Retry-After}, 나무는 설정값. */
    protected abstract Duration backoffAfterRateLimited(HttpStatusCodeException e);

    /**
     * 200 응답 본문으로 성공을 판정한다. 실패면 {@link ExternalServiceException} 을 던진다.
     * 기본은 아무것도 안 한다(상태코드가 곧 성공인 증권사).
     */
    protected void verifyBody(BrokerRequest request, ResponseEntity<?> response) {
    }

    /** 오류 본문에서 진단용 한 줄을 꺼낸다(로그 전용 — 응답엔 안 나간다). 못 꺼내면 null. */
    protected String describeError(HttpStatusCodeException e) {
        return null;
    }

    /**
     * 이 오류 응답이 <b>"토큰이 거절됐다"</b> 는 뜻인지. 맞으면 재발급 로그에 쓸 한 줄 설명을, 아니면 null 을 준다.
     *
     * <p>기본은 401 하나다(토스). 401 이 아닌 상태로 토큰 무효를 알리는 증권사만 덮어쓴다 — 나무는 토큰이 무효가
     * 되면 <b>400</b> + {@code rsp_cd=IGW40043} 을 준다. 이걸 놓치면 401 이 영영 오지 않으니 캐시 토큰이 만료될
     * 때까지(최대 24시간) 그 사용자의 모든 호출이 실패한다.
     *
     * <p>여기서 null 이 아니면 토큰 담당자({@link BrokerTokenManager#invalidateOnUnauthorized})가 버릴지 정한다.
     * 그러니 <b>좁게</b> 답해야 한다 — 토큰 문제가 아닌 400 을 여기 넣으면 실패는 그대로인 채 재발급만 쌓인다.
     * 본문 파싱이 실패하면 거절이 아닌 것으로 본다(호출부가 예외를 삼킨다).
     */
    protected String tokenRejection(HttpStatusCodeException e) {
        return e.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value() ? "401" : null;
    }

    // ─────────────── 공통 흐름 ───────────────

    public SecuritiesBroker broker() {
        return broker;
    }

    /**
     * 호출 한 건. 응답 헤더가 필요한 곳(연속조회)이 있어 {@link ResponseEntity} 를 통째로 돌려준다.
     */
    protected final <R> ResponseEntity<R> exchange(Long userRowId, BrokerRequest request,
                                                   ParameterizedTypeReference<R> typeRef) {
        ensureConfigured();
        return execute(userRowId, request, typeRef, true);
    }

    private void ensureConfigured() {
        if (!isConfigured()) {
            log.warn("{} 연동 설정({})이 비어 있습니다", brokerLabel(), configKey());
            throw new ExternalServiceException(DeskErrorCode.SECURITIES_NOT_CONFIGURED);
        }
    }

    private <R> ResponseEntity<R> execute(Long userRowId, BrokerRequest request,
                                          ParameterizedTypeReference<R> typeRef, boolean retryOnUnauthorized) {
        // 401 재시도도 한 건이다 — 재귀로 다시 들어와 자리를 또 얻는다.
        acquireSlot(userRowId, request);

        HttpHeaders headers = new HttpHeaders();
        headers.addAll(tokenManager.authHeaders(userRowId));
        headers.addAll(request.headers());
        if (request.body() != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }

        Map<String, Object> uriVars = new HashMap<>(request.pathVars());
        String uriTemplate = buildUriTemplate(request, uriVars);
        String path = request.pathTemplate();

        try {
            ResponseEntity<R> response = restTemplate.exchange(uriTemplate, request.method(),
                new HttpEntity<>(request.body(), headers), typeRef, uriVars);
            verifyBody(request, response);
            return response;
        } catch (HttpStatusCodeException e) {
            // 증권사가 "이 토큰은 무효다" 라고 말했는지는 구현이 안다(401, 나무는 400 + IGW40043 등).
            // 버릴지 말지는 토큰 담당자가 정한다. 그 밖의 429·5xx·4xx 는 토큰 문제가 아니라 캐시를 그대로 둔다.
            String rejection = tokenRejectionOf(e);
            if (rejection != null && retryOnUnauthorized && tokenManager.invalidateOnUnauthorized(userRowId)) {
                log.info("{} {}, 재발급 후 1회 재시도: path={}, userRowId={}", brokerLabel(), rejection, path, userRowId);
                return execute(userRowId, request, typeRef, false);
            }
            throw toExternalException(e, request, userRowId, rejection != null);
        } catch (RestClientException e) {
            // 타임아웃·연결 실패도 토큰 문제가 아니다 — 여기서 무효화하면 멀쩡한 토큰을 버린다.
            RestClientException safe = UpstreamErrorLog.redact(e);
            log.error("{} API 호출 실패: path={}, 원인={}", brokerLabel(), path, safe.getMessage());
            throw new ExternalServiceException(DeskErrorCode.SECURITIES_API_ERROR, safe);
        }
    }

    /** 훅의 본문 파싱이 깨져도 원래 오류 변환은 그대로 가야 한다 — 그땐 토큰 거절이 아닌 것으로 본다. */
    private String tokenRejectionOf(HttpStatusCodeException e) {
        try {
            return tokenRejection(e);
        } catch (RuntimeException ignore) {
            return null;
        }
    }

    private RateLimitKey limitKey(Long userRowId, String group) {
        return new RateLimitKey(broker, userRowId, group);
    }

    /**
     * 유량 자리를 얻는다. 못 얻으면 <b>부르지 않고</b> 던진다 — 호출부는 상류 429 와 같은 길로 처리한다.
     * 이 경고는 조절이 제 일을 한 기록이라 ERROR 가 아니다.
     */
    private void acquireSlot(Long userRowId, BrokerRequest request) {
        String group = request.rateLimitGroup();
        SlidingWindowRateLimiter limiter = rateLimiter(group);
        Duration wait = capWait(request.maxWait());
        if (!limiter.acquire(limitKey(userRowId, group), wait)) {
            log.warn("{} 호출 보류 - 초당 {}건 자리를 {}ms 안에 못 얻어 부르지 않았다: path={}, group={}, userRowId={}",
                brokerLabel(), limiter.permitsPerWindow(), wait.toMillis(), request.pathTemplate(), group, userRowId);
            throw BrokerRateLimitException.selfThrottled(broker);
        }
    }

    private Duration capWait(Duration requested) {
        Duration cap = defaultMaxWait();
        if (requested == null) {
            return cap;
        }
        if (requested.isNegative()) {
            return Duration.ZERO;
        }
        return requested.compareTo(cap) < 0 ? requested : cap;
    }

    /**
     * 상태코드로 실패한 호출을 우리 예외로 바꾼다.
     *
     * <p><b>토큰 거절({@link #tokenRejection})·403 은 {@code SECURITIES_AUTH_EXPIRED}</b> — 토큰 만료 · 키 무효 ·
     * 권한 회수라 다시 연결해야 한다. 그 밖에는 본문 코드와 무관하게 상태가 우선이다.
     *
     * <p><b>429 는 WARN 한 줄 + 그 키 벌점.</b> 조절이 도는 한 "예상된 거절" 이고, ERROR 로 두면 진짜 장애
     * (5xx · 인증 실패)가 묻힌다. 토큰은 건드리지 않는다(공식 안내: 429 에 재발급 금지).
     */
    private ExternalServiceException toExternalException(HttpStatusCodeException e, BrokerRequest request,
                                                         Long userRowId, boolean tokenRejected) {
        RestClientException safe = UpstreamErrorLog.redact(e);
        int status = e.getStatusCode().value();
        String path = request.pathTemplate();
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            Duration backoff = backoffAfterRateLimited(e);
            rateLimiter(request.rateLimitGroup()).penalize(limitKey(userRowId, request.rateLimitGroup()), backoff);
            log.warn("{} 유량 초과(429) - 이 사용자 호출을 {}ms 막는다: path={}, group={}, userRowId={}",
                brokerLabel(), backoff.toMillis(), path, request.rateLimitGroup(), userRowId);
            return BrokerRateLimitException.rejectedUpstream(broker, safe);
        }
        String detail = null;
        try {
            detail = describeError(e);
        } catch (RuntimeException ignore) {
            // 진단용 파싱 실패는 무시하고 상태코드로만 남긴다.
        }
        log.error("{} API 오류: path={}, status={}, 상세={}, 원인={}", brokerLabel(), path, status,
            detail != null ? UpstreamErrorLog.safe(detail) : "(없음)", safe.getMessage());
        boolean authFailure = tokenRejected
            || status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value();
        return new ExternalServiceException(
            authFailure ? DeskErrorCode.SECURITIES_AUTH_EXPIRED : DeskErrorCode.SECURITIES_API_ERROR, safe);
    }

    /**
     * base URL 은 RestTemplate 의 UriTemplateHandler 가 앞에 붙인다.
     * 쿼리 값은 placeholder 로 바인딩해 RestTemplate 이 한 번만 인코딩하도록 한다.
     */
    private static String buildUriTemplate(BrokerRequest request, Map<String, Object> uriVars) {
        if (request.query().isEmpty()) {
            return request.pathTemplate();
        }
        StringBuilder sb = new StringBuilder(request.pathTemplate());
        boolean first = true;
        int idx = 0;
        for (Map.Entry<String, List<String>> entry : request.query().entrySet()) {
            for (String value : entry.getValue()) {
                sb.append(first ? '?' : '&');
                String placeholder = "q" + (idx++);
                sb.append(entry.getKey()).append("={").append(placeholder).append('}');
                uriVars.put(placeholder, value);
                first = false;
            }
        }
        return sb.toString();
    }
}
