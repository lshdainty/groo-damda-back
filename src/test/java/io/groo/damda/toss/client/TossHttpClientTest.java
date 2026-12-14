package io.groo.damda.toss.client;

import io.groo.core.exception.ExternalServiceException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.toss.client.dto.TossEnvelope;
import io.groo.damda.toss.support.TossUpstreamFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 토스 봉투 담당 + L0 공통 틀을 토스 쪽에서 본다 — 401 쿨다운 재시도, 429 벌점({@code Retry-After}),
 * 오류 코드 변환, 계좌 헤더, 그룹별 유량 조절기.
 *
 * <p>토스 저수준 클라이언트 테스트를 L0 위로 옮겼다. 바뀐 것은 둘이다 — ① 401 은 이제 무조건 버리지 않고
 * {@code invalidateOnUnauthorized} 가 true 일 때만 재시도한다(나무와 같은 규칙), ② 429 는 같은 에러코드를 든 채
 * {@link BrokerRateLimitException} 이 된다(응답 코드는 그대로 {@code SECURITIES_API_ERROR}).
 */
@DisplayName("TossHttpClient — 봉투 · 오류 변환 · 유량")
class TossHttpClientTest {

    private static final String BASE = TossUpstreamFixture.BASE;
    private static final String PATH = "/api/v1/market-info";
    private static final long USER = TossUpstreamFixture.USER;
    private static final ParameterizedTypeReference<TossEnvelope<String>> TYPE = new ParameterizedTypeReference<>() {};

    private TossUpstreamFixture f;
    private MockRestServiceServer server;
    private TossHttpClient sut;

    @BeforeEach
    void setUp() {
        f = new TossUpstreamFixture();
        server = f.server;
        sut = f.client;
        given(f.tokenManager.invalidateOnUnauthorized(USER)).willReturn(true);
    }

    private String get(TossRateLimitGroup group) {
        return sut.call(USER, group, null, BrokerRequest.get(PATH), TYPE);
    }

    private Throwable call() {
        return catchThrowable(() -> get(TossRateLimitGroup.MARKET_DATA));
    }

    private static void assertCode(Throwable t, DeskErrorCode expected) {
        assertThat(t).isInstanceOf(ExternalServiceException.class);
        assertThat(((ExternalServiceException) t).getErrorCode()).isEqualTo(expected);
    }

    @Nested
    @DisplayName("401 — 토큰 담당자가 허락할 때만 1회 재시도")
    class Unauthorized {

        @Test
        @DisplayName("401 이 재발급 재시도 뒤에도 401 이면 인증 만료 코드다 — 재시도는 한 번뿐")
        void unauthorizedAfterRetryIsAuthExpired() {
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

            assertCode(call(), DeskErrorCode.SECURITIES_AUTH_EXPIRED);
            verify(f.tokenManager, times(1)).invalidateOnUnauthorized(USER);
            verify(f.tokenManager, never()).invalidate(USER);   // 조건 없는 버리기는 쓰지 않는다
            server.verify();
        }

        @Test
        @DisplayName("401 뒤 재시도가 성공하면 오류가 아니다")
        void unauthorizedThenSuccess() {
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
            server.expect(requestTo(BASE + PATH)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));

            assertThat(get(TossRateLimitGroup.MARKET_DATA)).isEqualTo("ok");
            server.verify();
        }

        @Test
        @DisplayName("쿨다운(방금 발급한 토큰) — 담당자가 거절하면 재시도 없이 바로 인증 만료다")
        void cooldownRefusesRetry() {
            given(f.tokenManager.invalidateOnUnauthorized(USER)).willReturn(false);
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

            assertCode(call(), DeskErrorCode.SECURITIES_AUTH_EXPIRED);
            server.verify();   // 두 번째 요청이 나가지 않았다
        }
    }

    @Test
    @DisplayName("토스는 400 에 재시도하지 않는다 — 본문이 나무의 토큰 무효 코드라도 토큰 거절은 401 하나다")
    void badRequestIsNotTokenRejection() {
        server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"rsp_cd\":\"IGW40043\",\"error\":{\"code\":\"invalid-request\",\"message\":\"x\"}}"));

        assertCode(call(), DeskErrorCode.SECURITIES_API_ERROR);
        verify(f.tokenManager, never()).invalidateOnUnauthorized(USER);
        server.verify();
    }

    @Test
    @DisplayName("gzip 으로 온 오류 본문은 풀려서 예외 사슬에 읽히는 글자로 남는다 — 깨진 바이트가 아니다")
    void gzipErrorBodyIsDecoded() throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(out)) {
            gz.write("{\"error\":{\"requestId\":\"r1\",\"code\":\"invalid-request\",\"message\":\"x\"}}"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        HttpHeaders gzipHeader = new HttpHeaders();
        gzipHeader.add(HttpHeaders.CONTENT_ENCODING, "gzip");
        server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
            .contentType(MediaType.APPLICATION_JSON).headers(gzipHeader).body(out.toByteArray()));

        Throwable t = call();

        assertCode(t, DeskErrorCode.SECURITIES_API_ERROR);
        assertThat(t.getCause()).hasMessageContaining("invalid-request");
    }

    @Test
    @DisplayName("403 은 재시도 없이 바로 인증 만료 코드다")
    void forbiddenIsAuthExpired() {
        server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertCode(call(), DeskErrorCode.SECURITIES_AUTH_EXPIRED);
        verify(f.tokenManager, never()).invalidateOnUnauthorized(USER);
        server.verify();
    }

    @Test
    @DisplayName("본문에 토스 에러 코드가 있어도 상태가 우선이다 — 403 본문이 무엇이든 만료, 500 본문이 무엇이든 API 오류")
    void statusWinsOverBodyCode() {
        String body = "{\"error\":{\"requestId\":\"r1\",\"code\":\"order-not-found\",\"message\":\"x\"}}";
        server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.FORBIDDEN)
            .contentType(MediaType.APPLICATION_JSON).body(body));
        assertCode(call(), DeskErrorCode.SECURITIES_AUTH_EXPIRED);

        server.reset();
        server.expect(requestTo(BASE + PATH)).andRespond(withServerError()
            .contentType(MediaType.APPLICATION_JSON).body("{\"error\":{\"code\":\"unauthorized\",\"message\":\"x\"}}"));
        assertCode(call(), DeskErrorCode.SECURITIES_API_ERROR);
    }

    @Test
    @DisplayName("본문이 깨져 있어도 401·403 은 인증 만료 코드다")
    void unparsableBodyStillMapsByStatus() {
        server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.FORBIDDEN)
            .contentType(MediaType.TEXT_PLAIN).body("not json"));

        assertCode(call(), DeskErrorCode.SECURITIES_AUTH_EXPIRED);
    }

    @Test
    @DisplayName("5xx · 400 은 API 오류 코드다 — 토큰은 건드리지 않는다")
    void serverAndClientErrorsStayApiError() {
        server.expect(requestTo(BASE + PATH)).andRespond(withServerError());
        assertCode(call(), DeskErrorCode.SECURITIES_API_ERROR);

        server.reset();
        server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertCode(call(), DeskErrorCode.SECURITIES_API_ERROR);
        verify(f.tokenManager, never()).invalidateOnUnauthorized(USER);
    }

    @Test
    @DisplayName("연결 실패 · 타임아웃(RestClientException)은 API 오류 코드다")
    void ioErrorStaysApiError() {
        server.expect(requestTo(BASE + PATH))
            .andRespond(request -> { throw new java.io.IOException("timeout"); });

        assertCode(call(), DeskErrorCode.SECURITIES_API_ERROR);
    }

    @Test
    @DisplayName("base-url 이 비면 부르지 않고 미설정 코드다")
    void notConfigured() {
        f.props.setBaseUrl(" ");
        server.expect(org.springframework.test.web.client.ExpectedCount.never(), requestTo(BASE + PATH));

        assertCode(call(), DeskErrorCode.SECURITIES_NOT_CONFIGURED);
        server.verify();
    }

    @Test
    @DisplayName("계좌 귀속이면 X-Tossinvest-Account 를, 아니면 싣지 않는다 · 인증 헤더는 토큰 담당자 것")
    void accountHeader() {
        server.expect(requestTo(BASE + "/api/v1/holdings"))
            .andExpect(header("X-Tossinvest-Account", "7"))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer tok"))
            .andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/v1/prices?symbols=A"))
            .andExpect(headerDoesNotExist("X-Tossinvest-Account"))
            .andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));

        assertThat(sut.call(USER, TossRateLimitGroup.ASSET, 7L, BrokerRequest.get("/api/v1/holdings"), TYPE)).isEqualTo("ok");
        assertThat(sut.call(USER, TossRateLimitGroup.MARKET_DATA, null,
            BrokerRequest.get("/api/v1/prices").query("symbols", "A"), TYPE)).isEqualTo("ok");
        server.verify();
    }

    @Test
    @DisplayName("POST 는 JSON 본문을 싣고 result 를 벗긴다 · 경로 변수는 한 번만 인코딩된다")
    void postWithBodyAndPathVar() {
        server.expect(requestTo(BASE + "/api/v1/things/a%20b"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(content().json("{\"k\":\"v\"}"))
            .andRespond(withSuccess("{\"result\":\"done\"}", MediaType.APPLICATION_JSON));

        assertThat(sut.call(USER, TossRateLimitGroup.ORDER_HISTORY, 3L,
            BrokerRequest.post("/api/v1/things/{id}").pathVar("id", "a b").body(Map.of("k", "v")), TYPE))
            .isEqualTo("done");
        server.verify();
    }

    @Test
    @DisplayName("200 인데 본문이 없으면 null — 예전과 같다")
    void emptyBodyIsNull() {
        server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.OK));

        assertThat(get(TossRateLimitGroup.MARKET_DATA)).isNull();
    }

    @Nested
    @DisplayName("유량 — 그룹별 조절기 · 429 벌점")
    class RateLimit {

        @Test
        @DisplayName("호출은 그 API 그룹의 조절기를 지난다")
        void usesGroupLimiter() {
            server.expect(requestTo(BASE + PATH)).andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));

            get(TossRateLimitGroup.SECTOR_RANKING);

            verify(f.rateLimiters).of(TossRateLimitGroup.SECTOR_RANKING);
        }

        @Test
        @DisplayName("그룹 창이 차면 부르지 않고 BrokerRateLimitException(우리가 안 부름) — 다른 그룹은 막히지 않는다")
        void selfThrottlePerGroup() {
            f.props.setRateLimitMaxWaitMs(0);
            server.expect(requestTo(BASE + PATH)).andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));
            server.expect(requestTo(BASE + PATH)).andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));

            get(TossRateLimitGroup.ACCOUNT);   // ACCOUNT 는 한도 1 — 1.2초 창에 1건
            Throwable second = catchThrowable(() -> get(TossRateLimitGroup.ACCOUNT));
            assertThat(get(TossRateLimitGroup.ASSET)).isEqualTo("ok");

            assertThat(second).isInstanceOf(BrokerRateLimitException.class);
            BrokerRateLimitException e = (BrokerRateLimitException) second;
            assertThat(e.isRejectedUpstream()).isFalse();
            assertThat(e.getBroker()).isEqualTo(SecuritiesBroker.TOSS);
            assertCode(e, DeskErrorCode.SECURITIES_API_ERROR);
            server.verify();
        }

        @Test
        @DisplayName("429 의 Retry-After(초)만큼 그 그룹을 막는다 — 지나면 다시 부른다")
        void retryAfterPenalizes() {
            f.props.setRateLimitMaxWaitMs(0);
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "3")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"code\":\"rate-limit-exceeded\",\"message\":\"x\"}}"));
            server.expect(requestTo(BASE + PATH)).andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));

            Throwable first = call();
            assertThat(first).isInstanceOf(BrokerRateLimitException.class);
            assertThat(((BrokerRateLimitException) first).isRejectedUpstream()).isTrue();
            assertCode(first, DeskErrorCode.SECURITIES_API_ERROR);
            verify(f.tokenManager, never()).invalidateOnUnauthorized(USER);   // 429 에 재발급 금지

            f.clock.advance(2_900);
            Throwable during = call();
            assertThat(during).isInstanceOf(BrokerRateLimitException.class);
            assertThat(((BrokerRateLimitException) during).isRejectedUpstream()).isFalse();

            f.clock.advance(200);
            assertThat(get(TossRateLimitGroup.MARKET_DATA)).isEqualTo("ok");
            server.verify();
        }

        @Test
        @DisplayName("Retry-After 가 없거나 숫자가 아니면 설정값(기본 1초)만큼 막는다")
        void missingRetryAfterUsesFallback() {
            f.props.setRateLimitMaxWaitMs(0);
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "Wed, 21 Oct 2026 07:28:00 GMT"));

            assertThat(call()).isInstanceOf(BrokerRateLimitException.class);
            f.clock.advance(999);
            assertThat(((BrokerRateLimitException) call()).isRejectedUpstream()).isFalse();
            f.clock.advance(1);
            assertThat(((BrokerRateLimitException) call()).isRejectedUpstream()).isTrue();   // 두 번째 429
            f.clock.advance(Duration.ofSeconds(1).toMillis() - 1);
            assertThat(((BrokerRateLimitException) call()).isRejectedUpstream()).isFalse();
            server.verify();
        }

        @Test
        @DisplayName("벌점은 그 그룹만 막는다 — 다른 그룹은 그대로 부른다")
        void penaltyIsPerGroup() {
            f.props.setRateLimitMaxWaitMs(0);
            server.expect(requestTo(BASE + PATH)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "5"));
            server.expect(requestTo(BASE + PATH)).andRespond(withSuccess("{\"result\":\"ok\"}", MediaType.APPLICATION_JSON));

            assertThat(call()).isInstanceOf(BrokerRateLimitException.class);
            assertThat(get(TossRateLimitGroup.MARKET_DATA_CHART)).isEqualTo("ok");
            server.verify();
        }
    }
}
