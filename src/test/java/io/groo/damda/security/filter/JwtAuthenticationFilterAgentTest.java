package io.groo.damda.security.filter;

import io.groo.damda.common.config.properties.JwtProperties;
import io.groo.damda.security.controller.TokenExchangeController;
import io.groo.damda.security.jwt.JwtTokenProvider;
import io.groo.damda.security.principal.JwtClaimsPrincipal;
import io.groo.damda.security.principal.JwtUserPrincipal;
import io.groo.damda.security.service.TokenExchangeService;
import io.groo.damda.security.session.store.SessionRevocationStore;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 대리 표(typ=agent, 담다 챗봇 13-②) — GET 여덟에서만 · 머리말로만 인증되고, 부모가 끊기면 같이 막히고,
 * 쿠키로 승격 · 갱신 · 무음 재인증되지 않는다.
 */
class JwtAuthenticationFilterAgentTest {

    private static final String SECRET = "test-secret-key-must-be-long-enough-for-hs256-aaaaaaaa";
    private static final String SESSION_ID = "parent-session";
    private static final String SSO_SID = "sso-login-1";

    private JwtTokenProvider provider;
    private TokenExchangeService tokenExchangeService;
    private SessionRevocationStore revocationStore;
    private JwtAuthenticationFilter sut;
    private SecretKey signingKey;

    @BeforeEach
    void setUp() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        props.setAccessTokenExpiration(3_600_000L);
        props.setSessionExpiration(604_800_000L);
        provider = new JwtTokenProvider(props, null);
        tokenExchangeService = mock(TokenExchangeService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<TokenExchangeService> exchange = mock(ObjectProvider.class);
        given(exchange.getObject()).willReturn(tokenExchangeService);
        revocationStore = mock(SessionRevocationStore.class);
        sut = new JwtAuthenticationFilter(provider, props, exchange, revocationStore);
        signingKey = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static JwtClaimsPrincipal parent() {
        return new JwtClaimsPrincipal("tester", "테스터", "tester@porest.com", 7L, "access", SESSION_ID, SSO_SID);
    }

    private String agentToken() {
        return provider.createAgentToken(parent());
    }

    private MockHttpServletResponse viaHeader(String method, String path, String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        sut.doFilter(request, response, new MockFilterChain());
        return response;
    }

    private static Authentication auth() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/expenses/summary/range", "/api/v1/expenses/search", "/api/v1/expense/categories",
        "/api/v1/calendar/events", "/api/v1/assets", "/api/v1/card-performance", "/api/v1/expenses/summary/by-asset",
        "/api/v1/expenses/summary/by-merchant"})
    @DisplayName("GET 여덟에서는 부모의 사람으로 인증된다")
    void eightGetsAuthenticate(String path) throws Exception {
        viaHeader("GET", path, agentToken());

        assertThat(auth()).isNotNull();
        JwtUserPrincipal principal = (JwtUserPrincipal) auth().getPrincipal();
        assertThat(principal.getUserRowId()).isEqualTo(7L);
        assertThat(principal.getClaims().isAgent()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/assistant/chat", "/api/v1/users/me/assistant", "/api/v1/users/me/assistant/key",
        "/api/v1/users/me", "/api/v1/expenses", "/api/v1/auth/embed-token", "/api/v1/securities/candles",
        "/api/v1/assets/", "/api/v1/%61ssets", "/api/v1/assets;x", "//api/v1/assets", "/api/v1/calendar/events/1",
        "/api/v1/expenses/summary/by-merchant/", "/api/v1/expenses/summary/by-merchant;x",
        "/api/v1/expenses/summary/by-%6Derchant", "//api/v1/expenses/summary/by-merchant", "/api/v1/expenses/summary"})
    @DisplayName("여덟 밖의 GET(정규화 변형 포함)에서는 인증되지 않는다")
    void otherPathsDoNotAuthenticate(String path) throws Exception {
        viaHeader("GET", path, agentToken());

        assertThat(auth()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /api/v1/assets", "PUT, /api/v1/assets", "PATCH, /api/v1/assets",
        "DELETE, /api/v1/assets", "HEAD, /api/v1/assets", "OPTIONS, /api/v1/assets",
        "POST, /api/v1/expenses/summary/by-merchant", "PUT, /api/v1/expenses/summary/by-merchant",
        "PATCH, /api/v1/expenses/summary/by-merchant", "DELETE, /api/v1/expenses/summary/by-merchant",
        "HEAD, /api/v1/expenses/summary/by-merchant", "OPTIONS, /api/v1/expenses/summary/by-merchant"})
    @DisplayName("GET 이 아닌 방법은 여덟 경로에서도 인증되지 않는다")
    void otherMethodsDoNotAuthenticate(String method, String path) throws Exception {
        viaHeader(method, path, agentToken());

        assertThat(auth()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/assets", "/api/v1/expenses/summary/by-merchant"})
    @DisplayName("쿠키로 온 대리 표는 여덟 경로에서도 인증되지 않는다")
    void cookieBorneAgentTokenIsRejected(String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setCookies(new Cookie(TokenExchangeController.ACCESS_TOKEN_COOKIE, agentToken()));

        sut.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(auth()).isNull();
    }

    @Test
    @DisplayName("부모 세션이 로그아웃(폐기)되면 대리 표도 막힌다")
    void revokedParentSessionBlocks() throws Exception {
        String token = agentToken();
        given(revocationStore.isRevoked(SESSION_ID)).willReturn(true);

        viaHeader("GET", "/api/v1/assets", token);

        assertThat(auth()).isNull();
    }

    @Test
    @DisplayName("부모의 SSO 로그인이 끊기면(그루 계정 로그아웃 · 기기 끊기) 대리 표도 막힌다")
    void revokedParentSsoLoginBlocks() throws Exception {
        String token = agentToken();
        given(revocationStore.isSsoLoginRevoked(SSO_SID)).willReturn(true);

        viaHeader("GET", "/api/v1/assets", token);

        assertThat(auth()).isNull();
    }

    @Test
    @DisplayName("쿠키로 승격 · 갱신되지 않는다 — 120초짜리라 언제나 갱신 임계(10분) 안인데도 Set-Cookie 가 없다")
    void neverRenewedIntoCookie() throws Exception {
        MockHttpServletResponse response = viaHeader("GET", "/api/v1/assets", agentToken());

        assertThat(auth()).isNotNull();
        assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
        verify(tokenExchangeService, never()).reauthenticate(any());
    }

    @Test
    @DisplayName("만료된 대리 표는 무음 재인증되지 않는다(부모 세션으로 새 표를 만들어 주지 않는다)")
    void expiredAgentTokenIsNotReauthenticated() throws Exception {
        String expired = Jwts.builder()
            .issuer(JwtTokenProvider.DESK_ISSUER)
            .subject("tester")
            .id(SESSION_ID)
            .claim("userRowId", 7L)
            .claim("typ", "agent")
            .issuedAt(new Date(System.currentTimeMillis() - 300_000L))
            .expiration(new Date(System.currentTimeMillis() - 60_000L))
            .signWith(signingKey)
            .compact();

        MockHttpServletResponse response = viaHeader("GET", "/api/v1/assets", expired);

        assertThat(auth()).isNull();
        assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
        verify(tokenExchangeService, never()).reauthenticate(any());
    }

    @Test
    @DisplayName("세션(jti) 없는 대리 표는 받지 않는다 — 폐기 대조를 탈 수 없다")
    void agentTokenWithoutSessionIsRejected() throws Exception {
        String noJti = Jwts.builder()
            .issuer(JwtTokenProvider.DESK_ISSUER)
            .subject("tester")
            .claim("userRowId", 7L)
            .claim("typ", "agent")
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + 60_000L))
            .signWith(signingKey)
            .compact();

        viaHeader("GET", "/api/v1/assets", noJti);

        assertThat(auth()).isNull();
    }

    @Test
    @DisplayName("대리 표는 120초 · 부모의 jti · sso_sid · 사람 번호만 싣는다(이름 · 이메일 없음)")
    void agentTokenClaims() {
        String token = agentToken();
        Claims claims = Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token).getPayload();

        assertThat(claims.get("typ", String.class)).isEqualTo("agent");
        assertThat(claims.getId()).isEqualTo(SESSION_ID);
        assertThat(claims.get("sso_sid", String.class)).isEqualTo(SSO_SID);
        assertThat(claims.get("userRowId", Long.class)).isEqualTo(7L);
        assertThat(claims.get("userName")).isNull();
        assertThat(claims.get("userEmail")).isNull();
        long life = claims.getExpiration().getTime() - claims.getIssuedAt().getTime();
        assertThat(life).isEqualTo(JwtTokenProvider.AGENT_TOKEN_EXPIRATION_MS);
    }

    @Test
    @DisplayName("대리 표로 대리 표를 만들 수 없다 — 임베드 · 대리 표 · 세션 없는 부모에서는 거절")
    void agentTokenOnlyFromSessionedAccess() {
        assertThatThrownBy(() -> provider.createAgentToken(
            new JwtClaimsPrincipal("t", null, null, 7L, "agent", SESSION_ID, SSO_SID)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.createAgentToken(
            new JwtClaimsPrincipal("t", null, null, 7L, "embed", SESSION_ID, null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.createAgentToken(
            new JwtClaimsPrincipal("t", null, null, 7L, "access", null, null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.createAgentToken(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
