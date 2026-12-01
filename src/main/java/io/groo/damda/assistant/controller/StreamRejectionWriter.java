package io.groo.damda.assistant.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * 흘려보내기 문의 시작 전 거절을 묻기({@code /assistant/chat})와 같은 JSON 오류 봉투로 쓴다.
 *
 * <p>웹 · 앱은 흘려보내기에 {@code Accept: text/event-stream} 하나만 보낸다. 그 머리말을 그대로 두면 core 의 예외
 * 처리기({@code GlobalExceptionHandler})가 봉투({@code ApiResponse})를 쓸 형식을 내용 협상에서 못 고르고
 * ({@code HttpMediaTypeNotAcceptableException}) 원래 예외가 컨테이너로 올라간다 → {@code /error} 로 ERROR 디스패치 →
 * 그 디스패치에는 인증이 없어 시큐리티가 401(COMMON_411)을 낸다. 응답의 Content-Type 을 미리 정해 두는 것으로는
 * 막히지 않는다 — DispatcherServlet 이 예외 처리 전에 그것을 지운다.
 *
 * <p>그래서 같은 처리기 사슬(스프링의 {@code handlerExceptionResolver} — core 처리기 포함)을 그대로 부르되, 그 호출에서만
 * 요청의 Accept 를 {@code application/json} 으로 본다. 상태 · 코드 · 문장은 처리기가 정한 그대로이고(새로 싣는 것 없음),
 * 인증 판단은 건드리지 않는다. 처리기가 못 다루면 원래 예외를 그대로 던진다(기존 길).
 */
@Component
public class StreamRejectionWriter {

    private final HandlerExceptionResolver resolver;

    public StreamRejectionWriter(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    /** 응답이 아직 아무것도 쓰지 않았을 때만 부른다. 처리했으면 돌아오고, 못 했으면 {@code rejected} 를 던진다. */
    public void write(HttpServletRequest request, HttpServletResponse response, RuntimeException rejected) {
        if (response.isCommitted()) {
            throw rejected;
        }
        ModelAndView handled = resolver.resolveException(new JsonAcceptRequest(request), response, null, rejected);
        if (handled == null) {
            throw rejected;
        }
    }

    /** Accept 만 {@code application/json} 으로 보이는 요청. 나머지 머리말 · 본문 · 속성은 원래 요청 그대로. */
    static final class JsonAcceptRequest extends HttpServletRequestWrapper {

        JsonAcceptRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getHeader(String name) {
            return HttpHeaders.ACCEPT.equalsIgnoreCase(name) ? MediaType.APPLICATION_JSON_VALUE : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return HttpHeaders.ACCEPT.equalsIgnoreCase(name)
                ? Collections.enumeration(List.of(MediaType.APPLICATION_JSON_VALUE))
                : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            List<String> names = new ArrayList<>(Collections.list(super.getHeaderNames()));
            if (names.stream().noneMatch(HttpHeaders.ACCEPT::equalsIgnoreCase)) {
                names.add(HttpHeaders.ACCEPT);
            }
            return Collections.enumeration(names);
        }
    }
}
