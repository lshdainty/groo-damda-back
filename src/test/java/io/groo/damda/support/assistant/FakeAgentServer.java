package io.groo.damda.support.assistant;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 검사용 가짜 챗봇(127.0.0.1 의 빈 포트). 받은 요청(방법 · 경로 · 머리말 · 본문)을 적어 두고 정해 둔 답을 돌려준다.
 * 흘려보내기는 대본(이벤트 · 쉼)대로 쓰고, 쓰기가 실패하면(백엔드가 연결을 닫았다) 그 시각을 남긴다.
 * 진짜 챗봇 · 진짜 모델은 부르지 않는다.
 */
public final class FakeAgentServer implements AutoCloseable {

    /** 받은 요청 하나. 머리말 이름은 소문자. */
    public record Seen(String method, String path, Map<String, List<String>> headers, String body) {
        public String header(String name) {
            List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
            return values == null || values.isEmpty() ? null : values.get(0);
        }
    }

    /** 정해 둔 답. */
    public record Reply(int status, String contentType, String body) {
        public static Reply json(int status, String body) {
            return new Reply(status, "application/json", body);
        }
    }

    private final HttpServer server;
    private final List<Seen> seen = new CopyOnWriteArrayList<>();
    private volatile Reply chatReply = Reply.json(200,
        "{\"answer\":\"가짜 답\",\"outcome\":\"answered\",\"conversation\":\"" + "c".repeat(32) + "\"}");
    private volatile Reply deleteReply = new Reply(204, null, null);
    private volatile Reply streamRefusal;
    /** 정해 둔 답보다 먼저 한 번씩 쓰는 답들(묻기 · 흘려보내기의 시작 전 거절) — 다 쓰면 평소 답으로. */
    private final java.util.Queue<Reply> chatOnce = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.Queue<Reply> streamRefusalOnce = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private volatile List<Object> streamScript = List.of();
    private volatile Consumer<Seen> onChat = s -> { };
    private volatile long chatDelayMs;
    private final CountDownLatch streamClosed = new CountDownLatch(1);
    private volatile long streamClosedAtNanos;
    private final CountDownLatch streamStarted = new CountDownLatch(1);

    public FakeAgentServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public List<Seen> seen() {
        return Collections.unmodifiableList(seen);
    }

    public Seen last() {
        return seen.isEmpty() ? null : seen.get(seen.size() - 1);
    }

    public void replyChat(Reply reply) {
        this.chatReply = reply;
    }

    public void replyDelete(Reply reply) {
        this.deleteReply = reply;
    }

    /** 다음 묻기 한 번에만 쓸 답(여럿이면 차례로). */
    public void replyChatOnce(Reply reply) {
        chatOnce.add(reply);
    }

    /** 다음 흘려 묻기 한 번에만 쓸 시작 전 거절(그 뒤는 대본대로). */
    public void refuseStreamOnce(Reply reply) {
        streamRefusalOnce.add(reply);
    }

    public void delayChat(long ms) {
        this.chatDelayMs = ms;
    }

    /** 묻기를 받았을 때 답하기 전에 부른다(가짜 챗봇이 대리 표로 백엔드를 되부르는 자리). */
    public void onChat(Consumer<Seen> hook) {
        this.onChat = hook;
    }

    /** 흘려보내기 대본 — 글(그대로 쓴다)과 Long(그만큼 쉰다)을 섞는다. */
    public void streamScript(List<Object> script) {
        this.streamScript = List.copyOf(script);
        this.streamRefusal = null;
    }

    public void refuseStream(Reply reply) {
        this.streamRefusal = reply;
    }

    public boolean awaitStreamStarted(long seconds) throws InterruptedException {
        return streamStarted.await(seconds, TimeUnit.SECONDS);
    }

    /** 흘려보내기의 쓰기가 실패할 때(백엔드가 닫았을 때)까지 기다린다. */
    public boolean awaitStreamClosed(long seconds) throws InterruptedException {
        return streamClosed.await(seconds, TimeUnit.SECONDS);
    }

    public long streamClosedAtNanos() {
        return streamClosedAtNanos;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, List<String>> headers = new LinkedHashMap<>();
        exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(Locale.ROOT), new ArrayList<>(v)));
        Seen request = new Seen(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(), headers, body);
        seen.add(request);
        try {
            String path = request.path();
            if ("POST".equals(request.method()) && "/chat".equals(path)) {
                onChat.accept(request);
                if (chatDelayMs > 0) {
                    Thread.sleep(chatDelayMs);
                }
                Reply once = chatOnce.poll();
                write(exchange, once != null ? once : chatReply);
            } else if ("POST".equals(request.method()) && "/chat/stream".equals(path)) {
                stream(exchange);
            } else if ("DELETE".equals(request.method()) && path.startsWith("/chat/")) {
                write(exchange, deleteReply);
            } else if ("/redirect-target".equals(path)) {
                write(exchange, Reply.json(200, "{}"));
            } else {
                write(exchange, Reply.json(404, "{\"error\":\"not_found\",\"message\":\"x\"}"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            exchange.close();
        }
    }

    private void stream(HttpExchange exchange) throws IOException, InterruptedException {
        Reply once = streamRefusalOnce.poll();
        Reply refusal = once != null ? once : streamRefusal;
        if (refusal != null) {
            write(exchange, refusal);
            return;
        }
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
        exchange.sendResponseHeaders(200, 0);
        OutputStream out = exchange.getResponseBody();
        streamStarted.countDown();
        try {
            for (Object step : streamScript) {
                if (step instanceof Long pause) {
                    Thread.sleep(pause);
                } else {
                    out.write(step.toString().getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            }
            out.close();
        } catch (IOException e) {
            streamClosedAtNanos = System.nanoTime();
            streamClosed.countDown();
        }
    }

    private static void write(HttpExchange exchange, Reply reply) throws IOException {
        if (reply.contentType() != null) {
            exchange.getResponseHeaders().add("Content-Type", reply.contentType());
        }
        if (reply.status() == 302) {
            exchange.getResponseHeaders().add("Location", "/redirect-target");
        }
        if (reply.body() == null) {
            exchange.sendResponseHeaders(reply.status(), -1);
            return;
        }
        byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(reply.status(), bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(0);
        ((java.util.concurrent.ExecutorService) server.getExecutor()).shutdownNow();
    }
}
