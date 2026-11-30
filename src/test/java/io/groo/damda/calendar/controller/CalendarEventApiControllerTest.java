package io.groo.damda.calendar.controller;

import io.groo.core.type.YNType;
import io.groo.core.util.MessageResolver;
import io.groo.damda.calendar.service.CalendarEventService;
import io.groo.damda.calendar.service.dto.CalendarEventServiceDto;
import io.groo.damda.calendar.type.CalendarEventType;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
import io.groo.damda.support.security.WithLoginUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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

/**
 * CalendarEvent API 슬라이스 테스트.
 *
 * <p>보안 필터는 끄고({@code addFilters=false}) {@link WithLoginUser} 로 SecurityContext 를 세팅 →
 * {@code @LoginUser} ArgumentResolver({@link WebConfig} 가 등록)가 UserPrincipal 을 주입한다.
 * 서비스는 mock — 컨트롤러의 경로/쿼리 매핑·바디 역직렬화·로그인 사용자 위임을 검증한다.
 */
@WebMvcTest(controllers = CalendarEventApiController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
class CalendarEventApiControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private CalendarEventService calendarEventService;
    // groo-core GlobalExceptionHandler(@ControllerAdvice) 의존 — 슬라이스 로드용 mock.
    @MockitoBean private MessageResolver messageResolver;

    private CalendarEventServiceDto.EventInfo sampleInfo() {
        return new CalendarEventServiceDto.EventInfo(
                10L, 1L, "회의", "설명",
                CalendarEventType.WORK, "#ffffff",
                LocalDateTime.of(2026, 7, 3, 10, 0), LocalDateTime.of(2026, 7, 3, 11, 0),
                YNType.N, null, null, null, null, null, null, YNType.N,
                List.of(), 40L, "내캘린더", "#00ff00", null, null);
    }

    @Test
    @DisplayName("POST /calendar/event — 로그인 사용자·바디로 createEvent 위임 + 응답 본문")
    void createEvent() throws Exception {
        given(calendarEventService.createEvent(any())).willReturn(sampleInfo());

        String body = """
                {"title":"회의","description":"설명","eventType":"WORK","color":"#ffffff",
                 "startDate":"2026-07-03T10:00:00","endDate":"2026-07-03T11:00:00",
                 "isAllDay":"N","reminderMinutes":[10,30],"calendarRowId":40}
                """;

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rowId").value(10))
                .andExpect(jsonPath("$.data.title").value("회의"))
                .andExpect(jsonPath("$.data.calendarRowId").value(40));

        var captor = ArgumentCaptor.forClass(CalendarEventServiceDto.CreateCommand.class);
        verify(calendarEventService).createEvent(captor.capture());
        assertThat(captor.getValue().userRowId()).isEqualTo(1L);
        assertThat(captor.getValue().title()).isEqualTo("회의");
        assertThat(captor.getValue().eventType()).isEqualTo(CalendarEventType.WORK);
        assertThat(captor.getValue().isAllDay()).isEqualTo(YNType.N);
        assertThat(captor.getValue().reminderMinutes()).containsExactly(10, 30);
        assertThat(captor.getValue().calendarRowId()).isEqualTo(40L);
    }

    @Test
    @DisplayName("GET /calendar/events — isMine: 부른 사람이 쓴 일정만 true(공유 캘린더의 남의 일정은 false · 기존 칸은 그대로)")
    void getEventsCarriesIsMine() throws Exception {
        var mine = sampleInfo();
        var others = new CalendarEventServiceDto.EventInfo(
                11L, 2L, "남의 일정", null,
                CalendarEventType.WORK, "#ffffff",
                LocalDateTime.of(2026, 7, 4, 10, 0), LocalDateTime.of(2026, 7, 4, 11, 0),
                YNType.N, null, null, null, null, null, null, YNType.N,
                List.of(), 41L, "공유캘린더", "#00ff00", null, null);
        given(calendarEventService.getEvents(eq(1L), any(), any())).willReturn(List.of(mine, others));

        mockMvc.perform(get("/api/v1/calendar/events")
                        .param("startDate", "2026-07-01T00:00:00")
                        .param("endDate", "2026-07-31T23:59:59"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events[0].isMine").value(true))
                .andExpect(jsonPath("$.data.events[0].userRowId").value(1))
                .andExpect(jsonPath("$.data.events[1].isMine").value(false))
                .andExpect(jsonPath("$.data.events[1].userRowId").value(2));
    }

    @Test
    @DisplayName("GET /calendar/events — 로그인 사용자·기간 쿼리로 getEvents 위임")
    void getEvents() throws Exception {
        given(calendarEventService.getEvents(eq(1L), any(), any()))
                .willReturn(List.of(sampleInfo()));

        mockMvc.perform(get("/api/v1/calendar/events")
                        .param("startDate", "2026-07-01T00:00:00")
                        .param("endDate", "2026-07-31T23:59:59"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events.length()").value(1))
                .andExpect(jsonPath("$.data.events[0].rowId").value(10));

        verify(calendarEventService).getEvents(
                1L,
                LocalDateTime.of(2026, 7, 1, 0, 0, 0),
                LocalDateTime.of(2026, 7, 31, 23, 59, 59));
    }

    @Test
    @DisplayName("PUT /calendar/event/{id} — id·로그인 사용자·바디로 updateEvent 위임")
    void updateEvent() throws Exception {
        given(calendarEventService.updateEvent(eq(10L), eq(1L), any()))
                .willReturn(sampleInfo());

        String body = """
                {"title":"수정회의","eventType":"PERSONAL","isAllDay":"Y",
                 "startDate":"2026-07-03T10:00:00","endDate":"2026-07-03T11:00:00"}
                """;

        mockMvc.perform(put("/api/v1/calendar/event/{id}", 10L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rowId").value(10));

        var captor = ArgumentCaptor.forClass(CalendarEventServiceDto.UpdateCommand.class);
        verify(calendarEventService).updateEvent(eq(10L), eq(1L), captor.capture());
        assertThat(captor.getValue().title()).isEqualTo("수정회의");
        assertThat(captor.getValue().eventType()).isEqualTo(CalendarEventType.PERSONAL);
        assertThat(captor.getValue().isAllDay()).isEqualTo(YNType.Y);
    }

    /**
     * D4 — 일정은 반드시 캘린더에 속한다(사용자 결정 2026-09-08). 종전에 {@code calendarRowId} 는
     * 맨 {@code Long} 이라 <b>안 보낸 것과 {@code null} 을 실은 것이 구별되지 않아 둘 다 무시</b>됐다.
     * 여기서 세 모양이 서로 다른 뜻으로 서비스에 닿는지를 붙들어 둔다.
     *
     * <p>되돌려 보는 법(네거티브 컨트롤): {@code UpdateRequest.calendarRowId} 를
     * {@code Optional<Long>} 에서 맨 {@code Long} 으로 되돌리면 컨트롤러가 세 모양을 구별하지
     * 못해 첫 두 단언이 같은 값이 되며 깨진다.
     */
    @Test
    @DisplayName("PUT /calendar/event/{id} — calendarRowId 는 키없음·null·값이 서로 다른 뜻으로 전달된다")
    void updatePassesCalendarRowIdAsThreeDistinctShapes() throws Exception {
        given(calendarEventService.updateEvent(eq(10L), eq(1L), any())).willReturn(sampleInfo());
        String base = """
                {"title":"수정회의","startDate":"2026-07-03T10:00:00","endDate":"2026-07-03T11:00:00"%s}
                """;

        mockMvc.perform(put("/api/v1/calendar/event/{id}", 10L)
                        .contentType(MediaType.APPLICATION_JSON).content(base.formatted("")))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/calendar/event/{id}", 10L)
                        .contentType(MediaType.APPLICATION_JSON).content(base.formatted(",\"calendarRowId\":null")))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/calendar/event/{id}", 10L)
                        .contentType(MediaType.APPLICATION_JSON).content(base.formatted(",\"calendarRowId\":40")))
                .andExpect(status().isOk());

        var captor = ArgumentCaptor.forClass(CalendarEventServiceDto.UpdateCommand.class);
        verify(calendarEventService, org.mockito.Mockito.times(3))
                .updateEvent(eq(10L), eq(1L), captor.capture());
        assertThat(captor.getAllValues().get(0).calendarRowId().present()).isFalse();
        assertThat(captor.getAllValues().get(1).calendarRowId())
                .isEqualTo(io.groo.damda.common.patch.Patch.set(null));
        assertThat(captor.getAllValues().get(2).calendarRowId())
                .isEqualTo(io.groo.damda.common.patch.Patch.set(40L));
    }

    @Test
    @DisplayName("PUT /calendar/event/{id} — 연 회차의 원래 시작(occurrenceStartDate)이 서비스에 닿는다, 없으면 null")
    void updatePassesOpenedOccurrenceStart() throws Exception {
        given(calendarEventService.updateEvent(eq(10L), eq(1L), any())).willReturn(sampleInfo());
        String base = """
                {"title":"헬스","startDate":"2026-09-21T10:00:00","endDate":"2026-09-21T11:00:00"%s}
                """;

        mockMvc.perform(put("/api/v1/calendar/event/{id}", 10L).contentType(MediaType.APPLICATION_JSON)
                        .content(base.formatted(",\"occurrenceStartDate\":\"2026-09-21T10:00:00\"")))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/calendar/event/{id}", 10L).contentType(MediaType.APPLICATION_JSON)
                        .content(base.formatted("")))
                .andExpect(status().isOk());

        var captor = ArgumentCaptor.forClass(CalendarEventServiceDto.UpdateCommand.class);
        verify(calendarEventService, org.mockito.Mockito.times(2))
                .updateEvent(eq(10L), eq(1L), captor.capture());
        assertThat(captor.getAllValues().get(0).occurrenceStartDate())
                .isEqualTo(java.time.LocalDateTime.of(2026, 9, 21, 10, 0));
        assertThat(captor.getAllValues().get(1).occurrenceStartDate()).isNull();
    }

    /**
     * QA #81 — 값이 빠진 요청의 답이 <b>400</b> 이어야 한다.
     *
     * <p>종전엔 이 요청이 서비스까지 내려가 {@code calendar_event.start_date} NOT NULL 앞에서
     * 터졌다 — 정확히는 {@code command.startDate().isAfter(...)} 에서 NPE 가 나 500 이었다.
     * 되돌려 보는 법(네거티브 컨트롤): DTO 의 {@code @NotNull(startDate)} 를 지우면
     * 아래가 200 으로 통과해 버린다(서비스는 mock 이라 NPE 도 안 난다).
     */
    @Test
    @DisplayName("POST /calendar/event — 시작 일시가 빠지면 400(409 도 500 도 아니다)")
    void createEvent_missingStartDate_returns400() throws Exception {
        String body = """
                {"title":"회의","eventType":"WORK","endDate":"2026-07-03T11:00:00"}
                """;

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verify(calendarEventService, never()).createEvent(any());
    }

    @Test
    @DisplayName("POST /calendar/event — 제목이 비면 400")
    void createEvent_blankTitle_returns400() throws Exception {
        String body = """
                {"title":"  ","eventType":"WORK",
                 "startDate":"2026-07-03T10:00:00","endDate":"2026-07-03T11:00:00"}
                """;

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verify(calendarEventService, never()).createEvent(any());
    }

    /**
     * {@code eventType} 은 <b>안 막는다</b> — 기본값이 있는 값이라 없다고 거절할 일이 아니다.
     * 여기서 400 을 내면 QA #81 을 고치면서 새 400 을 만드는 셈이다. 기본값을 씌우는 자리는
     * 엔티티({@code CalendarEvent.createEvent})이고, 그건 {@code CalendarEventServiceImplTest} 가 지킨다.
     */
    @Test
    @DisplayName("POST /calendar/event — eventType 이 없어도 통과한다(서버가 기본값을 정한다)")
    void createEvent_withoutEventType_passesThrough() throws Exception {
        given(calendarEventService.createEvent(any())).willReturn(sampleInfo());

        String body = """
                {"title":"회의","startDate":"2026-07-03T10:00:00","endDate":"2026-07-03T11:00:00"}
                """;

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        var captor = ArgumentCaptor.forClass(CalendarEventServiceDto.CreateCommand.class);
        verify(calendarEventService).createEvent(captor.capture());
        assertThat(captor.getValue().eventType()).isNull();
    }

    @Test
    @DisplayName("DELETE /calendar/event/{id} — id·로그인 사용자로 삭제 위임")
    void deleteEvent() throws Exception {
        mockMvc.perform(delete("/api/v1/calendar/event/{id}", 10L))
                .andExpect(status().isOk());

        verify(calendarEventService).deleteEvent(eq(10L), eq(1L));
    }

    @Test
    @DisplayName("PUT /calendar/event/{id} — 숫자 아닌 경로변수는 400")
    void updateEvent_nonNumericId_returns400() throws Exception {
        mockMvc.perform(put("/api/v1/calendar/event/{id}", "abc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /calendar/event — 존재하지 않는 시작일(2026-02-30)은 400 (종전엔 500)")
    void createEventRejectsImpossibleStartDate() throws Exception {
        String body = """
                {"title":"회의","eventType":"WORK",
                 "startDate":"2026-02-30T09:00:00","endDate":"2026-07-03T10:00:00","isAllDay":"N"}
                """;

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verify(calendarEventService, never()).createEvent(any());
    }

    @Test
    @DisplayName("POST /calendar/event — 제목 201자는 400 (종전엔 DB 제약에 걸려 500)")
    void createEventRejectsLongTitle() throws Exception {
        String body = """
                {"title":"%s","eventType":"PERSONAL",
                 "startDate":"2026-07-03T09:00:00","endDate":"2026-07-03T10:00:00","isAllDay":"N"}
                """.formatted("가".repeat(201));

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verify(calendarEventService, never()).createEvent(any());
    }

    @Test
    @DisplayName("POST /calendar/event — 제목 200자(경계)는 통과")
    void createEventAcceptsTitleAtLimit() throws Exception {
        given(calendarEventService.createEvent(any())).willReturn(sampleInfo());

        String body = """
                {"title":"%s","eventType":"PERSONAL",
                 "startDate":"2026-07-03T09:00:00","endDate":"2026-07-03T10:00:00","isAllDay":"N"}
                """.formatted("가".repeat(200));

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        verify(calendarEventService).createEvent(any());
    }

    @Test
    @DisplayName("PUT /calendar/event/{id} — 제목 201자는 400")
    void updateEventRejectsLongTitle() throws Exception {
        String body = """
                {"title":"%s","eventType":"PERSONAL"}
                """.formatted("가".repeat(201));

        mockMvc.perform(put("/api/v1/calendar/event/{id}", 10L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verify(calendarEventService, never()).updateEvent(any(Long.class), any(Long.class), any());
    }

    @Test
    @DisplayName("POST /calendar/event — 설명 10,001자는 400 (공통 상한 10,000)")
    void createEventRejectsOversizedDescription() throws Exception {
        String body = "{\"title\":\"회의\",\"eventType\":\"WORK\","
                + "\"startDate\":\"2026-07-03T09:00:00\",\"endDate\":\"2026-07-03T10:00:00\","
                + "\"isAllDay\":\"N\",\"description\":\"" + "가".repeat(10_001) + "\"}";

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verify(calendarEventService, never()).createEvent(any());
    }

    @Test
    @DisplayName("POST /calendar/event — 설명 10,000자(경계)는 통과")
    void createEventAcceptsDescriptionAtLimit() throws Exception {
        given(calendarEventService.createEvent(any())).willReturn(sampleInfo());

        String body = "{\"title\":\"회의\",\"eventType\":\"WORK\","
                + "\"startDate\":\"2026-07-03T09:00:00\",\"endDate\":\"2026-07-03T10:00:00\","
                + "\"isAllDay\":\"N\",\"description\":\"" + "가".repeat(10_000) + "\"}";

        mockMvc.perform(post("/api/v1/calendar/event")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        verify(calendarEventService).createEvent(any());
    }
}
