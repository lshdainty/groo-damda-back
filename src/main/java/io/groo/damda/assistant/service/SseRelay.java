package io.groo.damda.assistant.service;

import io.groo.damda.assistant.client.AgentContract;
import io.groo.damda.assistant.service.dto.ChatSource;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

/**
 * 챗봇의 SSE 를 손님에게 흘린다(담다 챗봇 13-②, 13-contract §4).
 *
 * <p><b>이벤트를 바꾸거나 모으지 않는다</b> — 이벤트 하나(빈 줄까지)를 받는 대로 그 바이트 그대로 내보내고 바로 비운다
 * (flush). 다만 <b>허용 목록</b>은 본다: 이벤트 이름이 넷(progress · answer · done · error) 중 하나이거나 주석 줄
 * ({@code : keep-alive})만으로 된 묶음만 넘기고, 모르는 이벤트 · 모르는 칸은 버린다. 한 줄 · 한 묶음이 상한을 넘으면
 * 그 자리에서 끊는다.
 *
 * <p><b>손님이 끊으면 챗봇 쪽도 닫는다.</b> 손님에게 쓰기가 실패하면 여기서 멈추고, 부르는 쪽이 위쪽 스트림을 닫는다
 * (JDK HttpClient 는 본문 스트림을 닫으면 연결을 끊는다 — 챗봇은 다음 칸 앞에서 멈추고 {@code cancelled} 를 적는다).
 * 끊김을 아는 것은 다음 쓰기 때다 — 챗봇은 조용하면 10초마다 keep-alive 를 보내므로 늦어도 그만큼 뒤에 안다.
 *
 * <p><b>시간 한도.</b> 기한이 지나면 멈춘다(줄을 하나 받을 때마다 본다 — 위와 같은 까닭으로 최대 keep-alive 간격만큼
 * 늦을 수 있다). {@code done} · {@code error} 를 넘기면 끝이다.
 *
 * <p><b>다시 짓는 이벤트는 하나다</b>: {@code answer}. 허용 목록의 네 칸으로 새로 짓는다({@link #answerEvent}) — 챗봇의
 * 대화 id 대신 백엔드의 대화 표시(13-④-h), 다시 본 근거 목록(13-④-b). 그 밖의 이벤트 · 바이트는 그대로다({@link AnswerTap}).
 * 답 이벤트를 손님에게 쓴 <b>뒤에</b> 저장(tap.kept)을 부른다 — 쓰기가 실패했어도(손님이 끊었어도) 부른다(H11).
 *
 * <p>이벤트 안의 글(답 · 진행 코드)은 로그에 남기지 않는다. {@code error} 이벤트는 코드만 읽어 {@code key_invalid}
 * 이면 알린다(키를 "확인 안 됨"으로 돌리게).
 */
@Slf4j
public class SseRelay {

    /** 끝난 까닭. */
    public enum End { FINISHED, UPSTREAM_ENDED, CLIENT_GONE, DEADLINE, OVERSIZE, UPSTREAM_FAILED }

    /**
     * answer 이벤트를 쥐는 손(13-④-h). rewrite 는 손님에게 쓸 바이트를 돌려준다(null 이면 그 이벤트를 넘기지 않는다).
     * kept 는 그 이벤트를 손님에게 쓰려고 한 뒤에 불린다(쓰기 성공 여부와 무관 — 저장 실패가 답을 막지 않게 쓴 뒤에).
     */
    public interface AnswerTap {
        byte[] rewrite(byte[] event, String data);

        void kept();
    }

    /** 아무것도 하지 않는 손 — 바이트 그대로(맞물림 검사 · 옛 길). */
    public static final AnswerTap AS_IS = new AnswerTap() {
        @Override
        public byte[] rewrite(byte[] event, String data) {
            return event;
        }

        @Override
        public void kept() {
        }
    };

    /**
     * 손님에게 보낼 answer 이벤트를 새로 짓는다(13-④-b) — 칸은 넷뿐: answer · outcome · conversation(백엔드의 대화 표시) ·
     * sources(다시 본 근거 목록, 언제나 배열). 챗봇의 바이트를 고쳐 쓰지 않고 허용 목록으로 다시 짓는다.
     */
    public static byte[] answerEvent(ObjectMapper mapper, String answer, String outcome, String conversation,
                                     List<ChatSource> sources) {
        ObjectNode data = mapper.createObjectNode();
        data.put("answer", answer);
        data.put("outcome", outcome);
        data.put("conversation", conversation);
        ArrayNode lines = data.putArray("sources");
        for (ChatSource source : sources) {
            lines.addObject().put("n", source.n()).put("title", source.title()).put("from", source.from());
        }
        // JSON 한 줄(줄바꿈은 \n 으로 적힌다) — data 줄 하나로 나간다
        return ("event: answer\ndata: " + mapper.writeValueAsString(data) + "\n\n").getBytes(StandardCharsets.UTF_8);
    }

    /** 한 줄의 상한 — answer 이벤트(답 글 + 대화 id)를 넉넉히 덮는다. */
    static final int MAX_LINE_BYTES = 128 * 1024;
    /** 한 이벤트(묶음)의 상한. */
    static final int MAX_EVENT_BYTES = 256 * 1024;

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public SseRelay(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 위쪽(챗봇)에서 읽어 아래쪽(손님)에 쓴다. 위쪽을 닫는 것은 부르는 쪽이다(언제나 — 끝난 까닭과 무관하게).
     *
     * @param errorCode error 이벤트의 코드(닫힌 묶음일 때만)를 받는다
     */
    public End pump(InputStream upstream, OutputStream downstream, Instant deadline, Consumer<String> errorCode) {
        return pump(upstream, downstream, deadline, errorCode, AS_IS);
    }

    /** answer 이벤트를 tap 으로 고치고 저장하게 하는 흘리기(13-④-h). */
    public End pump(InputStream upstream, OutputStream downstream, Instant deadline, Consumer<String> errorCode,
                    AnswerTap tap) {
        ByteArrayOutputStream event = new ByteArrayOutputStream();
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        try {
            while (true) {
                if (!clock.instant().isBefore(deadline)) {
                    return End.DEADLINE;
                }
                int b = upstream.read();
                if (b == -1) {
                    return End.UPSTREAM_ENDED;
                }
                line.write(b);
                if (line.size() > MAX_LINE_BYTES) {
                    return End.OVERSIZE;
                }
                if (b != '\n') {
                    continue;
                }
                boolean blank = isBlank(line);
                if (event.size() + line.size() > MAX_EVENT_BYTES) {
                    return End.OVERSIZE;
                }
                line.writeTo(event);
                line.reset();
                if (!blank) {
                    continue;
                }
                // 묶음 하나가 끝났다
                Verdict verdict = judge(event.toByteArray());
                event.reset();
                boolean answer = verdict.forward() && "answer".equals(verdict.name());
                byte[] out = answer ? tap.rewrite(verdict.bytes(), verdict.data()) : verdict.bytes();
                if (verdict.forward() && out != null) {
                    try {
                        downstream.write(out);
                        downstream.flush();
                    } catch (IOException e) {
                        if (answer) {
                            tap.kept(); // 손님이 끊었어도 받은 답은 남긴다(H11)
                        }
                        return End.CLIENT_GONE;
                    }
                }
                if (answer) {
                    tap.kept();
                }
                if (verdict.name() != null && verdict.name().equals("error")) {
                    String code = errorCodeOf(verdict.data());
                    if (code != null) {
                        errorCode.accept(code);
                    }
                }
                if (verdict.forward() && ("done".equals(verdict.name()) || "error".equals(verdict.name()))) {
                    return End.FINISHED;
                }
            }
        } catch (IOException e) {
            return End.UPSTREAM_FAILED;
        }
    }

    private static boolean isBlank(ByteArrayOutputStream line) {
        byte[] bytes = line.toByteArray();
        return bytes.length == 1 || (bytes.length == 2 && bytes[0] == '\r');
    }

    /** 묶음 판정. name 은 이벤트 이름(주석만이면 null), data 는 data 줄을 이은 글. */
    record Verdict(boolean forward, String name, String data, byte[] bytes) {
    }

    static Verdict judge(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        String name = null;
        StringBuilder data = new StringBuilder();
        boolean onlyComments = true;
        boolean any = false;
        for (String raw : text.split("\n", -1)) {
            String l = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (l.isEmpty()) {
                continue;
            }
            any = true;
            if (l.startsWith(":")) {
                continue;
            }
            onlyComments = false;
            int colon = l.indexOf(':');
            String field = colon < 0 ? l : l.substring(0, colon);
            String value = colon < 0 ? "" : l.substring(colon + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            switch (field) {
                case "event" -> name = value;
                case "data" -> {
                    if (!data.isEmpty()) {
                        data.append('\n');
                    }
                    data.append(value);
                }
                case "id", "retry" -> { }
                default -> {
                    return new Verdict(false, null, null, bytes); // 모르는 칸 — 버린다
                }
            }
        }
        if (!any) {
            return new Verdict(false, null, null, bytes);
        }
        if (onlyComments) {
            return new Verdict(true, null, null, bytes); // keep-alive
        }
        boolean allowed = name != null && AgentContract.EVENTS.contains(name);
        return new Verdict(allowed, allowed ? name : null, data.toString(), bytes);
    }

    private String errorCodeOf(String data) {
        if (data == null || data.isEmpty()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(data);
            JsonNode error = node == null ? null : node.get("error");
            if (error == null || !error.isString()) {
                return null;
            }
            String code = error.asString();
            return AgentContract.PASSED_THROUGH.containsKey(code) || AgentContract.FOLDED.contains(code) ? code : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
