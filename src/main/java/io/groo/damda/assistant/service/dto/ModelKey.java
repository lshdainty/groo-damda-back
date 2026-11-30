package io.groo.damda.assistant.service.dto;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 사용자의 Anthropic 키(평문)를 쥐는 값. <b>{@link #toString()} 은 값을 내지 않는다</b> — 로그 · 예외 문장 ·
 * 디버거 표시 · 레코드 자동 toString 어디에 끼어도 키가 찍히지 않게. 값은 {@link #reveal()} 로만 꺼낸다.
 *
 * <p>모양은 챗봇의 {@code MODEL_KEY}({@code [A-Za-z0-9_-]{16,256}}) 안이어야 한다(그 밖이면 챗봇이 {@code bad_caller}).
 * 거기에 Anthropic 키의 앞머리 {@code sk-ant-} 를 더 요구한다 — 다른 서비스의 비밀을 잘못 붙여 넣었을 때 그것을
 * Anthropic 으로 보내지 않게.
 */
public final class ModelKey {

    /** 챗봇의 머리말 모양과 같다(notes/13-contract.md §2) + Anthropic 키 앞머리. */
    public static final Pattern SHAPE = Pattern.compile("sk-ant-[A-Za-z0-9_-]{9,249}");

    private final String value;

    private ModelKey(String value) {
        this.value = value;
    }

    /** 모양이 맞으면 키, 아니면 null. 앞뒤 공백은 지운다(붙여 넣기에서 흔하다). */
    public static ModelKey parse(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return SHAPE.matcher(trimmed).matches() ? new ModelKey(trimmed) : null;
    }

    public String reveal() {
        return value;
    }

    @Override
    public String toString() {
        return "ModelKey[hidden]";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ModelKey other && Objects.equals(value, other.value);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(value);
    }
}
