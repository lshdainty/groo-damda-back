package io.groo.damda.securities.client.http;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * 증권사 응답이 gzip 으로 오면 풀어서 넘긴다 — 토스 · 나무 RestTemplate 에 붙는다.
 *
 * <h2>왜 필요한가</h2>
 * 우리 RestTemplate 은 {@code SimpleClientHttpRequestFactory}({@code HttpURLConnection})라 gzip 을 스스로 풀지 않는다.
 * 우리는 {@code Accept-Encoding} 을 보내지 않는데도 운영 로그에서 토스 오류 본문이 gzip 바이트로 깨져 남은 것이
 * 확인됐다(2026-12 직접 호출로는 재현되지 않았다 — 언제 압축해 보내는지는 증권사 쪽 사정이다). 그렇게 오면
 * <ul>
 *   <li>Spring 이 예외 메시지에 싣는 본문이 깨진 바이트가 되고(로그의 {@code 원인=}),</li>
 *   <li>{@code describeError} 가 본문을 못 읽어 {@code 상세=(없음)} 이 되며,</li>
 *   <li>나무의 토큰 무효 판정({@code rsp_cd=IGW40043})처럼 <b>본문을 읽어야 하는 판단</b>이 조용히 빠진다.</li>
 * </ul>
 * 오류 본문만 따로 푸는 대신 응답 자리에서 푼다 — 예외 메시지 · 오류 본문 · 성공 본문이 한 번에 같은 바이트를 본다.
 *
 * <h2>판정</h2>
 * {@code Content-Encoding: gzip} 이 있거나, 헤더가 없어도 본문이 gzip 머리(1f 8b)로 시작하면 푼다. JSON 은 이
 * 바이트로 시작할 수 없어 평문을 잘못 풀 일이 없다. 헤더만 gzip 이고 본문이 평문이면(중간에서 이미 푼 경우)
 * 그대로 둔다.
 */
public final class GzipResponseDecodingInterceptor implements ClientHttpRequestInterceptor {

    private static final int GZIP_MAGIC_1 = 0x1f;
    private static final int GZIP_MAGIC_2 = 0x8b;

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
        throws IOException {
        return new DecodingResponse(execution.execute(request, body));
    }

    static boolean isGzip(HttpHeaders headers) {
        String encoding = headers.getFirst(HttpHeaders.CONTENT_ENCODING);
        return encoding != null && encoding.toLowerCase().contains("gzip");
    }

    private static final class DecodingResponse implements ClientHttpResponse {

        private final ClientHttpResponse delegate;
        private final HttpHeaders headers;
        private InputStream body;

        private DecodingResponse(ClientHttpResponse delegate) {
            this.delegate = delegate;
            HttpHeaders original = delegate.getHeaders();
            if (isGzip(original)) {
                // 풀어서 넘기므로 압축을 말하는 헤더는 거짓이 된다. 길이도 압축본 기준이라 같이 뺀다.
                HttpHeaders copy = new HttpHeaders();
                copy.addAll(original);
                copy.remove(HttpHeaders.CONTENT_ENCODING);
                copy.remove(HttpHeaders.CONTENT_LENGTH);
                this.headers = copy;
            } else {
                this.headers = original;
            }
        }

        @Override
        public HttpStatusCode getStatusCode() throws IOException {
            return delegate.getStatusCode();
        }

        @Override
        public String getStatusText() throws IOException {
            return delegate.getStatusText();
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }

        @Override
        public InputStream getBody() throws IOException {
            if (body == null) {
                body = decode(delegate.getBody());
            }
            return body;
        }

        @Override
        public void close() {
            delegate.close();
        }

        private static InputStream decode(InputStream raw) throws IOException {
            if (raw == null) {
                return null;
            }
            BufferedInputStream in = new BufferedInputStream(raw);
            in.mark(2);
            int b1 = in.read();
            int b2 = in.read();
            in.reset();
            return b1 == GZIP_MAGIC_1 && b2 == GZIP_MAGIC_2 ? new GZIPInputStream(in) : in;
        }
    }
}
