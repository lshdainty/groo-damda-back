package io.groo.damda.common.exception;

import io.groo.core.controller.ApiResponse;
import io.groo.core.exception.ErrorCodeProvider;
import io.groo.core.util.MessageResolver;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 증권사 유량 제한({@link BrokerRateLimitException})이 컨트롤러까지 올라왔을 때 — <b>응답은 core 와 같게,
 * 로그만 WARN 한 줄로.</b>
 *
 * <h2>왜 따로 받는가</h2>
 * 이 예외는 {@code ExternalServiceException} 이라 그냥 두면 core {@code GlobalExceptionHandler} 가 받아
 * <b>ERROR + 스택</b>으로 찍는다. 그런데 429 는 조절기가 도는 한 "예상된 거절" 이다(시세 단건 · 캔들 단건이 한도에
 * 걸린 것). ERROR 로 두면 진짜 장애(5xx · 인증 실패)가 그 사이에 묻히고, 오류 알림이 유량 때마다 울린다.
 * 클라이언트 L0 은 이미 WARN 으로 남겼으므로 여기서는 어느 요청이 돌려보내졌는지만 한 줄 남긴다.
 *
 * <h2>응답을 바꾸지 않는 이유</h2>
 * 짝 레포(front · app)에 동기화 장치가 없다. 상태코드 · 코드 · 메시지를 core 와 같은 규칙으로 만든다
 * ({@code ApiResponse.error(코드, 메시지)} + 에러코드의 HTTP 상태, 메시지는 i18n 키로 푼다). core 를 고치지 않고
 * 이 한 타입만 가로챈다 — {@code BrokerRateLimitExceptionHandlerTest} 가 두 처리기의 응답이 같음을 잠근다.
 *
 * <h2>순서</h2>
 * Spring 은 {@code @ControllerAdvice} 들을 {@code @Order} 순으로 훑어 <b>처음 맞는 처리기</b>를 쓴다(뒤 advice 에
 * 더 구체적인 처리기가 있어도 앞 advice 가 이긴다). core 의 것은 순서가 없어 가장 뒤다. 그래서 이 advice 를 가장
 * 앞({@link Ordered#HIGHEST_PRECEDENCE})에 두고 이 타입 하나만 받는다 — 다른 예외는 여기 처리기가 없으니 core 로 간다.
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class BrokerRateLimitExceptionHandler {

    private final MessageResolver messageResolver;

    @ExceptionHandler(BrokerRateLimitException.class)
    public ResponseEntity<ApiResponse<Void>> handleBrokerRateLimit(BrokerRateLimitException e) {
        ErrorCodeProvider errorCode = e.getErrorCode();
        log.warn("증권사 유량 제한으로 요청을 돌려보냄: broker={}, 상류거절={}, code={}",
            e.getBroker(), e.isRejectedUpstream(), errorCode.getCode());

        ApiResponse<Void> response = ApiResponse.error(errorCode.getCode(), resolveMessage(e, errorCode));
        return ResponseEntity.status(errorCode.getHttpStatus()).body(response);
    }

    /** core {@code GlobalExceptionHandler.resolveMessage} 와 같은 규칙 — 직접 준 문구가 있으면 그것, 아니면 i18n 키. */
    private String resolveMessage(BrokerRateLimitException e, ErrorCodeProvider errorCode) {
        return e.getMessage() != null && !e.getMessage().equals(errorCode.getMessageKey())
            ? e.getMessage()
            : messageResolver.getMessage(errorCode);
    }
}
