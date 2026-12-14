package io.groo.damda.securities.client.http;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * gzip 응답 풀기 — 오류 본문이 깨진 바이트로 남아 {@code 상세=(없음)} 이 되던 자리.
 * 평문은 손대지 않아야 하고, 헤더가 없어도 gzip 머리면 풀어야 한다.
 */
@DisplayName("GzipResponseDecodingInterceptor — gzip 응답을 풀어 넘긴다")
class GzipResponseDecodingInterceptorTest {

    private static final String URL = "https://broker.test/x";
    private static final String JSON = "{\"rsp_cd\":\"IGW40043\",\"rsp_msg\":\"유효하지 않은 token 입니다.\"}";

    private RestTemplate restTemplate;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        restTemplate.getInterceptors().add(new GzipResponseDecodingInterceptor());
        server = MockRestServiceServer.createServer(restTemplate);
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static HttpHeaders gzipHeader() {
        HttpHeaders h = new HttpHeaders();
        h.add(HttpHeaders.CONTENT_ENCODING, "gzip");
        return h;
    }

    @Test
    @DisplayName("Content-Encoding: gzip 오류 본문은 풀린 글자로 예외에 실린다")
    void gzipErrorBodyWithHeader() throws IOException {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
            .contentType(MediaType.APPLICATION_JSON).headers(gzipHeader()).body(gzip(JSON)));

        HttpClientErrorException e = catchThrowableOfType(HttpClientErrorException.class,
            () -> restTemplate.postForObject(URL, "{}", String.class));

        assertThat(e.getResponseBodyAsString(StandardCharsets.UTF_8)).isEqualTo(JSON);
        assertThat(e.getResponseHeaders().getFirst(HttpHeaders.CONTENT_ENCODING)).isNull();
    }

    @Test
    @DisplayName("헤더가 없어도 본문이 gzip 머리(1f 8b)로 시작하면 푼다")
    void gzipErrorBodyWithoutHeader() throws IOException {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
            .contentType(MediaType.APPLICATION_JSON).body(gzip(JSON)));

        HttpClientErrorException e = catchThrowableOfType(HttpClientErrorException.class,
            () -> restTemplate.postForObject(URL, "{}", String.class));

        assertThat(e.getResponseBodyAsString(StandardCharsets.UTF_8)).isEqualTo(JSON);
    }

    @Test
    @DisplayName("gzip 성공 본문도 풀어서 읽는다")
    void gzipSuccessBody() throws IOException {
        server.expect(requestTo(URL)).andRespond(withSuccess(gzip(JSON), MediaType.APPLICATION_JSON)
            .headers(gzipHeader()));

        assertThat(restTemplate.postForObject(URL, "{}", String.class)).isEqualTo(JSON);
    }

    @Test
    @DisplayName("평문은 그대로다 — 헤더만 gzip 이고 본문이 평문이어도(중간에서 이미 푼 경우) 깨지지 않는다")
    void plainBodyUntouched() {
        server.expect(requestTo(URL)).andRespond(withSuccess(JSON, MediaType.APPLICATION_JSON));
        assertThat(restTemplate.postForObject(URL, "{}", String.class)).isEqualTo(JSON);

        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess(JSON, MediaType.APPLICATION_JSON).headers(gzipHeader()));
        assertThat(restTemplate.postForObject(URL, "{}", String.class)).isEqualTo(JSON);
    }

    @Test
    @DisplayName("빈 본문 · 한 바이트 본문도 터지지 않는다")
    void emptyAndTinyBodies() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        HttpClientErrorException e = catchThrowableOfType(HttpClientErrorException.class,
            () -> restTemplate.postForObject(URL, "{}", String.class));
        assertThat(e.getResponseBodyAsByteArray()).isEmpty();

        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess("1", MediaType.TEXT_PLAIN));
        assertThat(restTemplate.postForObject(URL, "{}", String.class)).isEqualTo("1");
    }
}
