package io.groo.damda.assistant.service.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class AssistantServiceDto {

    /**
     * 사람의 챗봇 상태. 키는 <b>등록됐는지와 등록 시각만</b> — 키의 어떤 부분(끝 몇 자리 · 암호문 · 확인 여부)도 싣지 않는다.
     *
     * @param available       기능이 켜져 있고 이 사람에게 열려 있다(꺼져 있으면 화면이 메뉴를 숨긴다)
     * @param enabled         사람의 스위치(동의가 있어야 켜진다)
     * @param consentAt       [UTC] 동의한 시각(다시 동의하면 그 시각)
     * @param consentRequired 동의가 없거나 낮은 판이다 — 묻기 전에 알림 한 장에 동의해야 한다(H9)
     * @param dailyCostLimit  지금 쓰는 하루 상한(달러) — 고르지 않았으면 기본값
     * @param dailyCostCustom 사람이 고른 상한인가
     * @param dailyCostMax    고를 수 있는 위 끝(달러)
     * @param keyRegistered   키가 있다
     * @param keyRegisteredAt [UTC] 키를 넣은 시각
     */
    public record Status(
        boolean available,
        boolean enabled,
        LocalDateTime consentAt,
        boolean consentRequired,
        BigDecimal dailyCostLimit,
        boolean dailyCostCustom,
        BigDecimal dailyCostMax,
        boolean keyRegistered,
        LocalDateTime keyRegisteredAt
    ) {
    }

    /**
     * 설정 바꾸기. 칸이 null 이면 그 칸은 그대로 둔다.
     *
     * @param enabled             켜기 · 끄기
     * @param consent             켤 때의 동의(처음 켤 때 true 여야 켜진다)
     * @param dailyCostLimit      하루 상한(달러). {@code resetDailyCostLimit} 이면 무시하고 기본값으로 되돌린다
     * @param resetDailyCostLimit 사람이 고른 상한을 지우고 기본값으로
     */
    public record SettingsCommand(
        Boolean enabled,
        Boolean consent,
        BigDecimal dailyCostLimit,
        boolean resetDailyCostLimit
    ) {
    }

    /** 중계에 쓸 사람의 값 — 키는 풀어 둔 것(toString 이 값을 내지 않는 {@link ModelKey}). */
    public record RelayGrant(ModelKey key, BigDecimal dailyCostLimit) {
    }
}
