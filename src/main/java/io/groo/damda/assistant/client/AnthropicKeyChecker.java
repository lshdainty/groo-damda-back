package io.groo.damda.assistant.client;

import io.groo.damda.assistant.config.AssistantProperties;
import io.groo.damda.assistant.service.dto.ModelKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * 사용자 키를 넣을 때 한 번 확인한다 — Anthropic 의 모델 목록 조회(GET /v1/models, 사용자 결정 4).
 *
 * <p>주소는 설정의 고정값({@code app.assistant.model-check-url}, env 로 열지 않음) · 리다이렉트를 따라가지 않음 ·
 * 프록시 없음 · 시간 한도. <b>응답 본문은 읽지 않는다</b>(상태 번호만 본다) — 그래서 응답 글이 손님 · 로그로 갈 길이
 * 없다. 키는 머리말 {@code Authorization: Bearer} 로만 보낸다(공식 문서의 예와 같고, 챗봇의 SDK 도 이 자리로 보낸다).
 *
 * <p>요금: 공식 문서(platform.claude.com/docs/en/api/models-list, 2026-11-30 확인)에 이 조회의 요금 언급이 없다.
 * 토큰을 쓰지 않는 조회라 요금이 들 근거는 없지만 "무료"라는 문장도 확인하지 못했다.
 */
@Slf4j
@Component
public class AnthropicKeyChecker {

    /** 결과 — 받아들임 · 거절(401 · 403) · 확인 못 함(그 밖 전부). */
    public enum Verdict { ACCEPTED, REJECTED, UNKNOWN }

    static final String VERSION_HEADER = "anthropic-version";
    static final String VERSION = "2023-06-01";

    private final HttpClient http;
    private final AssistantProperties properties;

    public AnthropicKeyChecker(@Qualifier("assistantModelCheckHttpClient") HttpClient http,
                               AssistantProperties properties) {
        this.http = http;
        this.properties = properties;
    }

    public Verdict check(ModelKey key) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(properties.getModelCheckUrl()))
                .timeout(properties.getModelCheckTimeout())
                .header("Authorization", "Bearer " + key.reveal())
                .header(VERSION_HEADER, VERSION)
                .header("Accept", "application/json")
                .GET()
                .build();
        } catch (IllegalArgumentException e) {
            log.error("모델 목록 주소 설정이 잘못됐다");
            return Verdict.UNKNOWN;
        }
        try {
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            response.body().close(); // 본문은 보지 않는다 — 닫으면 연결도 끊는다
            if (status == 200) {
                return Verdict.ACCEPTED;
            }
            if (status == 401 || status == 403) {
                return Verdict.REJECTED;
            }
            log.warn("키 확인이 다른 상태로 끝났다: status={}", status);
            return Verdict.UNKNOWN;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Verdict.UNKNOWN;
        } catch (IOException e) {
            // 예외 글은 찍지 않는다(주소 · 머리말이 들어 있을 수 있다) — 종류만
            log.warn("키 확인에 닿지 못했다: {}", e.getClass().getSimpleName());
            return Verdict.UNKNOWN;
        }
    }
}
