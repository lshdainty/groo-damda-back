package io.groo.damda.assistant.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** SSE 중계 — 바이트 그대로 · 허용 목록 · 끝 · 손님 끊김 · 상한 · 기한. */
class SseRelayTest {

    private final SseRelay relay = new SseRelay(JsonMapper.builder().build(), Clock.systemUTC());
    private static final Instant LATER = Instant.now().plusSeconds(60);

    private static InputStream in(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("이벤트 넷과 keep-alive 는 바이트 그대로 넘기고 done 에서 끝난다")
    void forwardsAllowedEventsVerbatim() {
        String script = "event: progress\ndata: {\"step\":\"check\"}\n\n"
            + ": keep-alive\n\n"
            + "event: answer\ndata: {\"answer\":\"답\",\"outcome\":\"answered\",\"conversation\":\"c\"}\n\n"
            + "event: done\ndata: {}\n\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        SseRelay.End end = relay.pump(in(script + "event: progress\ndata: {}\n\n"), out, LATER, c -> { });

        assertThat(end).isEqualTo(SseRelay.End.FINISHED);
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo(script); // done 뒤의 것은 넘기지 않는다
    }

    @Test
    @DisplayName("모르는 이벤트 · 모르는 칸 · 이름 없는 이벤트는 버린다")
    void dropsUnknownEvents() {
        String script = "event: debug\ndata: {\"prompt\":\"규칙 글\"}\n\n"
            + "data: 이름 없음\n\n"
            + "event: progress\nsecret: x\ndata: {}\n\n"
            + "event: progress\ndata: {\"step\":\"think\"}\n\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        SseRelay.End end = relay.pump(in(script), out, LATER, c -> { });

        assertThat(end).isEqualTo(SseRelay.End.UPSTREAM_ENDED);
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("event: progress\ndata: {\"step\":\"think\"}\n\n");
    }

    @Test
    @DisplayName("error 이벤트를 넘기고 끝난다 — 코드(닫힌 묶음일 때만)를 알린다")
    void errorEventEndsAndReportsCode() {
        List<String> codes = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        SseRelay.End end = relay.pump(in("event: error\ndata: {\"error\":\"key_invalid\",\"message\":\"x\"}\n\n"),
            out, LATER, codes::add);
        relay.pump(in("event: error\ndata: {\"error\":\"made_up\",\"message\":\"x\"}\n\n"),
            new ByteArrayOutputStream(), LATER, codes::add);

        assertThat(end).isEqualTo(SseRelay.End.FINISHED);
        assertThat(codes).containsExactly("key_invalid");
    }

    @Test
    @DisplayName("\\r\\n 줄 끝도 바이트 그대로")
    void crlfIsKept() {
        String script = "event: done\r\ndata: {}\r\n\r\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThat(relay.pump(in(script), out, LATER, c -> { })).isEqualTo(SseRelay.End.FINISHED);
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo(script);
    }

    @Test
    @DisplayName("손님에게 쓰기가 실패하면 CLIENT_GONE 으로 멈춘다(부르는 쪽이 위쪽을 닫는다)")
    void clientGone() {
        OutputStream broken = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("closed");
            }
        };

        SseRelay.End end = relay.pump(in("event: progress\ndata: {}\n\nevent: done\ndata: {}\n\n"), broken, LATER, c -> { });

        assertThat(end).isEqualTo(SseRelay.End.CLIENT_GONE);
    }

    @Test
    @DisplayName("한 줄이 상한을 넘으면 끊는다")
    void oversizeLine() {
        String huge = "data: " + "x".repeat(SseRelay.MAX_LINE_BYTES + 10) + "\n\n";

        assertThat(relay.pump(in(huge), new ByteArrayOutputStream(), LATER, c -> { })).isEqualTo(SseRelay.End.OVERSIZE);
    }

    @Test
    @DisplayName("한 이벤트가 상한을 넘으면 끊는다")
    void oversizeEvent() {
        String line = "data: " + "x".repeat(60 * 1024) + "\n";
        String event = "event: answer\n" + line.repeat(5) + "\n";

        assertThat(relay.pump(in(event), new ByteArrayOutputStream(), LATER, c -> { })).isEqualTo(SseRelay.End.OVERSIZE);
    }

    @Test
    @DisplayName("기한이 지나면 멈춘다")
    void deadline() {
        SseRelay fixed = new SseRelay(JsonMapper.builder().build(), Clock.fixed(LATER.plusSeconds(1), ZoneOffset.UTC));

        assertThat(fixed.pump(in("event: done\ndata: {}\n\n"), new ByteArrayOutputStream(), LATER, c -> { }))
            .isEqualTo(SseRelay.End.DEADLINE);
    }

    @Test
    @DisplayName("위쪽 읽기가 실패하면 UPSTREAM_FAILED")
    void upstreamFailure() {
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("reset");
            }
        };

        assertThat(relay.pump(failing, new ByteArrayOutputStream(), LATER, c -> { }))
            .isEqualTo(SseRelay.End.UPSTREAM_FAILED);
    }

    @Test
    @DisplayName("빈 줄만 이어진 것은 넘기지 않는다")
    void blankBlocksAreDropped() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        relay.pump(in("\n\n\n"), out, LATER, c -> { });

        assertThat(out.size()).isZero();
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("대화 id 바꾸기 — 키 자리 하나만 · 답 글 안의 같은 글자나 두 자리면 null(넘기지 않는다)")
    void rewriteConversation() {
        String from = "a".repeat(32);
        String event = "event: answer\ndata: {\"answer\":\"한글 \\\"conversation\\\":\\\"x\\\"\",\"conversation\" : \"" + from + "\"}\n\n";
        byte[] out = SseRelay.rewriteConversation(event.getBytes(StandardCharsets.UTF_8), from, "b".repeat(24));
        org.assertj.core.api.Assertions.assertThat(new String(out, StandardCharsets.UTF_8))
            .isEqualTo(event.replace(from, "b".repeat(24)));

        String echoed = "event: answer\ndata: {\"answer\":\"" + from + "\",\"conversation\":\"" + from + "\"}\n\n";
        org.assertj.core.api.Assertions.assertThat(
            SseRelay.rewriteConversation(echoed.getBytes(StandardCharsets.UTF_8), from, "b".repeat(24))).isNull();
        String other = "event: answer\ndata: {\"answer\":\"a\",\"conversation\":\"" + "c".repeat(32) + "\"}\n\n";
        org.assertj.core.api.Assertions.assertThat(
            SseRelay.rewriteConversation(other.getBytes(StandardCharsets.UTF_8), from, "b".repeat(24))).isNull();
    }
}
