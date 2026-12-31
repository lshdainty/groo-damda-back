package io.groo.damda.assistant.client;

import io.groo.damda.common.exception.DeskErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 약속 대조 — 챗봇 레포(groo-damda-agent main {@code e053d2d})의 값을 <b>글자 그대로 옮겨 적은 상수</b>와 백엔드의
 * {@link AgentContract} · 필터의 대리 표 경로를 견준다. 챗봇 쪽 출처:
 * <ul>
 *   <li>머리말 이름: {@code config.py} 의 {@code API_*_HEADER}</li>
 *   <li>모양 정규식: {@code api/service.py} 의 {@code CALLER} · {@code TIMEZONE} · {@code DATA_TOKEN} ·
 *       {@code MODEL_KEY} · {@code DAILY_COST}</li>
 *   <li>경로: {@code config.API_PATH} · {@code API_STREAM_PATH}, {@code tools/backend.py} 의 {@code PATHS}</li>
 *   <li>닫힌 코드 · 상태: {@code api/errors.py} 의 표</li>
 *   <li>이벤트 · outcome · 본문 칸: {@code api/stream.py} · {@code tracing/journal.OUTCOMES} · {@code api/reply.TAKES}</li>
 * </ul>
 * 챗봇이 바뀌면 이 상수를 먼저 고친다 — 그러면 어긋난 자리가 여기서 드러난다.
 */
class AgentContractTest {

    // ── 챗봇 쪽 값(옮겨 적은 것) ──
    static final Map<String, String> CHATBOT_HEADERS = Map.of(
        "caller", "x-damda-caller",
        "timezone", "x-damda-timezone",
        "data_token", "x-damda-data-token",
        "model_key", "x-damda-model-key",
        "daily_cost", "x-damda-daily-cost",
        "language", "x-damda-language",
        "screen", "x-damda-screen");
    /** 화면 종류 닫힌 묶음(2026-12-07 계약). */
    static final Set<String> CHATBOT_SCREENS = Set.of("app", "desktop", "mobile_web", "web");
    /** config.LANGUAGES · DEFAULT_LANGUAGE(13-④-L). */
    static final Set<String> CHATBOT_LANGUAGES = Set.of("ko", "en");
    static final String CHATBOT_DEFAULT_LANGUAGE = "ko";
    static final String CHATBOT_CALLER = "[A-Za-z0-9_-]{16,128}";
    static final String CHATBOT_TIMEZONE = "[A-Za-z][A-Za-z0-9_+/-]{0,63}";
    static final String CHATBOT_DATA_TOKEN = "[A-Za-z0-9._~+/=-]{16,4096}";
    static final String CHATBOT_MODEL_KEY = "[A-Za-z0-9_-]{16,256}";
    static final String CHATBOT_DAILY_COST = "\\d{1,3}(\\.\\d{1,2})?";
    static final String CHATBOT_API_PATH = "/chat";
    static final String CHATBOT_STREAM_PATH = "/chat/stream";
    static final int CHATBOT_BODY_MAX_BYTES = 8 * 1024;
    static final Set<String> CHATBOT_TAKES = Set.of("question", "conversation");
    static final Set<String> CHATBOT_OUTCOMES =
        Set.of("answered", "blocked", "refused", "empty", "limit", "error", "cancelled");
    static final Set<String> CHATBOT_EVENTS = Set.of("progress", "answer", "done", "error");
    static final Set<String> CHATBOT_BACKEND_PATHS = Set.of(
        "/api/v1/expenses/summary/range",
        "/api/v1/expenses/search",
        "/api/v1/expense/categories",
        "/api/v1/calendar/events",
        "/api/v1/assets",
        "/api/v1/card-performance",
        "/api/v1/expenses/summary/by-asset",
        "/api/v1/expenses/summary/by-merchant");
    /** api/errors.py 의 표 전부(코드 → 상태). */
    static final Map<String, Integer> CHATBOT_ERRORS = Map.ofEntries(
        Map.entry("bad_host", 400), Map.entry("bad_json", 400), Map.entry("unknown_field", 400),
        Map.entry("bad_question", 400), Map.entry("bad_conversation", 400), Map.entry("unauthorized", 401),
        Map.entry("bad_caller", 400), Map.entry("key_missing", 400), Map.entry("key_invalid", 403),
        Map.entry("key_limited", 429), Map.entry("model_busy", 503), Map.entry("not_found", 404),
        Map.entry("unknown_conversation", 404), Map.entry("conversation_full", 409),
        Map.entry("method_not_allowed", 405), Map.entry("too_slow", 408), Map.entry("too_large", 413),
        Map.entry("not_json", 415), Map.entry("too_many", 429), Map.entry("busy", 429),
        Map.entry("conversation_busy", 429), Map.entry("daily_calls", 429), Map.entry("daily_cost", 429),
        Map.entry("server_error", 500), Map.entry("timeout", 504), Map.entry("bad_history", 400));
    /** 이어 묻기를 다시 심는 본문(2026-12-22 약속): 칸 · 쌍의 칸 · 쌍 수 · 이 길에서만의 본문 상한. */
    static final Set<String> CHATBOT_SEED_FIELDS = Set.of("question", "history");
    static final Set<String> CHATBOT_SEED_PAIR_FIELDS = Set.of("question", "answer");
    static final int CHATBOT_SEED_PAIRS_MAX = 4;
    static final int CHATBOT_SEED_BODY_MAX_BYTES = 48 * 1024;

    @Test
    @DisplayName("머리말 이름이 챗봇과 같다(대소문자 무시)")
    void headerNames() {
        assertThat(AgentContract.CALLER_HEADER.toLowerCase(Locale.ROOT)).isEqualTo(CHATBOT_HEADERS.get("caller"));
        assertThat(AgentContract.TIMEZONE_HEADER.toLowerCase(Locale.ROOT)).isEqualTo(CHATBOT_HEADERS.get("timezone"));
        assertThat(AgentContract.DATA_TOKEN_HEADER.toLowerCase(Locale.ROOT)).isEqualTo(CHATBOT_HEADERS.get("data_token"));
        assertThat(AgentContract.MODEL_KEY_HEADER.toLowerCase(Locale.ROOT)).isEqualTo(CHATBOT_HEADERS.get("model_key"));
        assertThat(AgentContract.DAILY_COST_HEADER.toLowerCase(Locale.ROOT)).isEqualTo(CHATBOT_HEADERS.get("daily_cost"));
        assertThat(AgentContract.LANGUAGE_HEADER.toLowerCase(Locale.ROOT)).isEqualTo(CHATBOT_HEADERS.get("language"));
        assertThat(AgentContract.SCREEN_HEADER.toLowerCase(Locale.ROOT)).isEqualTo(CHATBOT_HEADERS.get("screen"));
    }

    static final String APP_UA = "Porest/1.4.2 (iOS 18.1)";
    static final String OLD_APP_UA = "Dart/3.5 (dart:io)";
    static final String DESKTOP_CHROME =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    static final String IPHONE_SAFARI =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";

    @Test
    @DisplayName("화면 종류 — 닫힌 묶음이 계약과 같고, 프론트 넓이 머리말은 X-Client-Layout(desktop · mobile)")
    void screens() {
        assertThat(AgentContract.SCREENS).isEqualTo(CHATBOT_SCREENS);
        assertThat(AgentContract.CLIENT_LAYOUT_HEADER).isEqualTo("X-Client-Layout");
        assertThat(AgentContract.CLIENT_LAYOUTS).containsExactlyInAnyOrder("desktop", "mobile");
    }

    @Test
    @DisplayName("화면 판정 — 앱 UA(새 · 옛)는 app, layout 머리말은 무시한다")
    void screenOfApp() {
        assertThat(AgentContract.screenOf(APP_UA, null)).isEqualTo("app");
        assertThat(AgentContract.screenOf("Porest/1.0.0 (Android 14)", null)).isEqualTo("app");
        assertThat(AgentContract.screenOf(OLD_APP_UA, null)).isEqualTo("app");
        assertThat(AgentContract.screenOf(APP_UA, "desktop")).isEqualTo("app");
        assertThat(AgentContract.screenOf(APP_UA, "mobile")).isEqualTo("app");
        assertThat(AgentContract.screenOf(OLD_APP_UA, "mobile")).isEqualTo("app");
    }

    @Test
    @DisplayName("화면 판정 — 브라우저는 layout 이 desktop → desktop, mobile → mobile_web, 없음 · 그 밖 → web")
    void screenOfBrowser() {
        assertThat(AgentContract.screenOf(DESKTOP_CHROME, "desktop")).isEqualTo("desktop");
        assertThat(AgentContract.screenOf(IPHONE_SAFARI, "mobile")).isEqualTo("mobile_web");
        // UA 로 넓이를 넘겨짚지 않는다 — 넓이는 프론트가 아는 것만 믿는다
        assertThat(AgentContract.screenOf(IPHONE_SAFARI, "desktop")).isEqualTo("desktop");
        assertThat(AgentContract.screenOf(DESKTOP_CHROME, null)).isEqualTo("web");
        assertThat(AgentContract.screenOf(IPHONE_SAFARI, null)).isEqualTo("web");
        for (String odd : new String[] {"", " ", "Desktop", "MOBILE", " mobile", "tablet", "mobile_web", "app",
                "desktop,mobile"}) {
            assertThat(AgentContract.screenOf(DESKTOP_CHROME, odd)).as(odd).isEqualTo("web");
        }
    }

    @Test
    @DisplayName("화면 판정 — UA 가 없거나 앱 · 브라우저로 볼 수 없으면 null(머리말을 보내지 않는다)")
    void screenOfUnknown() {
        assertThat(AgentContract.screenOf(null, null)).isNull();
        assertThat(AgentContract.screenOf(null, "desktop")).isNull();
        assertThat(AgentContract.screenOf("", "mobile")).isNull();
        assertThat(AgentContract.screenOf("   ", null)).isNull();
        assertThat(AgentContract.screenOf("curl/8.7.1", "desktop")).isNull();
        assertThat(AgentContract.screenOf("Java-http-client/25", null)).isNull();
        assertThat(AgentContract.screenOf("Mozilla/5.0", "mobile")).isNull();
    }

    @Test
    @DisplayName("답의 언어 — 닫힌 묶음이 챗봇과 같고, 요청 로케일은 영어만 en · 나머지는 ko")
    void languages() {
        assertThat(AgentContract.LANGUAGES).isEqualTo(CHATBOT_LANGUAGES);
        assertThat(AgentContract.DEFAULT_LANGUAGE).isEqualTo(CHATBOT_DEFAULT_LANGUAGE);
        assertThat(AgentContract.languageOf(Locale.ENGLISH)).isEqualTo("en");
        assertThat(AgentContract.languageOf(Locale.US)).isEqualTo("en");
        assertThat(AgentContract.languageOf(Locale.KOREAN)).isEqualTo("ko");
        assertThat(AgentContract.languageOf(Locale.KOREA)).isEqualTo("ko");
        assertThat(AgentContract.languageOf(Locale.FRENCH)).isEqualTo("ko");
        assertThat(AgentContract.languageOf(null)).isEqualTo("ko");
    }

    @Test
    @DisplayName("모양 정규식이 챗봇과 글자까지 같다")
    void shapes() {
        assertThat(AgentContract.CALLER_SHAPE.pattern()).isEqualTo(CHATBOT_CALLER);
        assertThat(AgentContract.TIMEZONE_SHAPE.pattern()).isEqualTo(CHATBOT_TIMEZONE);
        assertThat(AgentContract.DATA_TOKEN_SHAPE.pattern()).isEqualTo(CHATBOT_DATA_TOKEN);
        assertThat(AgentContract.MODEL_KEY_SHAPE.pattern()).isEqualTo(CHATBOT_MODEL_KEY);
        assertThat(AgentContract.DAILY_COST_SHAPE.pattern()).isEqualTo(CHATBOT_DAILY_COST);
    }

    @Test
    @DisplayName("문 · 본문 상한 · 받는 칸 · outcome · 이벤트가 챗봇과 같다")
    void doorsAndShapes() {
        assertThat(AgentContract.CHAT_PATH).isEqualTo(CHATBOT_API_PATH);
        assertThat(AgentContract.STREAM_PATH).isEqualTo(CHATBOT_STREAM_PATH);
        assertThat(AgentContract.BODY_MAX_BYTES).isEqualTo(CHATBOT_BODY_MAX_BYTES);
        assertThat(AgentContract.BODY_FIELDS).isEqualTo(CHATBOT_TAKES);
        assertThat(AgentContract.OUTCOMES).isEqualTo(CHATBOT_OUTCOMES);
        assertThat(AgentContract.EVENTS).isEqualTo(CHATBOT_EVENTS);
    }

    @Test
    @DisplayName("다시 심는 본문 — 칸 · 쌍의 칸 · 쌍 수 · 48KB 가 약속과 같고, 평소 길의 8KB 는 그대로 · bad_history 는 접는다")
    void seedShapes() {
        assertThat(AgentContract.SEED_FIELDS).isEqualTo(CHATBOT_SEED_FIELDS).doesNotContain("conversation");
        assertThat(AgentContract.SEED_PAIR_FIELDS).isEqualTo(CHATBOT_SEED_PAIR_FIELDS);
        assertThat(AgentContract.SEED_PAIRS_MAX).isEqualTo(CHATBOT_SEED_PAIRS_MAX);
        assertThat(AgentContract.SEED_BODY_MAX_BYTES).isEqualTo(CHATBOT_SEED_BODY_MAX_BYTES);
        assertThat(AgentContract.BODY_MAX_BYTES).isEqualTo(8 * 1024);
        assertThat(AgentContract.FOLDED).contains("bad_history", "unknown_field");
    }

    @Test
    @DisplayName("챗봇의 닫힌 코드는 전부 '넘김' 또는 '접음' 중 하나이고, 넘기는 것은 코드 · 상태가 챗봇과 같다")
    void everyChatbotCodeIsDecided() {
        Set<String> decided = new HashSet<>(AgentContract.PASSED_THROUGH.keySet());
        decided.addAll(AgentContract.FOLDED);
        assertThat(decided).isEqualTo(CHATBOT_ERRORS.keySet());
        assertThat(AgentContract.PASSED_THROUGH.keySet()).doesNotContainAnyElementsOf(AgentContract.FOLDED);

        AgentContract.PASSED_THROUGH.forEach((code, desk) -> {
            assertThat(desk.getCode()).as("코드 값").isEqualTo(code);
            assertThat(desk.getHttpStatus().value()).as(code + " 상태").isEqualTo(CHATBOT_ERRORS.get(code));
        });
    }

    @Test
    @DisplayName("백엔드가 먼저 보는 본문 코드도 챗봇과 같은 코드 · 상태다")
    void bodyCodesMatch() {
        Map<DeskErrorCode, String> ours = new HashMap<>();
        ours.put(DeskErrorCode.ASSISTANT_BAD_JSON, "bad_json");
        ours.put(DeskErrorCode.ASSISTANT_UNKNOWN_FIELD, "unknown_field");
        ours.put(DeskErrorCode.ASSISTANT_NOT_JSON, "not_json");
        ours.put(DeskErrorCode.ASSISTANT_TOO_LARGE, "too_large");
        ours.forEach((desk, code) -> {
            assertThat(desk.getCode()).isEqualTo(code);
            assertThat(desk.getHttpStatus().value()).isEqualTo(CHATBOT_ERRORS.get(code));
        });
    }

    @Test
    @DisplayName("대리 표가 열리는 경로 = 챗봇이 부르는 GET 여덟(글자까지)")
    @SuppressWarnings("unchecked")
    void agentPathsMatchChatbotPaths() throws Exception {
        Field field = io.groo.damda.security.filter.JwtAuthenticationFilter.class.getDeclaredField("AGENT_ALLOWED_PATHS");
        field.setAccessible(true);
        Set<String> allowed = (Set<String>) field.get(null);

        assertThat(allowed).isEqualTo(CHATBOT_BACKEND_PATHS);
    }
}
