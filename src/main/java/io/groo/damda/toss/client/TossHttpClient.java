package io.groo.damda.toss.client;

import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.http.AbstractBrokerHttpClient;
import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.toss.client.dto.TossEnvelope;
import io.groo.damda.toss.client.dto.TossErrorBody;
import io.groo.damda.toss.config.TossProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

/**
 * 토스증권 Open API 봉투 담당 — 공통 일(설정 · 인증 · 유량 · 401 · 오류 변환)은 {@link AbstractBrokerHttpClient}
 * 가 하고 여기서는 토스만의 것만 한다.
 *
 * <ul>
 *   <li><b>성공 봉투</b> — 200 은 언제나 {@code {"result": ...}} 다. 벗겨서 {@code result} 만 돌려준다.</li>
 *   <li><b>계좌 헤더</b> — 계좌 · 자산 · 내역 API 는 {@code X-Tossinvest-Account}(accountSeq)를 받는다.</li>
 *   <li><b>유량 그룹</b> — 호출마다 문서의 그룹({@link TossRateLimitGroup})을 받아 그 그룹 조절기를 지난다.</li>
 *   <li><b>429 뒤 쉬는 시간</b> — 토스가 주는 {@code Retry-After}(초)만큼. 없거나 못 읽으면
 *       {@code app.toss.rate-limit-backoff-ms}.</li>
 *   <li><b>오류 본문</b> — {@code {"error": {code, message, requestId}}} 를 <b>로그에만</b> 남긴다.
 *       사용자에게는 i18n 메시지만 나간다(업스트림 문구를 그대로 릴레이하지 않는다).</li>
 * </ul>
 *
 * <p><b>토큰 발급은 조절기를 지나지 않는다</b>({@code TossTokenManager} 가 따로 부른다). 토큰은 24시간 캐시돼
 * 하루 한 번꼴이고 AUTH 그룹(초당 5)은 조회와 따로 세며, 발급이 막히면 모든 조회가 401 로 죽는다.
 */
@Component
public class TossHttpClient extends AbstractBrokerHttpClient {

    static final String ACCOUNT_HEADER = "X-Tossinvest-Account";

    private final TossProperties tossProperties;
    private final TossRateLimiters rateLimiters;

    public TossHttpClient(@Qualifier("tossRestTemplate") RestTemplate tossRestTemplate,
                          BrokerTokenManagers tokenManagers,
                          TossProperties tossProperties,
                          TossRateLimiters rateLimiters) {
        super(SecuritiesBroker.TOSS, tossRestTemplate, tokenManagers.of(SecuritiesBroker.TOSS));
        this.tossProperties = tossProperties;
        this.rateLimiters = rateLimiters;
    }

    /**
     * 토스 API 한 건(GET · POST 모두). {@code result} 를 벗겨 돌려준다.
     *
     * @param group      문서의 Rate Limits Group
     * @param accountSeq 계좌 귀속 API 면 accountSeq(→ {@code X-Tossinvest-Account}), 아니면 null
     * @param request    경로 · 쿼리 · 본문
     */
    public <T> T call(Long userRowId, TossRateLimitGroup group, Long accountSeq, BrokerRequest request,
                      ParameterizedTypeReference<TossEnvelope<T>> typeRef) {
        request.rateLimitGroup(group.name()).header(ACCOUNT_HEADER, accountSeq);
        ResponseEntity<TossEnvelope<T>> response = exchange(userRowId, request, typeRef);
        TossEnvelope<T> body = response.getBody();
        return body == null ? null : body.result();
    }

    @Override
    protected String brokerLabel() {
        return "토스증권";
    }

    @Override
    protected boolean isConfigured() {
        return tossProperties.isConfigured();
    }

    @Override
    protected String configKey() {
        return "app.toss.base-url";
    }

    @Override
    protected SlidingWindowRateLimiter rateLimiter(String group) {
        return rateLimiters.of(TossRateLimitGroup.valueOf(group));
    }

    @Override
    protected Duration defaultMaxWait() {
        return Duration.ofMillis(Math.max(0, tossProperties.getRateLimitMaxWaitMs()));
    }

    /**
     * 문서: "429 수신 시 Retry-After 헤더 값만큼 대기". 값은 초(정수)다. 없거나 숫자가 아니면
     * 설정값(1초 — 문서 권고 백오프의 첫 칸)으로 막는다. 0 이하면 설정값을 쓴다 — 0 초 벌점은 곧바로 다시 치게 둔다.
     */
    @Override
    protected Duration backoffAfterRateLimited(HttpStatusCodeException e) {
        Duration fallback = Duration.ofMillis(Math.max(0, tossProperties.getRateLimitBackoffMs()));
        HttpHeaders headers = e.getResponseHeaders();
        String raw = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            long seconds = Long.parseLong(raw.trim());
            return seconds > 0 ? Duration.ofSeconds(seconds) : fallback;
        } catch (NumberFormatException ignore) {
            // HTTP-date 형식은 문서에 없다. 모르는 형식이면 설정값으로 막는다.
            return fallback;
        }
    }

    /** {@code {"error": {...}}} 에서 code · message · requestId 를 꺼낸다(로그 전용). */
    @Override
    protected String describeError(HttpStatusCodeException e) {
        TossErrorBody errorBody = e.getResponseBodyAs(TossErrorBody.class);
        if (errorBody == null || errorBody.error() == null) {
            return null;
        }
        TossErrorBody.ApiError err = errorBody.error();
        return "code=" + err.code() + ", message=" + err.message() + ", requestId=" + err.requestId();
    }
}
