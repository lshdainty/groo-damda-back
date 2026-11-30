package io.groo.damda.assistant.client;

import com.sun.net.httpserver.HttpServer;
import io.groo.damda.assistant.client.AnthropicKeyChecker.Verdict;
import io.groo.damda.assistant.config.AssistantHttpConfig;
import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.dto.ModelKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 키 확인 — 가짜 모델 목록 서버로. 진짜 Anthropic 호출 0번. */
class AnthropicKeyCheckerTest {

    private static final ModelKey KEY = ModelKey.parse("sk-ant-keyMARK-" + "k".repeat(30));

    private HttpServer server;
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicInteger delayMs = new AtomicInteger();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> auth = new CopyOnWriteArrayList<>();
    private final List<String> version = new CopyOnWriteArrayList<>();
    private AnthropicKeyChecker checker;
    private AssistantProperties properties;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().toString());
            auth.add(exchange.getRequestHeaders().getFirst("Authorization"));
            version.add(exchange.getRequestHeaders().getFirst("anthropic-version"));
            try {
                Thread.sleep(delayMs.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (status.get() == 302) {
                exchange.getResponseHeaders().add("Location", "/elsewhere");
            }
            byte[] body = "{\"data\":[],\"message\":\"model list MARK\"}".getBytes();
            exchange.sendResponseHeaders(status.get(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        properties = new AssistantProperties();
        properties.setModelCheckUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/models?limit=1");
        properties.setModelCheckTimeout(Duration.ofMillis(500));
        checker = new AnthropicKeyChecker(new AssistantHttpConfig().assistantModelCheckHttpClient(properties), properties);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @ParameterizedTest
    @CsvSource({"200,ACCEPTED", "401,REJECTED", "403,REJECTED", "429,UNKNOWN", "402,UNKNOWN", "500,UNKNOWN",
        "529,UNKNOWN", "302,UNKNOWN", "404,UNKNOWN"})
    @DisplayName("상태 번호로만 가른다 — 401 · 403 만 거절, 그 밖(429 · 5xx · 3xx)은 확인 못 함")
    void verdictByStatus(int code, Verdict expected) {
        status.set(code);

        assertThat(checker.check(KEY)).isEqualTo(expected);
        assertThat(paths).containsExactly("/v1/models?limit=1"); // 다시 보내기를 따라가지 않는다
        assertThat(auth).containsExactly("Bearer " + KEY.reveal());
        assertThat(version).containsExactly(AnthropicKeyChecker.VERSION);
    }

    @Test
    @DisplayName("시간 한도를 넘기면 확인 못 함")
    void timeout() {
        delayMs.set(1500);

        assertThat(checker.check(KEY)).isEqualTo(Verdict.UNKNOWN);
    }

    @Test
    @DisplayName("닿지 못하면 · 주소가 잘못이면 확인 못 함")
    void unreachable() {
        server.stop(0);
        assertThat(checker.check(KEY)).isEqualTo(Verdict.UNKNOWN);

        properties.setModelCheckUrl("not a url");
        assertThat(checker.check(KEY)).isEqualTo(Verdict.UNKNOWN);
    }
}
