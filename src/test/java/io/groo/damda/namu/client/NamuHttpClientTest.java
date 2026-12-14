package io.groo.damda.namu.client;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.groo.core.exception.ExternalServiceException;
import io.groo.damda.namu.client.dto.NamuEnvelope;
import io.groo.damda.namu.client.dto.NamuListEnvelope;
import io.groo.damda.namu.client.dto.NamuPagedEnvelope;
import io.groo.damda.namu.dto.NamuAccountDto;
import io.groo.damda.namu.dto.NamuMarketDto;
import io.groo.damda.securities.client.BrokerTokenManager;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import io.groo.damda.securities.client.ratelimit.TestRateLimiters;
import io.groo.damda.securities.config.NamuHttpClientConfig;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

/**
 * 나무 저수준 호출 — <b>실제 JSON 을 태워서</b> 본다.
 *
 * <p>이전 테스트는 RestTemplate 을 목으로 두고 record 를 자바에서 직접 만들어 넣었다.
 * 그래서 Jackson 이 개입할 자리가 없었고, {@code Output_0} 을 배열로 잘못 선언해 시세·잔고가
 * 전부 역직렬화 실패하던 것을 <b>한 건도 못 잡았다.</b> 그 사고를 다시 겪지 않으려고
 * MockRestServiceServer 로 진짜 응답 본문을 흘려 보낸다.
 *
 * <p>NH 스펙은 {@code Output_0} 이 API 마다 객체이거나 배열이다. 우리가 쓰는 응답 모양
 * 세 가지(객체 / 배열 / 요약+목록)를 모두 고정한다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NamuHttpClientTest {

    private static final String BASE = "https://api.nhplug.com:8443";

    private static final ParameterizedTypeReference<NamuEnvelope<NamuMarketDto.KrPrice>> KR_PRICE =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<NamuListEnvelope<NamuAccountDto.Account>> ACCOUNTS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<
        NamuPagedEnvelope<NamuAccountDto.GbBalanceSummary, NamuAccountDto.GbHolding>> GB_BALANCE =
        new ParameterizedTypeReference<>() {
        };

    @Mock private BrokerTokenManagers tokenManagers;
    @Mock private BrokerTokenManager tokenManager;

    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private NamuHttpClient sut;

    @BeforeEach
    void setUp() {
        given(tokenManagers.of(SecuritiesBroker.NAMU)).willReturn(tokenManager);
        HttpHeaders auth = new HttpHeaders();
        auth.setBearerAuth("tok");
        given(tokenManager.authHeaders(1L)).willReturn(auth);
        given(tokenManager.invalidateOnUnauthorized(1L)).willReturn(true);

        NamuProperties properties = new NamuProperties();
        properties.setBaseUrl(BASE);
        // 운영과 같은 RestTemplate 을 쓴다 — 컨버터·UriTemplateHandler 설정 차이로
        // 테스트만 통과하는 일이 없게.
        restTemplate = new NamuHttpClientConfig().namuRestTemplate(properties);
        server = MockRestServiceServer.createServer(restTemplate);
        sut = new NamuHttpClient(restTemplate, tokenManagers, properties, TestRateLimiters.unlimited());
    }

    private void expect(String path, String responseJson) {
        server.expect(requestTo(BASE + path))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer tok"))
            .andExpect(headerDoesNotExist("x-client-id"))
            .andExpect(headerDoesNotExist("x-client-secret"))
            .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("Output_0 이 객체인 시세 응답을 그대로 읽는다 — 배열로 선언했던 탓에 전부 실패하던 자리")
    void objectOutputIsDeserialized() {
        expect("/krstock/quote/v1/currentPrice", """
            {"rsp_cd":"00000","rsp_msg":"조회가 완료되었습니다.",
             "Output_0":{"iem_cd":"005930","stck_prpr":"70000",
                         "prdy_vrss_sign":"2","prdy_vrss":"500","prdy_ctrt":"0.72"}}
            """);

        NamuMarketDto.KrPrice p = sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("market_cd", "KRX", "iem_cd", "005930"), KR_PRICE);

        assertThat(p).isNotNull();
        assertThat(p.price()).isEqualTo("70000");
        assertThat(p.changeRate()).isEqualTo("0.72");
        server.verify();
    }

    @Test
    @DisplayName("Output_0 이 배열인 계좌목록도 읽는다 — 우리가 쓰는 것 중 유일한 배열")
    void arrayOutputIsDeserialized() {
        expect("/n2/acctinfo", """
            {"rsp_cd":"00000","rsp_msg":"ok","cust_no":"1234",
             "Output_0":[{"acct_no":"12345678-01","acct_type":"01"},
                         {"acct_no":"12345678-02","acct_type":"22"}]}
            """);

        List<NamuAccountDto.Account> accounts = sut.postList(1L, "/n2/acctinfo", Map.of(), ACCOUNTS);

        assertThat(accounts).hasSize(2);
        assertThat(accounts.get(0).accountNo()).isEqualTo("12345678-01");
        server.verify();
    }

    @Test
    @DisplayName("요약(객체) + 목록(배열)이 함께 오는 잔고 응답을 읽는다. 환율은 종목 행에 있다")
    void pagedOutputIsDeserialized() {
        expect("/gbstock/inquiry/v1/balance", """
            {"rsp_cd":"00000","rsp_msg":"ok",
             "Output_0":{"tot_aet_amt":"2000000","fc_eal_amt":"1500.00",
                         "fc_eal_pls_amt":"300.00","pft_rt":"25.00"},
             "Output_1":[{"iem_cd":"AAPL","iem_nm":"애플","oss_iem_eng_nm":"APPLE INC",
                          "cns_bse_bnc_qty":"5","fc_avg_phs_pr":"180.00",
                          "fc_sec_end_pr":"185.70","fc_eal_amt":"928.50",
                          "fc_eal_pls_amt":"28.50","krw_eal_amt":"1284000",
                          "cur_cd":"USD","tdt_sby_bse_xcg_rt":"1383.50"}]}
            """);

        NamuPagedEnvelope<NamuAccountDto.GbBalanceSummary, NamuAccountDto.GbHolding> res =
            sut.exchange(1L, "/gbstock/inquiry/v1/balance", Map.of("act_no", "12345678-01"), GB_BALANCE);

        assertThat(res.summary()).isNotNull();
        assertThat(res.summary().evalAmountSum()).isEqualTo("1500.00");
        assertThat(res.items()).singleElement().satisfies(h -> {
            assertThat(h.symbol()).isEqualTo("AAPL");
            // 환율·통화는 요약이 아니라 종목 행에 있다 — 종목마다 통화가 달라서다.
            assertThat(h.currency()).isEqualTo("USD");
            assertThat(h.baseExchangeRate()).isEqualTo("1383.50");
        });
        server.verify();
    }

    @Test
    @DisplayName("200 이어도 rsp_cd 가 00000 이 아니면 실패다 — 이 검사가 빠지면 조용히 빈 화면이 된다")
    void failsWhenResponseCodeIsNotSuccess() {
        expect("/krstock/quote/v1/currentPrice",
            "{\"rsp_cd\":\"40010\",\"rsp_msg\":\"권한이 없습니다.\",\"Output_0\":null}");

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/quote/v1/currentPrice",
                Map.of("iem_cd", "005930"), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);
    }

    @Test
    @DisplayName("정상인데 Output_0 이 null 인 것은 실패가 아니다 — 조회 결과 없음일 뿐")
    void nullOutputOnSuccessIsNotFailure() {
        expect("/krstock/quote/v1/currentPrice",
            "{\"rsp_cd\":\"00000\",\"rsp_msg\":\"ok\",\"Output_0\":null}");

        assertThat(sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("iem_cd", "000000"), KR_PRICE)).isNull();
    }

    @Test
    @DisplayName("모르는 필드가 늘어도 깨지지 않는다 — 나무가 응답 필드를 추가할 수 있다")
    void unknownFieldsAreTolerated() {
        expect("/krstock/quote/v1/currentPrice", """
            {"rsp_cd":"00000","rsp_msg":"ok","some_new_field":"x",
             "Output_0":{"iem_cd":"005930","stck_prpr":"70000","brand_new":"y"}}
            """);

        assertThat(sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("iem_cd", "005930"), KR_PRICE).price()).isEqualTo("70000");
    }

    @Test
    @DisplayName("요청은 Input_0 봉투에 담겨 POST 로 나가고 인증 헤더가 붙는다")
    void wrapsRequestInInputEnvelope() {
        server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.Input_0.iem_cd").value("005930"))
            .andExpect(jsonPath("$.iem_cd").doesNotExist())
            .andRespond(withSuccess("{\"rsp_cd\":\"00000\",\"rsp_msg\":\"ok\",\"Output_0\":null}",
                MediaType.APPLICATION_JSON));

        sut.postObject(1L, "/krstock/quote/v1/currentPrice", Map.of("iem_cd", "005930"), KR_PRICE);
        server.verify();
    }

    @Test
    @DisplayName("401 이면 토큰을 비우고 1회만 재시도한다 — 무한루프가 되면 안 된다")
    void retriesOnceOnUnauthorized() {
        server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice"))
            .andRespond(withUnauthorizedRequest());
        server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice"))
            .andRespond(withSuccess("{\"rsp_cd\":\"00000\",\"rsp_msg\":\"ok\","
                + "\"Output_0\":{\"stck_prpr\":\"70000\"}}", MediaType.APPLICATION_JSON));

        assertThat(sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("iem_cd", "005930"), KR_PRICE).price()).isEqualTo("70000");

        org.mockito.Mockito.verify(tokenManager).invalidateOnUnauthorized(1L);
        server.verify();
    }

    @Test
    @DisplayName("토큰 담당자가 재발급을 거절하면 재시도하지 않는다 — 방금 발급한 토큰이면 또 401 일 뿐이다")
    void doesNotRetryWhenReissueRefused() {
        given(tokenManager.invalidateOnUnauthorized(1L)).willReturn(false);
        server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice"))
            .andRespond(withUnauthorizedRequest());

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/quote/v1/currentPrice",
                Map.of("iem_cd", "005930"), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);

        // 호출은 한 번뿐 — 재시도가 나갔으면 남은 기대가 없어 여기서 터진다.
        server.verify();
    }

    @Test
    @DisplayName("429(호출 한도 초과)에는 토큰을 건드리지 않는다 — 한도는 토큰 문제가 아니다")
    void rateLimitDoesNotTouchToken() {
        server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice"))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .body("{\"rsp_cd\":\"IGW42902\",\"rsp_msg\":\"유량 제한\"}")
                .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/quote/v1/currentPrice",
                Map.of("iem_cd", "005930"), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);

        org.mockito.Mockito.verify(tokenManager, org.mockito.Mockito.never()).invalidateOnUnauthorized(1L);
        org.mockito.Mockito.verify(tokenManager, org.mockito.Mockito.never()).invalidate(1L);
        server.verify();
    }

    @Test
    @DisplayName("업무 오류(rsp_cd)에도 토큰을 건드리지 않는다 — 200 으로 온 실패는 토큰 문제가 아니다")
    void businessErrorDoesNotTouchToken() {
        expect("/krstock/inquiry/v1/balance",
            "{\"rsp_cd\":\"11165\",\"rsp_msg\":\"계좌번호를 잘못 입력하셨습니다.\",\"Output_0\":null}");

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/inquiry/v1/balance",
                Map.of("act_no", "12345678-01"), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);

        org.mockito.Mockito.verify(tokenManager, org.mockito.Mockito.never()).invalidateOnUnauthorized(1L);
        org.mockito.Mockito.verify(tokenManager, org.mockito.Mockito.never()).invalidate(1L);
    }

    @Test
    @DisplayName("네트워크 오류에도 토큰을 건드리지 않는다 — 타임아웃은 토큰 문제가 아니다")
    void networkErrorDoesNotTouchToken() {
        server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice"))
            .andRespond(request -> {
                throw new java.net.SocketTimeoutException("Read timed out");
            });

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/quote/v1/currentPrice",
                Map.of("iem_cd", "005930"), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);

        org.mockito.Mockito.verify(tokenManager, org.mockito.Mockito.never()).invalidateOnUnauthorized(1L);
        org.mockito.Mockito.verify(tokenManager, org.mockito.Mockito.never()).invalidate(1L);
    }

    @Test
    @DisplayName("00166(잔고·자산현황)은 성공이다 — 공식 SDK 가 성공으로 두는 코드")
    void balanceSuccessCodeIsAccepted() {
        expect("/gbstock/inquiry/v1/balance", """
            {"rsp_cd":"00166","rsp_msg":"정상적으로 조회되었습니다.",
             "Output_0":{"tot_aet_amt":"2000000","fc_eal_amt":"1500.00",
                         "fc_eal_pls_amt":"300.00","pft_rt":"25.00"},
             "Output_1":[{"iem_cd":"AAPL","cns_bse_bnc_qty":"5","cur_cd":"USD",
                          "tdt_sby_bse_xcg_rt":"1383.50"}]}
            """);

        NamuPagedEnvelope<NamuAccountDto.GbBalanceSummary, NamuAccountDto.GbHolding> res =
            sut.exchange(1L, "/gbstock/inquiry/v1/balance", Map.of("act_no", "12345678-01"), GB_BALANCE);

        assertThat(res.summary().evalAmountSum()).isEqualTo("1500.00");
        assertThat(res.items()).hasSize(1);
    }

    @Test
    @DisplayName("13578(조회 내역 없음)은 성공이다 — 보유 종목이 없는 정상 상태가 에러로 뜨면 안 된다")
    void emptyResultCodeIsAccepted() {
        expect("/gbstock/inquiry/v1/balance",
            "{\"rsp_cd\":\"13578\",\"rsp_msg\":\"조회할 내역이 없습니다.\",\"Output_0\":null,\"Output_1\":null}");

        NamuPagedEnvelope<NamuAccountDto.GbBalanceSummary, NamuAccountDto.GbHolding> res =
            sut.exchange(1L, "/gbstock/inquiry/v1/balance", Map.of("act_no", "12345678-01"), GB_BALANCE);

        // 페이로드가 비어도 파싱이 안전해야 한다 — 요약 null, 목록은 빈 리스트.
        assertThat(res.summary()).isNull();
        assertThat(res.items()).isEmpty();
    }

    @Test
    @DisplayName("목록에 없는 코드라도 rsp_msg 가 완료면 성공이다 — OR 조건(AND 아님)")
    void unknownCodeWithCompletedMessageIsAccepted() {
        expect("/krstock/quote/v1/currentPrice",
            "{\"rsp_cd\":\"00999\",\"rsp_msg\":\"조회가 완료되었습니다.\","
                + "\"Output_0\":{\"stck_prpr\":\"70000\"}}");

        assertThat(sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("iem_cd", "005930"), KR_PRICE).price()).isEqualTo("70000");
    }

    @Test
    @DisplayName("성공 코드도 아니고 완료도 아니면 실패다 — 넓힌 판정이 실패를 성공으로 읽으면 안 된다")
    void unknownCodeWithoutCompletedMessageFails() {
        expect("/krstock/quote/v1/currentPrice",
            "{\"rsp_cd\":\"00165\",\"rsp_msg\":\"조회가 계속됩니다.\",\"Output_0\":null}");

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/quote/v1/currentPrice",
                Map.of("iem_cd", "005930"), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);
    }

    @Test
    @DisplayName("[13b-0 줄 1-①] 블록이 있으면 모르는 코드에 완료 문구가 없어도 성공이다 — 새 엔드포인트의 코드는 문서에 없다")
    void payloadWithUnknownCodeAndNoCompletionMessageSucceeds() {
        expect("/krstock/quote/v1/currentPrice",
            "{\"rsp_cd\":\"00999\",\"rsp_msg\":\"처리됨\","
                + "\"Output_0\":{\"stck_prpr\":\"70000\"}}");

        assertThat(sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("iem_cd", "005930"), KR_PRICE).price()).isEqualTo("70000");
    }

    @Test
    @DisplayName("[13b-0 줄 1-②] message 봉투만 있는 응답 — 블록이 있으면 성공이다")
    void messageEnvelopeWithPayloadSucceeds() {
        expect("/krstock/quote/v1/currentPrice", """
            {"Output_0":{"stck_prpr":"70000"},
             "message":{"msg_code":"MSG0001","usr_msg":"정상 처리되었습니다."}}
            """);

        assertThat(sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("iem_cd", "005930"), KR_PRICE).price()).isEqualTo("70000");
    }

    @Test
    @DisplayName("[13b-0 줄 1-②] message 봉투만 있고 블록이 없으면 실패다 — 입력 오류 문장은 성공으로 새지 않는다")
    void messageEnvelopeWithoutPayloadFails() {
        expect("/krstock/quote/v1/currentPrice", """
            {"message":{"msg_code":"MSG9999","usr_msg":"종목코드를 입력하세요."}}
            """);

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/quote/v1/currentPrice",
                Map.of("iem_cd", ""), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);
    }

    @Test
    @DisplayName("[13b-0 줄 1-②] 블록이 없어도 message.usr_msg 가 완료를 말하면 성공이다 — 코드는 message.msg_code 에서 읽는다")
    void messageEnvelopeCompletionWithoutPayloadSucceeds() {
        expect("/krstock/quote/v1/currentPrice", """
            {"Output_0":null,
             "message":{"msg_code":"MSG0002","usr_msg":"조회가 완료되었습니다."}}
            """);

        assertThat(sut.postObject(1L, "/krstock/quote/v1/currentPrice",
            Map.of("iem_cd", "005930"), KR_PRICE)).isNull();
    }

    @Test
    @DisplayName("서버 오류는 증권사 API 오류로 바뀐다 — 업스트림 본문이 그대로 새지 않는다")
    void serverErrorIsTranslated() {
        server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice"))
            .andRespond(withServerError().body("{\"detail\":\"internal\"}"));

        assertThatThrownBy(() -> sut.postObject(1L, "/krstock/quote/v1/currentPrice",
                Map.of("iem_cd", "005930"), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class)
            .hasMessageNotContaining("internal");
    }

    private static final String QUOTE_PATH = "/krstock/quote/v1/currentPrice";

    private Throwable callQuote() {
        return catchThrowable(() -> sut.postObject(1L, QUOTE_PATH, Map.of("iem_cd", "005930"), KR_PRICE));
    }

    private static void assertCode(Throwable t, io.groo.damda.common.exception.DeskErrorCode expected) {
        assertThat(t).isInstanceOf(ExternalServiceException.class);
        assertThat(((ExternalServiceException) t).getErrorCode()).isEqualTo(expected);
    }

    @Test
    @DisplayName("401 이 재발급 거절로 재시도 없이 끝나면 인증 만료 코드다 — 일시 오류와 구분해 다시 연결을 안내한다")
    void unauthorizedWithoutRetryIsAuthExpired() {
        given(tokenManager.invalidateOnUnauthorized(1L)).willReturn(false);
        server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withUnauthorizedRequest());

        assertCode(callQuote(), io.groo.damda.common.exception.DeskErrorCode.SECURITIES_AUTH_EXPIRED);
        server.verify();
    }

    @Test
    @DisplayName("401 이 재시도 뒤에도 또 401 이면 인증 만료 코드다")
    void unauthorizedAfterRetryIsAuthExpired() {
        server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withUnauthorizedRequest());
        server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withUnauthorizedRequest());

        assertCode(callQuote(), io.groo.damda.common.exception.DeskErrorCode.SECURITIES_AUTH_EXPIRED);
        org.mockito.Mockito.verify(tokenManager).invalidateOnUnauthorized(1L);
        server.verify();
    }

    @Test
    @DisplayName("403 은 재시도 없이 바로 인증 만료 코드다 — 토큰 캐시도 건드리지 않는다")
    void forbiddenIsAuthExpired() {
        server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertCode(callQuote(), io.groo.damda.common.exception.DeskErrorCode.SECURITIES_AUTH_EXPIRED);
        org.mockito.Mockito.verify(tokenManager, org.mockito.Mockito.never()).invalidateOnUnauthorized(1L);
        server.verify();
    }

    @Test
    @DisplayName("5xx 는 기존 그대로 증권사 API 오류 코드다 — 일시 장애를 만료로 바꾸지 않는다")
    void serverErrorStaysApiError() {
        server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withServerError());

        assertCode(callQuote(), io.groo.damda.common.exception.DeskErrorCode.SECURITIES_API_ERROR);
    }

    @Test
    @DisplayName("429 는 기존 그대로 API 오류 코드를 든 BrokerRateLimitException 이다")
    void rateLimitStaysApiError() {
        server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        Throwable t = callQuote();
        assertThat(t).isInstanceOf(BrokerRateLimitException.class);
        assertCode(t, io.groo.damda.common.exception.DeskErrorCode.SECURITIES_API_ERROR);
    }

    @Test
    @DisplayName("그 밖의 4xx(400)도 기존 그대로 API 오류 코드다")
    void otherClientErrorStaysApiError() {
        server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withBadRequest());

        assertCode(callQuote(), io.groo.damda.common.exception.DeskErrorCode.SECURITIES_API_ERROR);
    }

    @Test
    @DisplayName("연결 실패·타임아웃(RestClientException)은 기존 그대로 API 오류 코드다")
    void ioErrorStaysApiError() {
        server.expect(requestTo(BASE + QUOTE_PATH))
            .andRespond(request -> { throw new java.io.IOException("timeout"); });

        assertCode(callQuote(), io.groo.damda.common.exception.DeskErrorCode.SECURITIES_API_ERROR);
    }

    @Test
    @DisplayName("200 이어도 rsp_cd 실패는 기존 그대로 API 오류 코드다 — 본문 코드의 뜻이 확인되지 않아 만료로 추정하지 않는다")
    void businessCodeStaysApiError() {
        expect(QUOTE_PATH, "{\"rsp_cd\":\"40010\",\"rsp_msg\":\"권한이 없습니다.\",\"Output_0\":null}");

        assertCode(callQuote(), io.groo.damda.common.exception.DeskErrorCode.SECURITIES_API_ERROR);
    }

    @Test
    @DisplayName("base URL 이 비면 호출 전에 거절한다")
    void rejectsWhenNotConfigured() {
        // base URL 은 이제 환경(LIVE·MOCK)에서 나오므로 URL 만 비워서는 미설정이 안 된다.
        // 진짜 미설정은 환경까지 빈 상태다 — NAMU_ENVIRONMENT 를 빈 값으로 주면 enum 이 null 로
        // 바인딩돼 실제로 생길 수 있다(기동 검사가 먼저 막지만 클라이언트도 스스로 지킨다).
        NamuProperties blank = new NamuProperties();
        blank.setEnvironment(null);
        NamuHttpClient unconfigured = new NamuHttpClient(restTemplate, tokenManagers, blank, TestRateLimiters.unlimited());

        assertThatThrownBy(() -> unconfigured.postObject(1L, "/x", Map.of(), KR_PRICE))
            .isInstanceOf(ExternalServiceException.class);
    }

    @Nested
    @DisplayName("오류 로그 — 나무 응답 본문이 그대로 남지 않는다")
    class ErrorRedaction {

        /** 나무가 실패 응답에 실어 보내는 식별번호. 이게 로그·예외 어디에도 있으면 안 된다. */
        private static final String ACCT_NO = "11111111103";
        private static final String CUST_NO = "9876543210";

        @Test
        @DisplayName("4xx 응답 본문은 로그에도 예외 사슬에도 남지 않는다")
        void httpErrorBodyNeverReachesLogs() {
            ListAppender<ILoggingEvent> appender = attachAppender();
            try {
                server.expect(requestTo(BASE + "/n2/acctinfo"))
                    .andRespond(withBadRequest()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"rsp_cd\":\"40010\",\"cust_no\":\"" + CUST_NO
                            + "\",\"acct_no\":\"" + ACCT_NO + "\"}"));

                Throwable thrown = catchThrowable(
                    () -> sut.postList(1L, "/n2/acctinfo", Map.of(), ACCOUNTS));

                assertThat(thrown).isInstanceOf(ExternalServiceException.class);
                // core 의 GlobalExceptionHandler 는 이 예외를 객체째 찍는다 — cause 사슬까지 봐야 한다.
                assertThat(stackTraceOf(thrown)).doesNotContain(ACCT_NO).doesNotContain(CUST_NO);
                assertThat(messagesOf(appender))
                    .isNotEmpty()
                    .noneMatch(m -> m.contains(ACCT_NO))
                    .noneMatch(m -> m.contains(CUST_NO));
                // 진단에 필요한 것은 남는다
                assertThat(messagesOf(appender)).anyMatch(m -> m.contains("/n2/acctinfo") && m.contains("400"));
            } finally {
                detachAppender(appender);
            }
        }

        @Test
        @DisplayName("업무 오류 메시지(rsp_msg)에 섞여 온 계좌번호도 뒤 4자리만 남는다")
        void businessErrorMessageIsMasked() {
            ListAppender<ILoggingEvent> appender = attachAppender();
            try {
                expect("/n2/acctinfo", "{\"rsp_cd\":\"40010\",\"rsp_msg\":\"계좌번호 "
                    + ACCT_NO + " 를 확인하세요\",\"Output_0\":[]}");

                assertThatThrownBy(() -> sut.postList(1L, "/n2/acctinfo", Map.of(), ACCOUNTS))
                    .isInstanceOf(ExternalServiceException.class);

                assertThat(messagesOf(appender))
                    .isNotEmpty()
                    .noneMatch(m -> m.contains(ACCT_NO))
                    .anyMatch(m -> m.contains("****1103") && m.contains("40010"));
            } finally {
                detachAppender(appender);
            }
        }

        private ListAppender<ILoggingEvent> attachAppender() {
            Logger logger = (Logger) LoggerFactory.getLogger(NamuHttpClient.class);
            logger.setLevel(Level.DEBUG);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            return appender;
        }

        private void detachAppender(ListAppender<ILoggingEvent> appender) {
            ((Logger) LoggerFactory.getLogger(NamuHttpClient.class)).detachAppender(appender);
        }

        private List<String> messagesOf(ListAppender<ILoggingEvent> appender) {
            return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        }

        private String stackTraceOf(Throwable t) {
            StringWriter out = new StringWriter();
            t.printStackTrace(new PrintWriter(out));
            return out.toString();
        }
    }

    @Nested
    @DisplayName("유량 — 모든 호출이 조절기를 지난다")
    class RateLimiting {

        private static final String OK = """
            {"rsp_cd":"00000","rsp_msg":"조회가 완료되었습니다.","Output_0":{"iem_cd":"005930","stck_prpr":"70000"}}
            """;

        private final ManualClock clock = new ManualClock(1_000_000L);
        private NamuProperties properties;
        private NamuHttpClient limited;
        private ListAppender<ILoggingEvent> appender;

        /** 초당 {@code permits} 건 · 자리 대기 {@code maxWaitMs} 인 클라이언트. 시계는 손으로 민다. */
        private void clientWith(int permits, long maxWaitMs) {
            properties = new NamuProperties();
            properties.setBaseUrl(BASE);
            properties.setRateLimitMaxWaitMs(maxWaitMs);
            limited = new NamuHttpClient(restTemplate, tokenManagers, properties,
                new SlidingWindowRateLimiter(permits, Duration.ofSeconds(1), clock, clock));
            Logger logger = (Logger) LoggerFactory.getLogger(NamuHttpClient.class);
            appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
        }

        @org.junit.jupiter.api.AfterEach
        void detach() {
            if (appender != null) {
                ((Logger) LoggerFactory.getLogger(NamuHttpClient.class)).detachAppender(appender);
            }
        }

        private Throwable call() {
            return catchThrowable(() -> limited.postObject(1L, QUOTE_PATH, Map.of("iem_cd", "005930"), KR_PRICE));
        }

        private void expectOk() {
            server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withSuccess(OK, MediaType.APPLICATION_JSON));
        }

        private List<ILoggingEvent> events(Level level) {
            return appender.list.stream().filter(e -> e.getLevel() == level).toList();
        }

        @Test
        @DisplayName("창이 차면 부르지 않고 BrokerRateLimitException(우리가 안 부름)을 낸다 — 상류엔 한도만큼만 나간다")
        void refusesBeyondWindowWithoutCallingUpstream() {
            clientWith(2, 0);
            expectOk();
            expectOk();

            assertThat(call()).isNull();
            assertThat(call()).isNull();
            Throwable third = call();

            assertThat(third).isInstanceOf(BrokerRateLimitException.class);
            assertThat(((BrokerRateLimitException) third).isRejectedUpstream()).isFalse();
            assertCode(third, io.groo.damda.common.exception.DeskErrorCode.SECURITIES_API_ERROR);
            assertThat(events(Level.WARN)).anyMatch(e -> e.getFormattedMessage().contains("부르지 않았다"));
            server.verify(); // 셋째 호출이 나갔으면 기대 밖 요청으로 여기서 터진다
        }

        @Test
        @DisplayName("대기 예산 안이면 자리가 날 때까지 기다렸다 부른다")
        void waitsForSlotWithinBudget() {
            clientWith(1, 1_200);
            expectOk();
            expectOk();

            assertThat(call()).isNull();
            assertThat(call()).isNull();

            assertThat(clock.slept()).containsExactly(1_000L);
            server.verify();
        }

        @Test
        @DisplayName("호출부가 준 대기 예산이 더 짧으면 그만큼만 — 자리가 그 안에 안 나면 자지도 않고 바로 거절")
        void callerBudgetCapsWait() {
            clientWith(1, 1_200);
            expectOk();
            assertThat(call()).isNull();

            Throwable t = catchThrowable(() -> limited.postObject(1L, QUOTE_PATH, Map.of("iem_cd", "005930"),
                KR_PRICE, Duration.ofMillis(300)));

            assertThat(t).isInstanceOf(BrokerRateLimitException.class);
            assertThat(clock.slept()).isEmpty();
            server.verify();
        }

        @Test
        @DisplayName("429 — ERROR 가 아니라 WARN 한 줄, 그 사용자를 백오프 동안 막고(상류 미호출), 지나면 다시 부른다")
        void rateLimitWarnsAndPenalizes() {
            clientWith(4, 1_200);
            properties.setRateLimitBackoffMs(2_000);
            server.expect(requestTo(BASE + QUOTE_PATH))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                    .body("{\"rsp_cd\":\"IGW42902\",\"rsp_msg\":\"APP 호출 거래건수를 초과하였습니다.\"}")
                    .contentType(MediaType.APPLICATION_JSON));

            Throwable first = call();
            assertThat(first).isInstanceOf(BrokerRateLimitException.class);
            assertThat(((BrokerRateLimitException) first).isRejectedUpstream()).isTrue();
            assertThat(events(Level.ERROR)).isEmpty();
            assertThat(events(Level.WARN)).singleElement()
                .satisfies(e -> assertThat(e.getFormattedMessage()).contains("429").contains("2000ms"));

            // 벌점 중 — 대기 예산(1.2초)으로는 2초 벌점이 안 풀리니 자지 않고 바로 거절, 상류는 안 부른다.
            Throwable during = call();
            assertThat(during).isInstanceOf(BrokerRateLimitException.class);
            assertThat(((BrokerRateLimitException) during).isRejectedUpstream()).isFalse();
            server.verify();

            // 벌점이 끝나면 다시 나간다.
            server.reset();
            clock.advance(2_000);
            expectOk();
            assertThat(call()).isNull();
            server.verify();
        }

        @Test
        @DisplayName("벌점은 사용자별이다 — 한 사용자의 429 가 다른 사용자를 막지 않는다")
        void penaltyIsPerUser() {
            clientWith(4, 0);
            HttpHeaders other = new HttpHeaders();
            other.setBearerAuth("tok2");
            given(tokenManager.authHeaders(2L)).willReturn(other);
            server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
            expectOk();

            assertThat(call()).isInstanceOf(BrokerRateLimitException.class);
            assertThat(catchThrowable(() -> limited.postObject(2L, QUOTE_PATH, Map.of("iem_cd", "005930"), KR_PRICE)))
                .isNull();
            server.verify();
        }

        @Test
        @DisplayName("429 가 아닌 실패(5xx)는 지금처럼 ERROR 이고 벌점도 없다")
        void serverErrorStaysErrorWithoutPenalty() {
            clientWith(4, 0);
            server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withServerError());
            expectOk();

            assertThat(call()).isNotInstanceOf(BrokerRateLimitException.class);
            assertThat(events(Level.ERROR)).hasSize(1);
            assertThat(call()).isNull();
            server.verify();
        }

        @Test
        @DisplayName("401 재시도도 한 건으로 센다 — 재시도가 한도를 몰래 넘지 않는다")
        void unauthorizedRetryCountsAsCall() {
            clientWith(2, 0);
            server.expect(requestTo(BASE + QUOTE_PATH)).andRespond(withUnauthorizedRequest());
            expectOk();

            assertThat(call()).isNull();                                       // 401 → 재시도 성공(2건)
            assertThat(call()).isInstanceOf(BrokerRateLimitException.class);     // 창이 찼다
            server.verify();
        }

        @Test
        @DisplayName("연속조회 · 봉투 조회도 같은 조절기를 지난다")
        void pagedAndEnvelopeCallsAreLimited() {
            clientWith(1, 0);
            server.expect(requestTo(BASE + "/gbstock/inquiry/v1/balance")).andRespond(withSuccess("""
                {"rsp_cd":"13578","rsp_msg":"조회할 내역이 없습니다.","Output_0":null,"Output_1":null}
                """, MediaType.APPLICATION_JSON));

            assertThat(catchThrowable(() -> limited.exchangePage(1L, "/gbstock/inquiry/v1/balance",
                Map.of("act_no", "1"), GB_BALANCE, null, null))).isNull();
            assertThat(catchThrowable(() -> limited.exchange(1L, "/gbstock/inquiry/v1/balance",
                Map.of("act_no", "1"), GB_BALANCE))).isInstanceOf(BrokerRateLimitException.class);
            server.verify();
        }
    }
}
