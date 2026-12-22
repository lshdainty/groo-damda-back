package io.groo.damda.assistant.client;

import io.groo.damda.assistant.service.dto.ChatSource;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.security.session.support.UserAgentParser;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 백엔드 ↔ 챗봇 약속(groo-damda-agent {@code notes/13-contract.md}, 챗봇 main {@code e053d2d})을 코드로 옮긴 것.
 * 머리말 이름 · 모양 · 경로 · 닫힌 코드 · 이벤트가 여기 한 곳에 있다. 약속이 바뀌면 이 파일과
 * {@code AgentContractTest}(챗봇 쪽 값을 상수로 옮겨 대조) 를 같이 고친다.
 */
public final class AgentContract {

    private AgentContract() {
    }

    // ── 문(§1) ──
    public static final String CHAT_PATH = "/chat";
    public static final String STREAM_PATH = "/chat/stream";

    // ── 머리말(§2) — 백엔드가 채운다. 손님이 보낸 같은 이름의 머리말은 옮기지 않는다(새로 짓는다) ──
    public static final String CALLER_HEADER = "X-Damda-Caller";
    public static final String TIMEZONE_HEADER = "X-Damda-Timezone";
    public static final String DATA_TOKEN_HEADER = "X-Damda-Data-Token";
    public static final String MODEL_KEY_HEADER = "X-Damda-Model-Key";
    public static final String DAILY_COST_HEADER = "X-Damda-Daily-Cost";
    /**
     * 답의 언어(챗봇 13-④-L). 값은 {@link #LANGUAGES} 의 낱말 그대로 — 챗봇은 그 밖(대문자 · {@code en-US} · 빈 값)을
     * {@code bad_caller} 로 거절한다. 머리말을 모르는 옛 챗봇은 이 머리말을 읽지 않는다(한국어로 답한다).
     */
    public static final String LANGUAGE_HEADER = "X-Damda-Language";

    /** 답의 언어 닫힌 묶음(챗봇 {@code config.LANGUAGES}). 화면의 언어 설정(Accept-Language → 리졸버)에서 고른다. */
    public static final Set<String> LANGUAGES = Set.of("ko", "en");
    public static final String DEFAULT_LANGUAGE = "ko";

    /** 챗봇이 받는 모양 — 우리가 만든 값이 이 안인지 보내기 전에 본다(어긋나면 보내지 않고 접는다). */
    public static final Pattern CALLER_SHAPE = Pattern.compile("[A-Za-z0-9_-]{16,128}");
    public static final Pattern TIMEZONE_SHAPE = Pattern.compile("[A-Za-z][A-Za-z0-9_+/-]{0,63}");
    public static final Pattern DATA_TOKEN_SHAPE = Pattern.compile("[A-Za-z0-9._~+/=-]{16,4096}");
    public static final Pattern MODEL_KEY_SHAPE = Pattern.compile("[A-Za-z0-9_-]{16,256}");
    public static final Pattern DAILY_COST_SHAPE = Pattern.compile("\\d{1,3}(\\.\\d{1,2})?");

    /** 챗봇이 만드는 대화 id(secrets.token_urlsafe(24) → 32자). 지우기 문의 경로에 끼우기 전에 본다. */
    public static final Pattern CONVERSATION_SHAPE = Pattern.compile("[A-Za-z0-9_-]{32}");

    /**
     * 요청의 로케일 → 답의 언어 낱말. 영어면 {@code en}, 그 밖(한국어 · 지원하지 않는 언어 · 없음)은 {@code ko}.
     * 로케일은 core 의 {@code AcceptHeaderLocaleResolver}(ko · en, 기본 ko)가 고른 것이라 {@code en-US} 도 영어다.
     */
    public static String languageOf(Locale locale) {
        return locale != null && "en".equals(locale.getLanguage()) ? "en" : DEFAULT_LANGUAGE;
    }

    /**
     * 손님의 화면 종류(2026-12-07). 값은 {@link #SCREENS} 의 낱말 그대로. <b>모르면 보내지 않는다</b> — 챗봇은 머리말이
     * 없으면 화면을 모르는 채로(지금처럼) 답한다. 손님이 보낸 같은 이름의 머리말은 옮기지 않는다(새로 짓는다).
     */
    public static final String SCREEN_HEADER = "X-Damda-Screen";

    /** 화면 종류 닫힌 묶음 — 앱 · 넓은 웹 · 모바일웹 · (넓이를 모르는) 웹. */
    public static final String SCREEN_APP = "app";
    public static final String SCREEN_DESKTOP = "desktop";
    public static final String SCREEN_MOBILE_WEB = "mobile_web";
    public static final String SCREEN_WEB = "web";
    public static final Set<String> SCREENS = Set.of(SCREEN_APP, SCREEN_DESKTOP, SCREEN_MOBILE_WEB, SCREEN_WEB);

    /**
     * 손님(프론트) → 백엔드: 웹 화면의 넓이. 값은 {@link #CLIENT_LAYOUTS} 의 낱말 그대로(대소문자 · 공백도 다르면 모름).
     * 없어도 되는 머리말이고, 그 밖의 값이어도 오류를 내지 않는다(모름 → {@code web}). 챗봇으로 옮기지 않는다.
     */
    public static final String CLIENT_LAYOUT_HEADER = "X-Client-Layout";
    public static final String LAYOUT_DESKTOP = "desktop";
    public static final String LAYOUT_MOBILE = "mobile";
    public static final Set<String> CLIENT_LAYOUTS = Set.of(LAYOUT_DESKTOP, LAYOUT_MOBILE);

    /**
     * 요청의 User-Agent 와 {@code X-Client-Layout} → 화면 종류 낱말, 모르면 {@code null}(머리말을 보내지 않는다).
     *
     * <ol>
     *   <li>담다 앱({@code Porest/…} · 옛 앱 {@code Dart/…})이면 {@code app} — layout 머리말은 무시한다.</li>
     *   <li>브라우저면 layout 이 {@code desktop} → {@code desktop}, {@code mobile} → {@code mobile_web}, 없거나 그 밖 → {@code web}.</li>
     *   <li>UA 가 없거나 둘 다 아니면(직접 호출 · 스크립트) {@code null}.</li>
     * </ol>
     * 앱 · 브라우저의 기준은 {@link UserAgentParser#clientKindOf}(로그인 기기 이름과 같은 판정). UA 원문은 여기서 낱말로만
     * 줄이고 어디에도 남기지 않는다.
     */
    public static String screenOf(String userAgent, String clientLayout) {
        return switch (UserAgentParser.clientKindOf(userAgent)) {
            case APP -> SCREEN_APP;
            case BROWSER -> {
                if (LAYOUT_DESKTOP.equals(clientLayout)) {
                    yield SCREEN_DESKTOP;
                }
                yield LAYOUT_MOBILE.equals(clientLayout) ? SCREEN_MOBILE_WEB : SCREEN_WEB;
            }
            case UNKNOWN -> null;
        };
    }

    /** 본문 상한(챗봇 {@code API_BODY_MAX_BYTES}). */
    public static final int BODY_MAX_BYTES = 8 * 1024;

    /** 본문이 받는 칸(챗봇 {@code api/reply.py} 의 TAKES). 손님 → 백엔드의 본문도 이 두 칸뿐이다. */
    public static final Set<String> BODY_FIELDS = Set.of("question", "conversation");

    // ── 이어 묻기를 다시 심는 본문(2026-12-22 약속) — 챗봇이 그 대화를 모를 때만 백엔드가 짓는다 ──

    /**
     * 다시 심는 본문의 칸 — {@code {"question": 글, "history": [{"question": 글, "answer": 글}, …]}}. {@code conversation}
     * 칸은 없다(챗봇이 새 대화를 열고 새 id 를 돌려준다). 보낼 쌍이 없으면 {@code history} 칸 없이 {@code question} 만.
     */
    public static final Set<String> SEED_FIELDS = Set.of("question", "history");
    /** history 항목 하나의 칸 — 정확히 이 둘. */
    public static final Set<String> SEED_PAIR_FIELDS = Set.of("question", "answer");
    /** history 에 싣는 쌍의 수 상한(챗봇 기억의 턴 수와 같다). 오래된 것부터 보낸다. */
    public static final int SEED_PAIRS_MAX = 4;
    /**
     * 다시 심는 본문의 상한(직렬화한 UTF-8 바이트). 이 길에서만 — 평소 길은 {@link #BODY_MAX_BYTES} 그대로.
     * 넘으면 백엔드가 오래된 쌍부터 뺀다(챗봇은 쌍마다 길이를 다시 거른다 — 백엔드는 거르지 않는다).
     */
    public static final int SEED_BODY_MAX_BYTES = 48 * 1024;

    /** 답의 outcome 닫힌 묶음(§1). */
    public static final Set<String> OUTCOMES =
        Set.of("answered", "blocked", "refused", "empty", "limit", "error", "cancelled");

    // ── 근거 목록(§1 sources, 13-④-b) — 챗봇 config 의 SOURCES_MAX · SOURCE_NUMBER_MAX · SOURCE_TITLE_MAX_CHARS · SOURCE_FROM_MAX_CHARS ──
    public static final int SOURCES_MAX = 10;
    public static final int SOURCE_NUMBER_MAX = 99;
    public static final int SOURCE_TITLE_MAX_CHARS = 80;
    public static final int SOURCE_FROM_MAX_CHARS = 40;

    /**
     * 챗봇이 준 {@code sources} 를 다시 본다 — 챗봇의 값을 믿고 그대로 넘기지 않는다. <b>없어도 되는 칸</b>이다: 없거나
     * (옛 챗봇) 배열이 아니면 빈 목록이고, 그 때문에 답 전체를 버리지 않는다(새 백엔드 + 옛 챗봇이 깨지지 않게).
     *
     * <p>앞에서부터 {@link #SOURCES_MAX} 개의 원소만 본다(넘는 것은 버린다). 줄마다: 객체 · {@code n} 은 1 ~ 99 의 정수
     * (소수 · 글자 · 참거짓은 아님) · {@code title} 은 1 ~ 80자 글 · {@code from} 은 0 ~ 40자 글(글자 수는 코드 포인트) ·
     * 두 글에 제어 문자가 없음 · 앞에서 나온 번호가 아님. 틀린 줄은 그 줄만 뺀다. {@code n · title · from} 밖의 칸은 버린다.
     */
    public static List<ChatSource> sourcesOf(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<ChatSource> kept = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < Math.min(node.size(), SOURCES_MAX); i++) {
            JsonNode line = node.get(i);
            if (line == null || !line.isObject()) {
                continue;
            }
            JsonNode n = line.get("n");
            JsonNode title = line.get("title");
            JsonNode from = line.get("from");
            if (n == null || !n.isIntegralNumber() || !n.canConvertToInt()) {
                continue;
            }
            int number = n.intValue();
            if (number < 1 || number > SOURCE_NUMBER_MAX || !seen.add(number)) {
                continue;
            }
            if (!fits(title, 1, SOURCE_TITLE_MAX_CHARS) || !fits(from, 0, SOURCE_FROM_MAX_CHARS)) {
                seen.remove(number);
                continue;
            }
            kept.add(new ChatSource(number, title.asString(), from.asString()));
        }
        return List.copyOf(kept);
    }

    private static boolean fits(JsonNode text, int min, int max) {
        if (text == null || !text.isString()) {
            return false;
        }
        String value = text.asString();
        int length = value.codePointCount(0, value.length());
        return length >= min && length <= max && value.codePoints().noneMatch(Character::isISOControl);
    }

    /** 흘려보내기의 이벤트 넷(§4). 이 밖의 이벤트는 손님에게 넘기지 않는다. */
    public static final Set<String> EVENTS = Set.of("progress", "answer", "done", "error");

    /**
     * 챗봇의 닫힌 코드 가운데 <b>손님에게 그대로 넘기는 것</b> — 코드 · 상태값을 바꾸지 않는다(§3). 상태값이 표와 다르면
     * 넘기지 않고 접는다(모양이 어긋난 응답).
     */
    public static final Map<String, DeskErrorCode> PASSED_THROUGH = Map.ofEntries(
        Map.entry("bad_question", DeskErrorCode.ASSISTANT_BAD_QUESTION),
        Map.entry("bad_conversation", DeskErrorCode.ASSISTANT_BAD_CONVERSATION),
        Map.entry("key_missing", DeskErrorCode.ASSISTANT_KEY_MISSING),
        Map.entry("key_invalid", DeskErrorCode.ASSISTANT_KEY_INVALID),
        Map.entry("key_limited", DeskErrorCode.ASSISTANT_KEY_LIMITED),
        Map.entry("model_busy", DeskErrorCode.ASSISTANT_MODEL_BUSY),
        Map.entry("daily_cost", DeskErrorCode.ASSISTANT_DAILY_COST),
        Map.entry("daily_calls", DeskErrorCode.ASSISTANT_DAILY_CALLS),
        Map.entry("too_many", DeskErrorCode.ASSISTANT_TOO_MANY),
        Map.entry("busy", DeskErrorCode.ASSISTANT_BUSY),
        Map.entry("conversation_busy", DeskErrorCode.ASSISTANT_CONVERSATION_BUSY),
        Map.entry("unknown_conversation", DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION),
        Map.entry("conversation_full", DeskErrorCode.ASSISTANT_CONVERSATION_FULL),
        Map.entry("server_error", DeskErrorCode.ASSISTANT_SERVER_ERROR),
        Map.entry("timeout", DeskErrorCode.ASSISTANT_TIMEOUT)
    );

    /**
     * 백엔드 ↔ 챗봇 사이의 일이라 <b>접는</b> 코드 — 손님에게는 {@code ASSIST_009} 하나로 보인다. 서비스 비밀 틀림
     * ({@code unauthorized} — 손님을 로그인 화면으로 보내면 안 된다) · 머리말 모양 · 본문 모양(백엔드가 먼저 보므로
     * 여기 오면 백엔드의 버그다) · 다시 심는 본문의 모양({@code bad_history} — 백엔드가 짓는 칸이라 역시 백엔드의 버그) ·
     * 주소 · 방법. 이 밖의 모르는 코드도 접는다.
     */
    public static final Set<String> FOLDED = Set.of(
        "unauthorized", "bad_caller", "bad_host", "bad_json", "unknown_field", "not_json",
        "too_large", "too_slow", "not_found", "method_not_allowed", "bad_history");
}
