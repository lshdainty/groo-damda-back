package io.groo.damda.assistant.service.dto;

import java.time.LocalDateTime;
import java.util.List;

/** 대화 이력(13-④-h)의 서비스 쪽 값. 챗봇 대화 id 는 {@link Thread} 에만 있고, 화면으로 가는 값에는 없다. */
public class AssistantHistoryDto {

    /**
     * 이어 묻는 대화 하나 — 중계가 쥐는 값. {@code toString} 은 값을 내지 않는다(챗봇 id 가 로그에 실리지 않게).
     *
     * @param rowId     대화 행 번호(밖으로 내보내지 않는다)
     * @param publicId  화면의 대화 표시
     * @param agentId   챗봇이 만든 대화 id(백엔드만 쥔다)
     */
    public record Thread(Long rowId, String publicId, String agentId) {
        @Override
        public String toString() {
            return "Thread[hidden]";
        }
    }

    /**
     * 저장할 턴 하나 — 질문 글과 판정 뒤의 답 글, 그 턴의 근거 목록(13-④-b — 다시 본 것, 없으면 빈 목록).
     * {@code toString} 은 값을 내지 않는다.
     */
    public record TurnRecord(String question, String answer, String outcome, String agentId, String language,
                             List<ChatSource> sources) {
        public TurnRecord {
            sources = sources == null ? List.of() : List.copyOf(sources);
        }

        @Override
        public String toString() {
            return "TurnRecord[hidden]";
        }
    }

    /** 목록의 줄 하나. */
    public record Summary(String id, String title, int turnCount, LocalDateTime lastTurnAt, boolean closed) {
    }

    /** 턴 하나(읽기). sources 는 언제나 목록이다(옛 턴 · 깨진 값은 빈 목록). */
    public record TurnView(int turnNo, String question, String answer, String outcome, String language,
                           LocalDateTime answeredAt, List<ChatSource> sources) {
    }

    /**
     * 대화 하나(읽기).
     *
     * @param canContinue 이어 물을 수 있어 보인다(닫히지 않음 · 마지막 턴 뒤 30분 안 · 20턴 안). 어림이다 — 챗봇이
     *                    재시작했으면 묻는 순간 닫힘({@code ASSIST_013})이 될 수 있다
     */
    public record Detail(String id, String title, boolean closed, boolean canContinue, LocalDateTime lastTurnAt,
                         List<TurnView> turns) {
    }
}
