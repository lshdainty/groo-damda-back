package io.groo.damda.assistant.controller;

import io.groo.core.exception.BusinessException;
import io.groo.core.util.MessageResolver;
import io.groo.damda.assistant.service.AssistantRelayService;
import io.groo.damda.assistant.service.AssistantSettingService;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.SettingsCommand;
import io.groo.damda.assistant.service.dto.AssistantServiceDto.Status;
import io.groo.damda.assistant.service.dto.ChatAnswer;
import io.groo.damda.assistant.service.dto.ModelKey;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.principal.JwtClaimsPrincipal;
import io.groo.damda.security.principal.JwtUserPrincipal;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
import io.groo.damda.support.security.WithLoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 챗봇 문 슬라이스 — 응답 모양 · 키 본문 읽기 · 닫힌 코드의 봉투 · access 토큰만. */
@WebMvcTest(controllers = AssistantApiController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class, StreamRejectionWriter.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 7L)
class AssistantApiControllerTest {

    private static final String KEY = "sk-ant-api03-keyMARK_" + "k".repeat(30);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AssistantRelayService relayService;
    @MockitoBean private AssistantSettingService settingService;
    @MockitoBean private io.groo.damda.assistant.service.AssistantHistoryService historyService;
    @MockitoBean private MessageResolver messageResolver;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static Status sampleStatus() {
        return new Status(true, true, LocalDateTime.of(2026, 11, 30, 1, 2), false, new BigDecimal("0.30"), false,
            new BigDecimal("1.00"), true, LocalDateTime.of(2026, 11, 30, 1, 3));
    }

    @Test
    @DisplayName("묻기 — 봉투 안에 answer · outcome · conversation")
    void chat() throws Exception {
        given(relayService.chat(any(), any(), anyString(), any())).willReturn(new ChatAnswer("답", "answered", "c".repeat(32), List.of()));

        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.answer").value("답"))
            .andExpect(jsonPath("$.data.outcome").value("answered"))
            .andExpect(jsonPath("$.data.conversation").value("c".repeat(32)));
    }

    private static final String CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    @Test
    @DisplayName("묻기 — User-Agent · X-Client-Layout 을 화면 낱말로 줄여 서비스에 넘긴다(UA 원문은 넘기지 않는다)")
    void chatPassesScreenWord() throws Exception {
        given(relayService.chat(any(), any(), anyString(), any())).willReturn(new ChatAnswer("답", "answered", "c".repeat(32), List.of()));

        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}")
                .header("User-Agent", CHROME_UA).header("X-Client-Layout", "mobile"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}")
                .header("User-Agent", CHROME_UA).header("X-Client-Layout", "desktop"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}")
                .header("User-Agent", CHROME_UA))
            .andExpect(status().isOk());
        // 앱이면 layout 머리말은 무시한다
        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}")
                .header("User-Agent", "Porest/1.4.2 (iOS 18.1)").header("X-Client-Layout", "desktop"))
            .andExpect(status().isOk());

        verify(relayService).chat(any(), eq("mobile_web"), anyString(), any());
        verify(relayService).chat(any(), eq("desktop"), anyString(), any());
        verify(relayService).chat(any(), eq("web"), anyString(), any());
        verify(relayService).chat(any(), eq("app"), anyString(), any());
    }

    @Test
    @DisplayName("묻기 — UA 가 없거나 브라우저 · 앱이 아니면 화면은 null(챗봇에 머리말을 보내지 않는다)")
    void chatWithoutKnownClientPassesNull() throws Exception {
        given(relayService.chat(any(), any(), anyString(), any())).willReturn(new ChatAnswer("답", "answered", "c".repeat(32), List.of()));

        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}")
                .header("X-Client-Layout", "desktop"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}")
                .header("User-Agent", "curl/8.7.1").header("X-Client-Layout", "mobile"))
            .andExpect(status().isOk());

        verify(relayService, org.mockito.Mockito.times(2)).chat(any(), org.mockito.ArgumentMatchers.isNull(), anyString(), any());
    }

    @Test
    @DisplayName("흘려 묻기도 같은 화면 낱말을 서비스에 넘긴다")
    void streamPassesScreenWord() throws Exception {
        mockMvc.perform(post("/api/v1/assistant/chat/stream").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"q\"}").header("User-Agent", CHROME_UA).header("X-Client-Layout", "desktop"))
            .andExpect(status().isOk());

        verify(relayService).openStream(any(), eq("desktop"), anyString(), any());
    }

    @Test
    @DisplayName("챗봇 코드는 봉투의 code 와 상태에 그대로 — key_missing 400")
    void passedThroughCodeInEnvelope() throws Exception {
        given(relayService.chat(any(), any(), anyString(), any())).willThrow(new BusinessException(DeskErrorCode.ASSISTANT_KEY_MISSING));

        mockMvc.perform(post("/api/v1/assistant/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.code").value("key_missing"));
    }

    @Test
    @DisplayName("상태 — 키는 등록 여부 · 시각만")
    void statusHasNoKey() throws Exception {
        given(settingService.status(7L)).willReturn(sampleStatus());

        String body = mockMvc.perform(get("/api/v1/users/me/assistant"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.keyRegistered").value(true))
            .andExpect(jsonPath("$.data.enabled").value(true))
            .andExpect(jsonPath("$.data.dailyCostMax").value("1.00"))
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("apiKey", "Enc", "sk-ant");
    }

    @Test
    @DisplayName("상태 — 금액은 소수 둘째 자리 글자, 시각은 [UTC] 선례대로 오프셋 없이(13-④-0)")
    void statusMoneyIsTextAndTimesFollowTheUtcPrecedent() throws Exception {
        given(settingService.status(7L)).willReturn(new Status(true, true, LocalDateTime.of(2026, 11, 30, 1, 2), false,
            new BigDecimal("0.3"), true, new BigDecimal("1"), true, LocalDateTime.of(2026, 11, 30, 1, 3, 4)));

        String body = mockMvc.perform(get("/api/v1/users/me/assistant"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.dailyCostLimit").value("0.30"))
            .andExpect(jsonPath("$.data.dailyCostMax").value("1.00"))
            .andExpect(jsonPath("$.data.consentAt").value("2026-11-30T01:02:00"))
            .andExpect(jsonPath("$.data.keyRegisteredAt").value("2026-11-30T01:03:04"))
            .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("\"dailyCostLimit\":\"0.30\"", "\"dailyCostMax\":\"1.00\"");
    }

    @Test
    @DisplayName("상태 — 고른 상한이 없어도(null) 칸은 글자 규칙을 깨지 않는다")
    void statusWithoutConsent() throws Exception {
        given(settingService.status(7L)).willReturn(new Status(false, false, null, true, new BigDecimal("0.30"), false,
            new BigDecimal("1.00"), false, null));

        mockMvc.perform(get("/api/v1/users/me/assistant"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.dailyCostLimit").value("0.30"))
            .andExpect(jsonPath("$.data.consentAt").value(nullValue()))
            .andExpect(jsonPath("$.data.keyRegisteredAt").value(nullValue()));
    }

    @Test
    @DisplayName("설정 — 본문을 명령으로 옮긴다")
    void settings() throws Exception {
        given(settingService.updateSettings(eq(7L), any())).willReturn(sampleStatus());

        mockMvc.perform(put("/api/v1/users/me/assistant/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"consent\":true,\"dailyCostLimit\":0.25}"))
            .andExpect(status().isOk());

        verify(settingService).updateSettings(7L, new SettingsCommand(true, true, new BigDecimal("0.25"), false));
    }

    @Test
    @DisplayName("설정 — 상한은 글자로 받는다(숫자도 계속 받는다)")
    void settingsTakesTheLimitAsText() throws Exception {
        given(settingService.updateSettings(eq(7L), any())).willReturn(sampleStatus());

        mockMvc.perform(put("/api/v1/users/me/assistant/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"dailyCostLimit\":\"0.50\"}"))
            .andExpect(status().isOk());

        verify(settingService).updateSettings(7L, new SettingsCommand(null, null, new BigDecimal("0.50"), false));
    }

    @Test
    @DisplayName("키 넣기 — apiKey 한 칸만 받아 키 값으로 넘긴다")
    void registerKey() throws Exception {
        given(settingService.registerKey(eq(7L), any())).willReturn(sampleStatus());

        mockMvc.perform(put("/api/v1/users/me/assistant/key").contentType(MediaType.APPLICATION_JSON)
                .content("{\"apiKey\":\"" + KEY + "\"}"))
            .andExpect(status().isOk());

        verify(settingService).registerKey(7L, ModelKey.parse(KEY));
    }

    @Test
    @DisplayName("키 넣기 — 모양이 어긋나면 ASSIST_005(받은 값 · 칸 이름을 싣지 않음), 서비스는 부르지 않는다")
    void registerKeyMalformed() throws Exception {
        for (String body : List.of("{\"apiKey\":\"ghp_x\"}", "{\"apiKey\":\"" + KEY + "\",\"x\":1}", "not json",
                "{\"apiKey\":1}", "{\"apiKey\":\"" + KEY + "\",\"apiKey\":\"" + KEY + "\"}", "{}",
                "{\"apiKey\":\"" + "k".repeat(3000) + "\"}")) {
            String response = mockMvc.perform(put("/api/v1/users/me/assistant/key")
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASSIST_005"))
                .andReturn().getResponse().getContentAsString();
            assertThat(response).doesNotContain("MARK", "ghp_", "apiKey");
        }
        mockMvc.perform(put("/api/v1/users/me/assistant/key").contentType(MediaType.TEXT_PLAIN).content(KEY))
            .andExpect(jsonPath("$.code").value("ASSIST_005"));
        verify(settingService, never()).registerKey(any(), any());
    }

    @Test
    @DisplayName("키 지우기 · 대화 지우기(하나 · 전부) · 옛 지우기 문은 없다")
    void deletes() throws Exception {
        given(settingService.deleteKey(7L)).willReturn(sampleStatus());

        mockMvc.perform(delete("/api/v1/users/me/assistant/key")).andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/assistant/conversations/" + "z".repeat(24))).andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/assistant/conversations")).andExpect(status().isOk());

        verify(relayService).deleteConversation(any(), eq("z".repeat(24)));
        verify(relayService).deleteAllConversations(any());
        mockMvc.perform(delete("/api/v1/assistant/chat/" + "c".repeat(32)))
            .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(200));
    }

    @Test
    @DisplayName("대화 목록 · 하나 — 표시 · 제목 · 턴 수 · 닫힘 · 턴들(챗봇 id 없음)")
    void conversations() throws Exception {
        given(relayService.historyReader(any())).willReturn(7L);
        given(historyService.list(eq(7L), any())).willReturn(new org.springframework.data.domain.PageImpl<>(
            List.of(new io.groo.damda.assistant.service.dto.AssistantHistoryDto.Summary("z".repeat(24), "제목", 2,
                LocalDateTime.of(2026, 11, 30, 1, 2), false)),
            org.springframework.data.domain.PageRequest.of(0, 20), 1));
        given(historyService.read(7L, "z".repeat(24))).willReturn(new io.groo.damda.assistant.service.dto.AssistantHistoryDto.Detail(
            "z".repeat(24), "제목", true, false, LocalDateTime.of(2026, 11, 30, 1, 2),
            List.of(new io.groo.damda.assistant.service.dto.AssistantHistoryDto.TurnView(1, "질문", "답 [1]", "answered", "ko",
                    LocalDateTime.of(2026, 11, 30, 1, 2),
                    List.of(new io.groo.damda.assistant.service.dto.ChatSource(1, "예산 정하기", "담다 사용 안내"))),
                new io.groo.damda.assistant.service.dto.AssistantHistoryDto.TurnView(2, "옛 턴", "답", "answered", "ko",
                    LocalDateTime.of(2026, 11, 30, 1, 3), List.of()))));

        mockMvc.perform(get("/api/v1/assistant/conversations?page=0&size=20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.content[0].id").value("z".repeat(24)))
            .andExpect(jsonPath("$.data.content[0].turnCount").value(2))
            .andExpect(jsonPath("$.data.content[0].closed").value(false));
        mockMvc.perform(get("/api/v1/assistant/conversations/" + "z".repeat(24)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.closed").value(true))
            .andExpect(jsonPath("$.data.canContinue").value(false))
            .andExpect(jsonPath("$.data.turns[0].question").value("질문"))
            .andExpect(jsonPath("$.data.turns[0].language").value("ko"))
            .andExpect(jsonPath("$.data.turns[0].sources[0].n").value(1))
            .andExpect(jsonPath("$.data.turns[0].sources[0].title").value("예산 정하기"))
            .andExpect(jsonPath("$.data.turns[0].sources[0].from").value("담다 사용 안내"))
            .andExpect(jsonPath("$.data.turns[1].sources").isArray())
            .andExpect(jsonPath("$.data.turns[1].sources").isEmpty());
        // 목록 문에는 싣지 않는다
        mockMvc.perform(get("/api/v1/assistant/conversations?page=0&size=20"))
            .andExpect(jsonPath("$.data.content[0].sources").doesNotExist());
    }

    @Test
    @DisplayName("설정 · 키 문은 access 토큰만 — 대리 표면 AUTH_003")
    void agentTokenCannotTouchSettings() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            new JwtUserPrincipal(new JwtClaimsPrincipal("t", null, null, 7L, "agent", "s", null)), null, List.of()));

        mockMvc.perform(get("/api/v1/users/me/assistant")).andExpect(jsonPath("$.code").value("AUTH_003"));
        mockMvc.perform(delete("/api/v1/users/me/assistant/key")).andExpect(jsonPath("$.code").value("AUTH_003"));
        verify(settingService, never()).deleteKey(any());
    }

    @Test
    @DisplayName("주체가 없으면 AUTH_001")
    void noPrincipal() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(get("/api/v1/users/me/assistant")).andExpect(jsonPath("$.code").value("AUTH_001"));
    }
}
