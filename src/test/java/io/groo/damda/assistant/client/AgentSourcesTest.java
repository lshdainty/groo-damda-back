package io.groo.damda.assistant.client;

import io.groo.damda.assistant.service.dto.ChatSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** 근거 목록(13-④-b) 다시 보기 — 챗봇이 준 값을 믿지 않는다. 없어도 되는 칸이고, 틀린 줄은 그 줄만 뺀다. */
class AgentSourcesTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private List<ChatSource> of(String raw) {
        return AgentContract.sourcesOf(json.readTree(raw));
    }

    private static String line(String n, String title, String from) {
        return "{\"n\":" + n + ",\"title\":" + title + ",\"from\":" + from + "}";
    }

    @Test
    @DisplayName("숫자가 챗봇 config 와 같다 — 10줄 · 번호 99 · 제목 80 · 출처 40")
    void numbersMatchTheChatbot() {
        assertThat(AgentContract.SOURCES_MAX).isEqualTo(10);
        assertThat(AgentContract.SOURCE_NUMBER_MAX).isEqualTo(99);
        assertThat(AgentContract.SOURCE_TITLE_MAX_CHARS).isEqualTo(80);
        assertThat(AgentContract.SOURCE_FROM_MAX_CHARS).isEqualTo(40);
    }

    @Test
    @DisplayName("옛 챗봇(칸 없음) · null · 배열이 아닌 값은 빈 목록")
    void missingOrNotAnArray() {
        assertThat(AgentContract.sourcesOf(null)).isEmpty();
        assertThat(of("null")).isEmpty();
        assertThat(of("{\"n\":1,\"title\":\"a\",\"from\":\"b\"}")).isEmpty();
        assertThat(of("\"[1] 예산\"")).isEmpty();
        assertThat(of("7")).isEmpty();
    }

    @Test
    @DisplayName("맞는 줄은 셋 칸 그대로 · 낯선 칸은 버린다")
    void goodLinesKeepThreeFields() {
        assertThat(of("[{\"n\":1,\"title\":\"예산 정하기\",\"from\":\"담다 사용 안내\",\"url\":\"https://x\",\"score\":0.9},"
            + line("2", "\"카테고리\"", "\"\"") + "]"))
            .containsExactly(new ChatSource(1, "예산 정하기", "담다 사용 안내"), new ChatSource(2, "카테고리", ""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "100", "-1", "\"1\"", "1.5", "true", "null", "99999999999"})
    @DisplayName("n 이 1 ~ 99 의 정수가 아니면 그 줄만 뺀다")
    void badNumbers(String n) {
        assertThat(of("[" + line(n, "\"틀림\"", "\"x\"") + "," + line("3", "\"맞음\"", "\"x\"") + "]"))
            .containsExactly(new ChatSource(3, "맞음", "x"));
    }

    @Test
    @DisplayName("title 1 ~ 80자 · from 0 ~ 40자(코드 포인트) · 글이 아니거나 제어 문자가 있으면 그 줄만 뺀다")
    void badTexts() {
        String t80 = "가".repeat(80);
        String emoji80 = "😀".repeat(80); // UTF-16 으로는 160 — 코드 포인트로 센다
        assertThat(of("[" + String.join(",",
            line("1", "\"" + t80 + "\"", "\"" + "나".repeat(40) + "\""),
            line("2", "\"" + t80 + "가\"", "\"x\""),
            line("3", "\"\"", "\"x\""),
            line("4", "\"x\"", "\"" + "나".repeat(41) + "\""),
            line("5", "1", "\"x\""),
            line("6", "\"x\"", "null"),
            line("7", "\"줄\\n바꿈\"", "\"x\""),
            line("8", "\"x\"", "\"\\u0000\""),
            line("9", "\"" + emoji80 + "\"", "\"x\"")) + "]"))
            .extracting(ChatSource::n).containsExactly(1, 9);
        assertThat(of("[{\"n\":1,\"title\":\"a\"}]")).isEmpty(); // from 이 빠짐
    }

    @Test
    @DisplayName("11개 이상이면 앞의 10개만 본다 · 같은 번호는 처음 것만 · 원소가 객체가 아니면 그 줄만 뺀다")
    void capsDuplicatesAndNonObjects() {
        String eleven = IntStream.rangeClosed(1, 11).mapToObj(i -> line(String.valueOf(i), "\"t" + i + "\"", "\"f\""))
            .collect(Collectors.joining(",", "[", "]"));
        assertThat(of(eleven)).extracting(ChatSource::n).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        assertThat(of("[" + line("2", "\"앞\"", "\"f\"") + "," + line("2", "\"뒤\"", "\"f\"") + ",\"글\",[1],5]"))
            .containsExactly(new ChatSource(2, "앞", "f"));
        // 틀린 줄의 번호는 뒤에 오는 맞는 줄을 막지 않는다
        assertThat(of("[" + line("4", "\"\"", "\"f\"") + "," + line("4", "\"맞음\"", "\"f\"") + "]"))
            .containsExactly(new ChatSource(4, "맞음", "f"));
    }

    @Test
    @DisplayName("돌려준 목록은 고칠 수 없다")
    void immutable() {
        JsonNode node = json.readTree("[" + line("1", "\"a\"", "\"b\"") + "]");
        List<ChatSource> sources = AgentContract.sourcesOf(node);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sources.add(new ChatSource(2, "c", "d")))
            .isInstanceOf(UnsupportedOperationException.class);
    }
}
