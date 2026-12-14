package io.groo.damda.common.exception;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.groo.core.controller.ApiResponse;
import io.groo.core.controller.GlobalExceptionHandler;
import io.groo.core.util.MessageResolver;
import io.groo.damda.common.config.web.WebConfig;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.security.filter.JwtAuthenticationFilter;
import io.groo.damda.security.resolver.LoginUserArgumentResolver;
import io.groo.damda.support.security.WithLoginUser;
import io.groo.damda.toss.controller.TossApiController;
import io.groo.damda.toss.service.TossQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 증권사 유량 제한 처리기 — <b>응답은 core 와 같고 로그만 WARN 한 줄</b>이다.
 *
 * <ul>
 *   <li>단위: 같은 예외를 core {@link GlobalExceptionHandler} 와 이 처리기에 각각 넣어 상태코드 · 본문이 같다.</li>
 *   <li>슬라이스: 실제 MVC 에 두 advice 가 함께 올라갈 때 이 처리기가 먼저 잡고(순서), core 의 ERROR 줄이 안 남는다.</li>
 * </ul>
 */
@WebMvcTest(controllers = TossApiController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class))
@AutoConfigureMockMvc(addFilters = false)
@Import({WebConfig.class, LoginUserArgumentResolver.class})
@ActiveProfiles("test")
@WithLoginUser(rowId = 1L)
@DisplayName("BrokerRateLimitExceptionHandler — 429 응답은 core 와 같게, 로그는 WARN")
class BrokerRateLimitExceptionHandlerTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired private MockMvc mockMvc;
    @MockitoBean private TossQueryService tossQueryService;
    @MockitoBean private io.groo.damda.securities.service.SecuritiesMarketService marketService;
    @MockitoBean private io.groo.damda.securities.service.SecuritiesAccountService accountService;
    @MockitoBean private MessageResolver messageResolver;

    private ListAppender<ILoggingEvent> ours;
    private ListAppender<ILoggingEvent> core;

    @BeforeEach
    void attach() {
        ours = attach(BrokerRateLimitExceptionHandler.class);
        core = attach(GlobalExceptionHandler.class);
    }

    @AfterEach
    void detach() {
        ((Logger) LoggerFactory.getLogger(BrokerRateLimitExceptionHandler.class)).detachAppender(ours);
        ((Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class)).detachAppender(core);
    }

    private static ListAppender<ILoggingEvent> attach(Class<?> type) {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(type)).addAppender(appender);
        return appender;
    }

    @Test
    @DisplayName("단위 — 상류 429 · 우리가 안 부른 것 모두 core 처리기와 상태코드 · 본문이 같다")
    void sameResponseAsCore() {
        MessageResolver resolver = mock(MessageResolver.class);
        given(resolver.getMessage(DeskErrorCode.SECURITIES_API_ERROR)).willReturn("증권사 응답이 잠시 원활하지 않아요");
        GlobalExceptionHandler coreHandler = new GlobalExceptionHandler(resolver);
        BrokerRateLimitExceptionHandler handler = new BrokerRateLimitExceptionHandler(resolver);

        for (BrokerRateLimitException e : List.of(
                BrokerRateLimitException.rejectedUpstream(SecuritiesBroker.NAMU, new RuntimeException("429")),
                BrokerRateLimitException.selfThrottled(SecuritiesBroker.TOSS))) {
            ResponseEntity<ApiResponse<Void>> expected = coreHandler.handleExternalServiceException(e);
            ResponseEntity<ApiResponse<Void>> actual = handler.handleBrokerRateLimit(e);

            assertThat(actual.getStatusCode()).isEqualTo(expected.getStatusCode());
            assertThat(MAPPER.readTree(MAPPER.writeValueAsString(actual.getBody())))
                .isEqualTo(MAPPER.readTree(MAPPER.writeValueAsString(expected.getBody())));
        }
    }

    @Test
    @DisplayName("MVC — 컨트롤러까지 올라온 유량 제한을 이 처리기가 먼저 잡는다: 502 · SEC_003, WARN 한 줄, core ERROR 없음")
    void interceptsBeforeCoreAndLogsWarnOnly() throws Exception {
        given(marketService.getTrades(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any()))
            .willThrow(BrokerRateLimitException.rejectedUpstream(SecuritiesBroker.TOSS, new RuntimeException("429")));
        given(messageResolver.getMessage(DeskErrorCode.SECURITIES_API_ERROR)).willReturn("잠시 뒤 다시");

        MvcResult res = mockMvc.perform(get("/api/v1/toss/trades").param("symbol", "005930")).andReturn();

        assertThat(ours.list).singleElement().satisfies(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getThrowableProxy()).isNull();   // 스택 없음
            assertThat(e.getFormattedMessage()).contains("TOSS").contains("상류거절=true");
        });
        // core 처리기가 이 요청을 받았다면 남겼을 "ExternalServiceException" ERROR 줄이 없다.
        assertThat(core.list).isEmpty();

        // core 처리기가 같은 예외로 만들었을 응답과 같다(로그를 본 뒤에 만든다 — core 가 ERROR 를 남기므로).
        ResponseEntity<ApiResponse<Void>> coreResponse = new GlobalExceptionHandler(messageResolver)
            .handleExternalServiceException(BrokerRateLimitException.selfThrottled(SecuritiesBroker.TOSS));
        assertThat(res.getResponse().getStatus()).isEqualTo(coreResponse.getStatusCode().value()).isEqualTo(502);
        assertThat(MAPPER.readTree(res.getResponse().getContentAsString()))
            .isEqualTo(MAPPER.readTree(MAPPER.writeValueAsString(coreResponse.getBody())));
    }
}
