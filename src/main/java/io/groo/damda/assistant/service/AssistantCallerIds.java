package io.groo.damda.assistant.service;

import io.groo.damda.assistant.config.AssistantProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

/**
 * 사람 표({@code X-Damda-Caller}) — 챗봇이 대화 묶기 · 사람별 한도의 열쇠로만 쓰는 <b>변하지 않는 불투명 값</b>
 * (notes/13-contract.md §9).
 *
 * <p>{@code base64url(HMAC-SHA256(사람 표 비밀, "damda-caller:v1:" + 사용자 번호))}, 패딩 없이 43자 — 챗봇의 모양
 * {@code [A-Za-z0-9_-]{16,128}} 안이다. 사용자 번호를 그대로 쓰지 않으므로 챗봇 쪽에 번호가 쌓이지 않고, 비밀을
 * 모르면 번호에서 표를 만들 수도 표에서 번호를 되짚을 수도 없다. 기기 · 세션과 무관하다(같은 사람 = 같은 표).
 *
 * <p>값을 로그에 싣지 않는다.
 */
@Component
@RequiredArgsConstructor
public class AssistantCallerIds {

    private static final String DOMAIN = "damda-caller:v1:";

    private final AssistantProperties properties;

    public String of(Long userRowId) {
        if (userRowId == null) {
            throw new IllegalArgumentException("사용자 번호가 없다");
        }
        String secret = properties.getCallerSecret();
        if (secret == null || secret.length() < AssistantProperties.MIN_SECRET_CHARS) {
            throw new IllegalStateException("사람 표 비밀이 설정되지 않았다");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((DOMAIN + userRowId).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("사람 표를 만들지 못했다");
        }
    }
}
