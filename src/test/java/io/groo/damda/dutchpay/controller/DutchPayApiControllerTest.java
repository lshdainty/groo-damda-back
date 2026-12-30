package io.groo.damda.dutchpay.controller;

import io.groo.core.util.MessageResolver;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.dutchpay.service.DutchPayService;
import io.groo.damda.dutchpay.service.dto.DutchPayServiceDto;
import io.groo.damda.dutchpay.type.SplitMethod;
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

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DutchPay API 슬라이스 테스트 — 매핑·바디 역직렬화(참가자 목록)·로그인 사용자 위임 검증.
 */
@WebMvcTest(controllers = DutchPayApiController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
class DutchPayApiControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private DutchPayService dutchPayService;
    @MockitoBean private MessageResolver messageResolver;

    private DutchPayServiceDto.DutchPayInfo sampleDutchPay() {
        DutchPayServiceDto.ParticipantInfo participant =
                new DutchPayServiceDto.ParticipantInfo(200L, 2L, "홍길동", 10000L, true, false, null);
        return new DutchPayServiceDto.DutchPayInfo(
                100L, 1L, 50L, "저녁 정산", "회식", 30000L, "KRW",
                SplitMethod.EQUAL, LocalDate.of(2026, 7, 3), false,
                List.of(participant), null, null);
    }

    @Test
    @DisplayName("POST /dutch-pay — 로그인 사용자·바디(참가자 포함)로 생성 위임")
    void createDutchPay() throws Exception {
        given(dutchPayService.createDutchPay(any())).willReturn(sampleDutchPay());

        String body = """
                {"sourceExpenseRowId":50,"title":"저녁 정산","description":"회식",
                 "totalAmount":30000,"currency":"KRW","splitMethod":"EQUAL","dutchPayDate":"2026-07-03",
                 "participants":[{"userRowId":2,"participantName":"홍길동","amount":10000},
                                 {"userRowId":null,"participantName":"익명","amount":20000}]}
                """;

        mockMvc.perform(post("/api/v1/dutch-pay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rowId").value(100))
                .andExpect(jsonPath("$.data.participants[0].participantName").value("홍길동"))
                // 키 이름을 못 박는다 — Jackson 이 record 의 isPayer 를 payer 로 줄이면
                // 웹·앱이 결제자를 못 읽고 조용히 전원 참여자로 그린다
                .andExpect(jsonPath("$.data.participants[0].isPayer").value(true))
                .andExpect(jsonPath("$.data.participants[0].isPaid").value(false));

        var captor = ArgumentCaptor.forClass(DutchPayServiceDto.CreateCommand.class);
        verify(dutchPayService).createDutchPay(captor.capture());
        assertThat(captor.getValue().userRowId()).isEqualTo(1L);
        assertThat(captor.getValue().sourceExpenseRowId()).isEqualTo(50L);
        assertThat(captor.getValue().title()).isEqualTo("저녁 정산");
        assertThat(captor.getValue().splitMethod()).isEqualTo(SplitMethod.EQUAL);
        assertThat(captor.getValue().participants()).hasSize(2);
        assertThat(captor.getValue().participants().get(0).participantName()).isEqualTo("홍길동");
        assertThat(captor.getValue().participants().get(1).amount()).isEqualTo(20000L);
    }

    /**
     * 종전엔 200 이었다 — 참가자가 없는 정산 행이 남고, 1/N 을 계산할 사람이 없어 목록이 0원으로
     * 보였다(QA 2026-09-07 #86). 이 테스트는 그 동작을 <b>계약으로 박아 두고 있었다.</b>
     * 지금은 만들기 자체를 막으므로 기대를 뒤집는다.
     *
     * <p>수정({@code PUT})은 그대로 둔다 — 거기서 {@code participants} 를 안 보내는 것은
     * "참가자는 안 건드린다" 는 뜻이라 뜻이 다르다({@code updateWithoutParticipantsPassesNull} 이 지킨다).
     */
    @Test
    @DisplayName("POST /dutch-pay — participants 를 빼면 400 (종전 200: 나눌 사람 없는 정산)")
    void createDutchPay_nullParticipants() throws Exception {
        String body = """
                {"title":"정산","totalAmount":1000,"currency":"KRW","splitMethod":"EQUAL"}
                """;

        mockMvc.perform(post("/api/v1/dutch-pay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        // 저장까지 가지 않는다 — 조회·저장 전에 끊는 것이 이 항목의 요구다.
        verify(dutchPayService, never()).createDutchPay(any());
    }

    @Test
    @DisplayName("GET /dutch-pays — 로그인 사용자로 목록 조회")
    void getDutchPays() throws Exception {
        given(dutchPayService.getDutchPays(1L)).willReturn(List.of(sampleDutchPay()));

        mockMvc.perform(get("/api/v1/dutch-pays"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dutchPays[0].rowId").value(100));

        verify(dutchPayService).getDutchPays(1L);
    }

    @Test
    @DisplayName("GET /dutch-pay/{id} — path·로그인 사용자로 단건 조회")
    void getDutchPay() throws Exception {
        given(dutchPayService.getDutchPay(100L, 1L)).willReturn(sampleDutchPay());

        mockMvc.perform(get("/api/v1/dutch-pay/{id}", 100L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rowId").value(100))
                .andExpect(jsonPath("$.data.splitMethod").value("EQUAL"));

        verify(dutchPayService).getDutchPay(100L, 1L);
    }

    @Test
    @DisplayName("PUT /dutch-pay/{id} — path·로그인 사용자·바디로 수정 위임")
    void updateDutchPay() throws Exception {
        given(dutchPayService.updateDutchPay(eq(100L), eq(1L), any())).willReturn(sampleDutchPay());

        String body = """
                {"title":"수정 정산","description":"수정","totalAmount":40000,"currency":"USD",
                 "splitMethod":"CUSTOM","dutchPayDate":"2026-08-01",
                 "participants":[{"userRowId":3,"participantName":"김철수","amount":40000}]}
                """;

        mockMvc.perform(put("/api/v1/dutch-pay/{id}", 100L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        var captor = ArgumentCaptor.forClass(DutchPayServiceDto.UpdateCommand.class);
        verify(dutchPayService).updateDutchPay(eq(100L), eq(1L), captor.capture());
        assertThat(captor.getValue().title()).isEqualTo("수정 정산");
        assertThat(captor.getValue().currency()).isEqualTo("USD");
        assertThat(captor.getValue().splitMethod()).isEqualTo(SplitMethod.CUSTOM);
        assertThat(captor.getValue().participants()).hasSize(1);
        assertThat(captor.getValue().participants().get(0).participantName()).isEqualTo("김철수");
    }

    /**
     * participants 를 <b>안 보낸</b> PUT 과 <b>빈 배열</b>을 보낸 PUT 은 서로 다른 요청이다.
     *
     * <p>종전엔 컨트롤러가 {@code null} 을 {@code List.of()} 로 바꿔 넘겨 서비스가 "빈 목록으로
     * 맞춰라" 로 읽었다 — 제목이나 금액 한 줄만 담아 보낸 요청이 <b>활성 참가자를 전원 삭제</b>했고,
     * 그 행에 붙어 있던 금액·정산 완료 표시가 같이 사라졌다.
     *
     * <p>되돌려 보는 법(네거티브 컨트롤): 컨트롤러의 {@code : null} 을 {@code : List.of()} 로
     * 되돌리면 이 테스트가 곧바로 깨진다.
     */
    @Test
    @DisplayName("PUT /dutch-pay/{id} — participants 를 안 보내면 null 로 넘긴다(전원 삭제가 아니다)")
    void updateWithoutParticipantsPassesNull() throws Exception {
        given(dutchPayService.updateDutchPay(eq(100L), eq(1L), any())).willReturn(sampleDutchPay());

        String body = """
                {"title":"수정 정산","totalAmount":40000,"splitMethod":"CUSTOM","dutchPayDate":"2026-08-01"}
                """;

        mockMvc.perform(put("/api/v1/dutch-pay/{id}", 100L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        var captor = ArgumentCaptor.forClass(DutchPayServiceDto.UpdateCommand.class);
        verify(dutchPayService).updateDutchPay(eq(100L), eq(1L), captor.capture());
        assertThat(captor.getValue().participants()).isNull();
    }

    /**
     * 반대로 <b>빈 배열</b>은 "전원 지워라" 라는 뜻이고, 그건 결제자까지 0명으로 만든다 —
     * 이제 400 이다(사용자 결정, QA 2026-09-07 #80). 종전엔 이 테스트가 <b>200 을 계약으로
     * 박아 두고 있었다.</b>
     *
     * <p>키를 <b>안 보낸</b> PUT 은 그대로 200 이다({@link #updateWithoutParticipantsPassesNull}) —
     * 그 둘은 여전히 서로 다른 요청이고, 이 항목이 막는 것은 "비워라" 쪽뿐이다.
     *
     * <p>되돌려 보는 법(네거티브 컨트롤): {@code UpdateRequest.participants} 의
     * {@code @Size(min = 1)} 을 지우면 이 테스트가 곧바로 깨진다.
     */
    @Test
    @DisplayName("PUT /dutch-pay/{id} — participants 빈 배열은 400 (종전 200: 참가자·결제자 전원 삭제)")
    void updateWithEmptyParticipantsIsRejected() throws Exception {
        String body = """
                {"title":"수정 정산","totalAmount":40000,"splitMethod":"CUSTOM",
                 "dutchPayDate":"2026-08-01","participants":[]}
                """;

        mockMvc.perform(put("/api/v1/dutch-pay/{id}", 100L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        // 지우기 전에 끊는다 — 서비스까지 가면 이미 늦다.
        verify(dutchPayService, never()).updateDutchPay(eq(100L), eq(1L), any());
    }

    /**
     * {@code isPayer} 는 <b>키가 왔는지</b>가 뜻을 가진다 — 서비스가 그것으로 구버전 앱과
     * "결제자를 안 고른 새 클라이언트" 를 가른다(#80). 그 구분이 성립하려면 역직렬화가
     * 세 가지를 서로 다르게 넘겨야 한다: 키 없음 → {@code null}, {@code false} → {@code FALSE}.
     *
     * <p>되돌려 보는 법(네거티브 컨트롤): {@code ParticipantRequest.isPayer} 를 {@code boolean}
     * 으로 바꾸면 키 없음이 {@code false} 로 뭉개져 첫 단언이 깨진다. 그러면 서버는 구버전 앱의
     * 요청까지 "결제자를 안 골랐다" 로 읽어 400 을 주게 된다.
     */
    @Test
    @DisplayName("POST /dutch-pay — isPayer 는 '키 없음(null)' 과 'false' 를 구분해 넘긴다")
    void createKeepsAbsentAndFalseIsPayerApart() throws Exception {
        given(dutchPayService.createDutchPay(any())).willReturn(sampleDutchPay());

        String body = """
                {"title":"정산","totalAmount":30000,"splitMethod":"EQUAL","dutchPayDate":"2026-07-03",
                 "participants":[{"participantName":"키없음","amount":10000},
                                 {"participantName":"명시false","amount":10000,"isPayer":false},
                                 {"participantName":"결제자","amount":10000,"isPayer":true}]}
                """;

        mockMvc.perform(post("/api/v1/dutch-pay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        var captor = ArgumentCaptor.forClass(DutchPayServiceDto.CreateCommand.class);
        verify(dutchPayService).createDutchPay(captor.capture());
        assertThat(captor.getValue().participants())
                .extracting(DutchPayServiceDto.ParticipantCommand::isPayer)
                .containsExactly(null, false, true);
    }

    @Test
    @DisplayName("DELETE /dutch-pay/{id} — id·로그인 사용자로 삭제 위임")
    void deleteDutchPay() throws Exception {
        mockMvc.perform(delete("/api/v1/dutch-pay/{id}", 100L))
                .andExpect(status().isOk());

        verify(dutchPayService).deleteDutchPay(100L, 1L);
    }

    @Test
    @DisplayName("PATCH /dutch-pay/{id}/participant/{participantId}/paid — 참가자 정산 처리 위임")
    void markParticipantPaid() throws Exception {
        given(dutchPayService.markParticipantPaid(100L, 1L, 200L)).willReturn(sampleDutchPay());

        mockMvc.perform(patch("/api/v1/dutch-pay/{id}/participant/{participantId}/paid", 100L, 200L))
                .andExpect(status().isOk());

        verify(dutchPayService).markParticipantPaid(100L, 1L, 200L);
    }

    @Test
    @DisplayName("PATCH /dutch-pay/{id}/settle — 전체 정산 위임")
    void settleAll() throws Exception {
        given(dutchPayService.settleAll(100L, 1L)).willReturn(sampleDutchPay());

        mockMvc.perform(patch("/api/v1/dutch-pay/{id}/settle", 100L))
                .andExpect(status().isOk());

        verify(dutchPayService).settleAll(100L, 1L);
    }

    @Test
    @DisplayName("PATCH /dutch-pays/total — 로그인 사용자·거래·새 총액으로 위임, 음수도 받는다")
    void retotalBySourceExpense() throws Exception {
        given(dutchPayService.retotalBySourceExpense(any())).willReturn(List.of(sampleDutchPay()));

        mockMvc.perform(patch("/api/v1/dutch-pays/total")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceExpenseRowId\":50,\"totalAmount\":-1000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dutchPays[0].rowId").value(100));

        ArgumentCaptor<DutchPayServiceDto.RetotalCommand> captor =
                ArgumentCaptor.forClass(DutchPayServiceDto.RetotalCommand.class);
        verify(dutchPayService).retotalBySourceExpense(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new DutchPayServiceDto.RetotalCommand(1L, 50L, -1000L));
    }

    @Test
    @DisplayName("PATCH /dutch-pays/total — 거래 없이 오면 400")
    void retotalNeedsExpense() throws Exception {
        mockMvc.perform(patch("/api/v1/dutch-pays/total")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"totalAmount\":1000}"))
                .andExpect(status().isBadRequest());
        verify(dutchPayService, never()).retotalBySourceExpense(any());
    }
}
