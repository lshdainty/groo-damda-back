package io.groo.damda.assistant.controller.dto;

import io.groo.damda.assistant.service.dto.AssistantServiceDto;
import io.groo.damda.assistant.service.dto.ChatAnswer;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class AssistantApiDto {

    /** 사람의 챗봇 상태. 키는 등록됐는지와 등록 시각만 — 키의 어떤 부분도 싣지 않는다. */
    public record StatusResponse(
        boolean available,
        boolean enabled,
        LocalDateTime consentAt,
        BigDecimal dailyCostLimit,
        boolean dailyCostCustom,
        BigDecimal dailyCostMax,
        boolean keyRegistered,
        LocalDateTime keyRegisteredAt
    ) {
        public static StatusResponse from(AssistantServiceDto.Status s) {
            return new StatusResponse(s.available(), s.enabled(), s.consentAt(), s.dailyCostLimit(),
                s.dailyCostCustom(), s.dailyCostMax(), s.keyRegistered(), s.keyRegisteredAt());
        }
    }

    /**
     * 설정 바꾸기. 빠진 칸은 그대로 둔다. 처음 켤 때는 {@code consent: true} 가 같이 와야 한다.
     * {@code resetDailyCostLimit: true} 면 고른 상한을 지우고 기본값으로.
     */
    public record SettingsRequest(
        Boolean enabled,
        Boolean consent,
        BigDecimal dailyCostLimit,
        Boolean resetDailyCostLimit
    ) {
        public AssistantServiceDto.SettingsCommand toCommand() {
            return new AssistantServiceDto.SettingsCommand(enabled, consent, dailyCostLimit,
                Boolean.TRUE.equals(resetDailyCostLimit));
        }
    }

    /** 챗봇의 답 — 셋뿐(허용 목록). */
    public record ChatResponse(String answer, String outcome, String conversation) {
        public static ChatResponse from(ChatAnswer a) {
            return new ChatResponse(a.answer(), a.outcome(), a.conversation());
        }
    }
}
