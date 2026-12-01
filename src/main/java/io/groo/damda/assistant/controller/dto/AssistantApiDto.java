package io.groo.damda.assistant.controller.dto;

import io.groo.damda.assistant.service.dto.AssistantHistoryDto;
import io.groo.damda.assistant.service.dto.AssistantServiceDto;
import io.groo.damda.assistant.service.dto.ChatAnswer;
import io.groo.damda.assistant.service.dto.ChatSource;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

public class AssistantApiDto {

    /**
     * 사람의 챗봇 상태. 키는 등록됐는지와 등록 시각만 — 키의 어떤 부분도 싣지 않는다.
     *
     * <p><b>금액은 글자다</b>(13-④-0) — JS number 로 내려가면 소수 자리가 흔들리고({@code 0.3} 과 {@code 0.30}), 화면이
     * 고르는 값({@code 0.30})과 견줄 수 없다. 언제나 소수 둘째 자리까지 찍는다({@code "0.30"} · {@code "1.00"}).
     * 시각 둘은 {@code [UTC]} 이고 레포의 {@code [UTC]} 응답 선례 그대로 오프셋 없이 나간다(예: {@code ApiTokenApiDto.createAt}) —
     * 화면은 {@code parseServerUtc}(웹 {@code shared/lib/date.ts} · 앱 {@code core/format/date.dart})로 UTC 로 읽는다.
     */
    public record StatusResponse(
        boolean available,
        boolean enabled,
        @Schema(description = "처음 켤 때 안내에 동의한 시각 [UTC] — 오프셋 없이 나간다", example = "2026-11-30T01:05:00")
        LocalDateTime consentAt,
        @Schema(description = "동의가 없거나 낮은 판이다 — 묻기 전에 알림 한 장에 동의해야 한다(PUT settings 에 consent: true)")
        boolean consentRequired,
        @Schema(type = "string", format = "decimal", description = "하루 요금 상한(달러) — 소수 둘째 자리까지 글자로", example = "0.30")
        String dailyCostLimit,
        boolean dailyCostCustom,
        @Schema(type = "string", format = "decimal", description = "고를 수 있는 위 끝(달러) — 글자로", example = "1.00")
        String dailyCostMax,
        boolean keyRegistered,
        @Schema(description = "키를 넣은(바꾼) 시각 [UTC] — 오프셋 없이 나간다", example = "2026-11-30T01:05:00")
        LocalDateTime keyRegisteredAt
    ) {
        public static StatusResponse from(AssistantServiceDto.Status s) {
            return new StatusResponse(s.available(), s.enabled(), s.consentAt(), s.consentRequired(), dollars(s.dailyCostLimit()),
                s.dailyCostCustom(), dollars(s.dailyCostMax()), s.keyRegistered(), s.keyRegisteredAt());
        }

        /** 달러 금액 → 소수 둘째 자리 글자. 상한은 서버가 둘째 자리까지만 받으므로 반올림이 일어나지 않는다. */
        static String dollars(BigDecimal value) {
            return value == null ? null : value.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
        }
    }

    /**
     * 설정 바꾸기. 빠진 칸은 그대로 둔다. 처음 켤 때는 {@code consent: true} 가 같이 와야 한다.
     * {@code resetDailyCostLimit: true} 면 고른 상한을 지우고 기본값으로.
     *
     * <p>{@code dailyCostLimit} 은 글자({@code "0.25"})로 보낸다(13-④-0). 숫자({@code 0.25})도 계속 받는다 — 레포의 소수 입력
     * 선례({@code HoldingRequest.quantity} 처럼 {@code BigDecimal} 칸 하나가 둘 다 읽는다)와 같다. 범위 · 자릿수는 서비스가 본다.
     */
    public record SettingsRequest(
        Boolean enabled,
        Boolean consent,
        @Schema(type = "string", format = "decimal", description = "하루 요금 상한(달러) — 글자 권장, 숫자도 받는다", example = "0.25")
        BigDecimal dailyCostLimit,
        Boolean resetDailyCostLimit
    ) {
        public AssistantServiceDto.SettingsCommand toCommand() {
            return new AssistantServiceDto.SettingsCommand(enabled, consent, dailyCostLimit,
                Boolean.TRUE.equals(resetDailyCostLimit));
        }
    }

    /**
     * 대화 목록의 줄 하나(13-④-h). {@code id} 는 백엔드의 대화 표시(24글자) — 묻기 본문의 {@code conversation} 에 그대로 쓴다.
     * 시각은 [UTC](오프셋 없이 — 화면은 parseServerUtc).
     */
    public record ConversationSummaryResponse(
        @Schema(description = "대화 표시(불투명 24글자)", example = "Q2xhdWRlQ29kZTEyMzQ1Njc4")
        String id,
        @Schema(description = "제목 — 첫 질문의 앞 40글자(잘렸으면 끝에 …)")
        String title,
        int turnCount,
        @Schema(description = "마지막 턴 시각 [UTC]")
        LocalDateTime lastTurnAt,
        @Schema(description = "닫힌 대화 — 보기 · 지우기만 된다(이어 물으면 ASSIST_013)")
        boolean closed
    ) {
        public static ConversationSummaryResponse from(AssistantHistoryDto.Summary s) {
            return new ConversationSummaryResponse(s.id(), s.title(), s.turnCount(), s.lastTurnAt(), s.closed());
        }
    }

    /** 대화 하나 — 턴들은 순서대로. 질문 글 · 판정 뒤의 답 글 · outcome · 답한 언어 · 시각 [UTC]. */
    public record ConversationResponse(
        String id,
        String title,
        boolean closed,
        @Schema(description = "이어 물을 수 있어 보인다(닫히지 않음 · 마지막 턴 뒤 30분 안 · 20턴 안). 어림 — 묻는 순간 ASSIST_013 일 수 있다")
        boolean canContinue,
        LocalDateTime lastTurnAt,
        List<TurnResponse> turns
    ) {
        public static ConversationResponse from(AssistantHistoryDto.Detail d) {
            return new ConversationResponse(d.id(), d.title(), d.closed(), d.canContinue(), d.lastTurnAt(),
                d.turns().stream().map(TurnResponse::from).toList());
        }
    }

    public record TurnResponse(int turnNo, String question, String answer, String outcome,
                               @Schema(description = "답한 언어(ko · en)") String language,
                               LocalDateTime answeredAt,
                               @Schema(description = "그 턴의 근거 목록(13-④-b) — 언제나 배열, 이 칸이 생기기 전의 턴은 []")
                               List<SourceResponse> sources) {
        public static TurnResponse from(AssistantHistoryDto.TurnView t) {
            return new TurnResponse(t.turnNo(), t.question(), t.answer(), t.outcome(), t.language(), t.answeredAt(),
                SourceResponse.listOf(t.sources()));
        }
    }

    /** 근거 한 줄(13-④-b) — 답 글의 {@code [n]} 이 가리키는 조각의 번호 · 제목 · 출처 이름. 칸은 셋뿐이다. */
    public record SourceResponse(
        @Schema(description = "답 글의 번호 [n] (1 ~ 99)", example = "1")
        int n,
        @Schema(description = "그 조각의 제목(1 ~ 80자)", example = "예산 정하기")
        String title,
        @Schema(description = "그 조각의 출처 이름(0 ~ 40자)", example = "담다 사용 안내")
        String from
    ) {
        static List<SourceResponse> listOf(List<ChatSource> sources) {
            return sources == null ? List.of()
                : sources.stream().map(s -> new SourceResponse(s.n(), s.title(), s.from())).toList();
        }
    }

    /**
     * 챗봇의 답 — 넷뿐(허용 목록). conversation 은 백엔드의 대화 표시다(챗봇의 id 가 아니다). sources 는 근거 목록
     * (13-④-b — 언제나 배열, 백엔드가 모양을 다시 본 것).
     */
    public record ChatResponse(String answer, String outcome, String conversation, List<SourceResponse> sources) {
        public static ChatResponse from(ChatAnswer a) {
            return new ChatResponse(a.answer(), a.outcome(), a.conversation(), SourceResponse.listOf(a.sources()));
        }
    }
}
