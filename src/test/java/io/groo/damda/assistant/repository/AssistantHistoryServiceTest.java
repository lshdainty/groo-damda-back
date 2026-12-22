package io.groo.damda.assistant.repository;

import io.groo.core.exception.BusinessException;
import io.groo.damda.assistant.domain.UserAssistantConversation;
import io.groo.damda.assistant.domain.UserAssistantTurn;
import io.groo.damda.assistant.service.AssistantHistoryService;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.Detail;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.PastTurn;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.Summary;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.Thread;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.TurnView;
import io.groo.damda.assistant.service.dto.AssistantHistoryDto.TurnRecord;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.common.exception.DeskErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 대화 이력(13-④-h) — 진짜 JPA(H2)로: 사람 둘 · 같은 응답 · 제목 · 상한 · 닫힘 · 지우기 · 90일 · 해지 · 쿼리 수. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class})
@ActiveProfiles("test")
class AssistantHistoryServiceTest {

    static final Long ALICE = 101L;
    static final Long BOB = 202L;
    static final String AGENT_A = "a".repeat(32);
    static final String AGENT_B = "b".repeat(32);

    @Autowired UserAssistantConversationRepository conversations;
    @Autowired UserAssistantTurnRepository turns;
    @Autowired EntityManager em;
    @Autowired EntityManagerFactory emf;

    /** 갈아 끼우는 시계 — 지금은 2026-11-30 01:00 UTC. */
    static final class MovingClock extends Clock {
        Instant now = Instant.parse("2026-11-30T01:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    MovingClock clock;
    AssistantHistoryService sut;

    @BeforeEach
    void setUp() {
        clock = new MovingClock();
        sut = new AssistantHistoryService(conversations, turns, clock, new ObjectMapper());
        // 같은 H2 를 쓰는 다른 검사(끝에서 끝)가 남긴 행을 이 검사의 트랜잭션 안에서만 비운다(끝나면 되돌아간다)
        turns.deleteAllInBatch();
        conversations.deleteAllInBatch();
    }

    private TurnRecord turn(String question, String agentId) {
        return new TurnRecord(question, "답MARK " + question, "answered", agentId, "ko", List.of());
    }

    /** 새 대화 하나를 첫 턴과 함께. 대화 표시를 돌려준다. */
    private String open(Long user, String question, String agentId) {
        String id = sut.newPublicId();
        assertThat(sut.record(user, null, id, turn(question, agentId))).isEqualTo("kept");
        em.flush();
        em.clear();
        return id;
    }

    @Test
    @DisplayName("대화 표시는 24글자 무작위 · 챗봇 id 와 모양이 다르다 · 첫 턴이 행과 제목을 만든다")
    void firstTurnOpensTheConversation() {
        String id = open(ALICE, "  지난달\n식비   얼마 썼어?  ", AGENT_A);

        assertThat(AssistantHistoryService.PUBLIC_ID_SHAPE.matcher(id).matches()).isTrue();
        assertThat(id).hasSize(24).isNotEqualTo(AGENT_A);
        Detail detail = sut.read(ALICE, id);
        assertThat(detail.title()).isEqualTo("지난달 식비 얼마 썼어?");
        assertThat(detail.turns()).hasSize(1);
        assertThat(detail.turns().get(0).question()).isEqualTo("  지난달\n식비   얼마 썼어?  ");
        assertThat(detail.turns().get(0).outcome()).isEqualTo("answered");
        assertThat(detail.canContinue()).isTrue();
        assertThat(detail.toString()).doesNotContain(AGENT_A);
    }

    @Test
    @DisplayName("제목은 글자(코드포인트) 40개에서 자르고 … — 그림 글자 반쪽을 남기지 않는다")
    void titleCutsAtCodePoints() {
        String long50 = "가".repeat(39) + "😀" + "나".repeat(10);
        String title = UserAssistantConversation.titleOf(long50);
        assertThat(title).isEqualTo("가".repeat(39) + "😀" + "…");
        assertThat(UserAssistantConversation.titleOf("짧은 질문")).isEqualTo("짧은 질문");
        assertThat(UserAssistantConversation.titleOf("\t\n")).isEmpty();
    }

    @Test
    @DisplayName("사람 둘의 이력이 섞이지 않는다 — 남의 표시 = 없는 표시 = 같은 응답")
    void twoPeopleDoNotMix() {
        String alice = open(ALICE, "앨리스 질문", AGENT_A);
        String bob = open(BOB, "밥 질문", AGENT_B);

        assertThat(sut.list(ALICE, PageRequest.of(0, 20)).getContent()).extracting(Summary::id).containsExactly(alice);
        assertThat(sut.list(BOB, PageRequest.of(0, 20)).getContent()).extracting(Summary::id).containsExactly(bob);

        for (String other : new String[]{bob, "x".repeat(24), "../../etc", null, AGENT_B}) {
            assertThatThrownBy(() -> sut.read(ALICE, other)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                    .isEqualTo(DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION));
        }
        assertThatThrownBy(() -> sut.resolve(ALICE, bob))
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION));
        assertThatThrownBy(() -> sut.resolve(ALICE, "x".repeat(24)))
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION));
        assertThatThrownBy(() -> sut.resolve(ALICE, AGENT_A))
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.ASSISTANT_BAD_CONVERSATION));

        // 남의 것을 지워도 아무 일 없다 · 남의 대화에 턴을 적지 않는다
        assertThat(sut.delete(ALICE, bob)).isNull();
        Thread bobs = sut.resolve(BOB, bob);
        assertThat(sut.record(ALICE, bobs, bob, turn("끼어들기", AGENT_B))).isEqualTo("gone");
        em.flush();
        em.clear();
        assertThat(sut.read(BOB, bob).turns()).hasSize(1);
    }

    @Test
    @DisplayName("이어 묻기 — 턴 번호 · 마지막 시각 · 목록은 최근 순")
    void continuingAppendsAndSortsNewestFirst() {
        String first = open(ALICE, "첫 대화", AGENT_A);
        clock.now = clock.now.plusSeconds(60);
        String second = open(ALICE, "둘째 대화", AGENT_B);
        clock.now = clock.now.plusSeconds(60);
        Thread thread = sut.resolve(ALICE, first);
        assertThat(thread.agentId()).isEqualTo(AGENT_A);
        assertThat(thread.toString()).doesNotContain(AGENT_A, first);
        sut.record(ALICE, thread, first, turn("이어서", AGENT_A));
        em.flush();
        em.clear();

        Page<Summary> page = sut.list(ALICE, PageRequest.of(0, 20));
        assertThat(page.getContent()).extracting(Summary::id).containsExactly(first, second);
        assertThat(page.getContent().get(0).turnCount()).isEqualTo(2);
        assertThat(sut.read(ALICE, first).turns()).extracting(t -> t.turnNo()).containsExactly(1, 2);
    }

    @Test
    @DisplayName("답 글이 상한을 넘으면 저장하지 않는다(자르지 않는다) · 20턴이면 닫힘(이어 묻기 ASSIST_013 · closed · !canContinue)")
    void limits() {
        String big = "가".repeat(AssistantHistoryService.ANSWER_MAX_BYTES / 3 + 1);
        assertThat(sut.record(ALICE, null, sut.newPublicId(),
            new TurnRecord("q", big, "answered", AGENT_A, "ko", List.of()))).isEqualTo("answer_too_large");
        assertThat(conversations.count()).isZero();

        String id = open(ALICE, "q", AGENT_A);
        for (int i = 2; i <= AssistantHistoryService.AGENT_TURNS; i++) {
            assertThat(sut.read(ALICE, id).canContinue()).isTrue();
            assertThat(sut.record(ALICE, sut.resolve(ALICE, id), id, turn("q" + i, AGENT_A))).isEqualTo("kept");
        }
        em.flush();
        em.clear();
        assertThatThrownBy(() -> sut.resolve(ALICE, id))
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.ASSISTANT_CONVERSATION_CLOSED));
        assertThat(sut.read(ALICE, id).canContinue()).isFalse();
        assertThat(sut.read(ALICE, id).closed()).isTrue();
        assertThat(sut.list(ALICE, PageRequest.of(0, 20)).getContent().get(0).closed()).isTrue();
    }

    @Test
    @DisplayName("세 갈래 — 30분 안이면 챗봇 id 그대로 · 30분 지나면 null · 챗봇 id 가 없으면 null(다시 심는 길) · 닫힘은 20턴뿐")
    void resolveBranches() {
        String id = open(ALICE, "q", AGENT_A);
        clock.now = clock.now.plus(Duration.ofMinutes(29));
        assertThat(sut.resolve(ALICE, id).agentId()).isEqualTo(AGENT_A);

        clock.now = clock.now.plus(Duration.ofMinutes(2)); // 마지막 턴 뒤 31분
        Thread stale = sut.resolve(ALICE, id);
        assertThat(stale.agentId()).isNull();
        assertThat(stale.publicId()).isEqualTo(id);
        assertThat(sut.read(ALICE, id).canContinue()).isTrue();
        assertThat(sut.read(ALICE, id).closed()).isFalse();

        String noAgent = open(ALICE, "q", null);
        assertThat(sut.resolve(ALICE, noAgent).agentId()).isNull();
    }

    @Test
    @DisplayName("다시 심은 턴 — 새 챗봇 id 로 갈아 끼우고 턴 번호 · 턴 수 · 대화 표시는 이어진다")
    void reseededTurnSwapsTheAgentId() {
        String id = open(ALICE, "q1", AGENT_A);
        clock.now = clock.now.plus(Duration.ofHours(2));
        Thread stale = sut.resolve(ALICE, id);
        assertThat(sut.record(ALICE, stale, id, turn("q2", AGENT_B))).isEqualTo("kept");
        em.flush();
        em.clear();

        Thread now = sut.resolve(ALICE, id);
        assertThat(now.agentId()).isEqualTo(AGENT_B);
        assertThat(now.rowId()).isEqualTo(stale.rowId());
        Detail detail = sut.read(ALICE, id);
        assertThat(detail.id()).isEqualTo(id);
        assertThat(detail.turns()).extracting(TurnView::turnNo).containsExactly(1, 2);
        assertThat(sut.list(ALICE, PageRequest.of(0, 20)).getContent().get(0).turnCount()).isEqualTo(2);
        // 지우면 새 챗봇 id 의 기억을 지운다
        assertThat(sut.delete(ALICE, id)).isEqualTo(AGENT_B);
    }

    @Test
    @DisplayName("옛 is_closed = Y 행(30분 · 재배포로 닫힌 것)도 20턴 안이면 다시 이어진다 — 그 칸은 읽지도 쓰지도 않는다")
    void legacyClosedRowsReopen() {
        String id = open(ALICE, "q", AGENT_A);
        em.createNativeQuery("update user_assistant_conversation set is_closed = 'Y' where public_id = '" + id + "'")
            .executeUpdate();
        em.clear();

        assertThat(sut.resolve(ALICE, id).agentId()).isEqualTo(AGENT_A);
        assertThat(sut.read(ALICE, id).closed()).isFalse();
        assertThat(sut.read(ALICE, id).canContinue()).isTrue();
        assertThat(sut.list(ALICE, PageRequest.of(0, 20)).getContent().get(0).closed()).isFalse();
        assertThat(sut.delete(ALICE, id)).isEqualTo(AGENT_A); // 살아 있을 수 있는 챗봇 기억도 지운다
        String again = open(ALICE, "q", AGENT_B);
        em.createNativeQuery("update user_assistant_conversation set is_closed = 'Y' where public_id = '" + again + "'")
            .executeUpdate();
        em.clear();
        assertThat(sut.deleteAll(ALICE)).containsExactly(AGENT_B);
    }

    @Test
    @DisplayName("다시 심을 앞 턴 — answered 만 · 최근 4 · 오래된 것부터 · 질문은 원문 그대로 · 쿼리 한 번")
    void recentTurnsForTheSeed() {
        String id = sut.newPublicId();
        assertThat(sut.record(ALICE, null, id, new TurnRecord("  원문\n질문 1 ", "답 1", "answered", AGENT_A, "ko",
            List.of()))).isEqualTo("kept");
        Thread thread = sut.resolve(ALICE, id);
        String[] outcomes = {"blocked", "answered", "refused", "answered", "answered", "empty", "answered", "limit"};
        for (int i = 0; i < outcomes.length; i++) {
            int no = i + 2;
            sut.record(ALICE, thread, id, new TurnRecord("질문 " + no, "답 " + no, outcomes[i], AGENT_A, "ko", List.of()));
        }
        String other = open(ALICE, "남의 대화 질문", AGENT_B);
        em.flush();
        em.clear();

        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        List<PastTurn> past = sut.recentTurns(thread);
        long queries = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);

        // answered 턴은 1 · 3 · 5 · 6 · 8 — 최근 넷이 오래된 것부터
        assertThat(past).extracting(PastTurn::question).containsExactly("질문 3", "질문 5", "질문 6", "질문 8");
        assertThat(past).extracting(PastTurn::answer).containsExactly("답 3", "답 5", "답 6", "답 8");
        assertThat(queries).isEqualTo(1);
        assertThat(past.get(0).toString()).doesNotContain("질문");

        Thread fewer = sut.resolve(ALICE, other);
        assertThat(sut.recentTurns(fewer)).extracting(PastTurn::question).containsExactly("남의 대화 질문");
        String first = sut.newPublicId();
        sut.record(ALICE, null, first, new TurnRecord("  원문\n그대로 ", "답", "answered", AGENT_A, "ko", List.of()));
        em.flush();
        em.clear();
        assertThat(sut.recentTurns(sut.resolve(ALICE, first))).extracting(PastTurn::question)
            .containsExactly("  원문\n그대로 ");
    }

    @Test
    @DisplayName("묻는 사이 지운 대화 — 이어 묻기는 unknown_conversation · 다시 심은 턴도 되살리지 않는다")
    void deletedWhileAsking() {
        String id = open(ALICE, "q", AGENT_A);
        clock.now = clock.now.plus(Duration.ofHours(1));
        Thread stale = sut.resolve(ALICE, id);
        sut.delete(ALICE, id);
        em.flush();
        em.clear();

        assertThat(sut.record(ALICE, stale, id, turn("q2", AGENT_B))).isEqualTo("gone");
        assertThatThrownBy(() -> sut.resolve(ALICE, id))
            .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.ASSISTANT_UNKNOWN_CONVERSATION));
        assertThat(sut.recentTurns(stale)).isEmpty();
    }

    @Test
    @DisplayName("지우기 — 하나 · 전부 행째 · 살아 있는 챗봇 기억의 id 만 돌려준다")
    void deleting() {
        String one = open(ALICE, "하나", AGENT_A);
        String two = open(ALICE, "둘", AGENT_B);
        open(BOB, "밥", "c".repeat(32));

        assertThat(sut.delete(ALICE, one)).isEqualTo(AGENT_A);
        em.clear();
        assertThat(sut.list(ALICE, PageRequest.of(0, 20)).getContent()).extracting(Summary::id).containsExactly(two);

        clock.now = clock.now.plus(Duration.ofHours(1));
        assertThat(sut.deleteAll(ALICE)).isEmpty(); // 30분이 지나 챗봇 기억은 이미 없다
        em.clear();
        assertThat(sut.list(ALICE, PageRequest.of(0, 20)).getTotalElements()).isZero();
        assertThat(sut.list(BOB, PageRequest.of(0, 20)).getTotalElements()).isEqualTo(1);
        assertThat(turns.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("90일 삭제 — 마지막 턴이 90일보다 앞인 것만 · 시계를 갈아 끼워")
    void purge() {
        String old = open(ALICE, "옛 대화", AGENT_A);
        clock.now = clock.now.plus(Duration.ofDays(30));
        String recent = open(ALICE, "최근 대화", AGENT_B);

        clock.now = clock.now.plus(Duration.ofDays(60)).plusSeconds(1); // old 는 90일 + 1초, recent 는 60일
        LocalDateTime cutoff = sut.purgeCutoff();
        assertThat(cutoff).isEqualTo(LocalDateTime.ofInstant(clock.now, ZoneOffset.UTC).minusDays(90));
        assertThat(sut.purgeIdleBefore(cutoff)).isEqualTo(1);
        em.clear();
        assertThat(sut.list(ALICE, PageRequest.of(0, 20)).getContent()).extracting(Summary::id).containsExactly(recent);
        assertThat(turns.findAll()).allSatisfy(t -> assertThat(t.getQuestion()).isEqualTo("최근 대화"));
        assertThat(sut.purgeIdleBefore(cutoff)).isZero();
        assertThat(old).isNotEqualTo(recent);
    }

    @Test
    @DisplayName("해지 — 그 사람의 대화 · 턴이 0행, 남의 것은 그대로")
    void withdrawal() {
        open(ALICE, "q1", AGENT_A);
        open(ALICE, "q2", AGENT_B);
        open(BOB, "q3", "c".repeat(32));

        assertThat(sut.deleteAllFor(ALICE)).isEqualTo(2);
        em.clear();
        assertThat(conversations.findRowIdsByUserRowId(ALICE)).isEmpty();
        assertThat(turns.findAll()).hasSize(1);
        assertThat(sut.deleteAllFor(ALICE)).isZero();
    }

    @Test
    @DisplayName("목록은 고정 쿼리 수 — 대화가 1개든 30개든 2번 이하(턴을 읽지 않는다) · 하나 읽기는 2번")
    void listHasNoNPlusOne() {
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        open(ALICE, "하나", AGENT_A);
        stats.clear();
        sut.list(ALICE, PageRequest.of(0, 20));
        long one = stats.getPrepareStatementCount();

        for (int i = 0; i < 29; i++) {
            String id = open(ALICE, "q" + i, AGENT_A);
            sut.record(ALICE, sut.resolve(ALICE, id), id, turn("again", AGENT_A));
        }
        em.flush();
        em.clear();
        stats.clear();
        List<Summary> page = sut.list(ALICE, PageRequest.of(0, 20)).getContent();
        long thirty = stats.getPrepareStatementCount();
        stats.clear();
        sut.read(ALICE, page.get(0).id());
        long read = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);

        assertThat(page).hasSize(20);
        // 대화 표 한 번 + (꽉 찬 첫 쪽이면) 셈 한 번. 줄 수를 따라 늘지 않는다
        assertThat(one).isLessThanOrEqualTo(2);
        assertThat(thirty).isLessThanOrEqualTo(2);
        assertThat(read).isEqualTo(2);
    }

    @Test
    @DisplayName("저장 한 번이 흐름의 스레드를 잡는 시간(H2 · 잼) — 이어 묻기 턴 19번")
    void recordTiming() {
        String id = open(ALICE, "q", AGENT_A);
        long[] took = new long[AssistantHistoryService.AGENT_TURNS - 1];
        for (int i = 0; i < took.length; i++) {
            Thread thread = sut.resolve(ALICE, id);
            long started = System.nanoTime();
            sut.record(ALICE, thread, id, turn("q" + i, AGENT_A));
            em.flush();
            took[i] = System.nanoTime() - started;
        }
        long max = java.util.Arrays.stream(took).max().orElse(0);
        double avg = java.util.Arrays.stream(took).average().orElse(0);
        System.out.printf("[이력 저장] 턴 %d번 · 평균 %.0fµs · 가장 긴 %dµs%n", took.length, avg / 1000, max / 1000);
        assertThat(max).isLessThan(Duration.ofSeconds(1).toNanos());
    }

    @Test
    @DisplayName("근거 목록(13-④-b) — 턴과 같은 행에 저장 · 읽기 · 옛 턴(NULL)과 깨진 글은 [] · 빈 목록은 NULL 로 · 쿼리 수 그대로")
    void sourcesAreStoredWithTheTurn() {
        List<io.groo.damda.assistant.service.dto.ChatSource> sources = List.of(
            new io.groo.damda.assistant.service.dto.ChatSource(1, "예산 정하기", "담다 사용 안내"),
            new io.groo.damda.assistant.service.dto.ChatSource(3, "카테고리", ""));
        String id = sut.newPublicId();
        assertThat(sut.record(ALICE, null, id, new TurnRecord("q1", "a [1][3]", "answered", AGENT_A, "ko", sources)))
            .isEqualTo("kept");
        Thread thread = sut.resolve(ALICE, id);
        assertThat(sut.record(ALICE, thread, id, new TurnRecord("q2", "a", "answered", AGENT_A, "ko", List.of())))
            .isEqualTo("kept");
        assertThat(sut.record(ALICE, thread, id, new TurnRecord("q3", "a", "answered", AGENT_A, "ko", List.of())))
            .isEqualTo("kept");
        em.flush();
        em.clear();
        List<UserAssistantTurn> rows = turns.findAll().stream()
            .sorted(java.util.Comparator.comparingInt(UserAssistantTurn::getTurnNo)).toList();
        assertThat(rows.get(0).getSources()).contains("예산 정하기").doesNotContain("url");
        assertThat(rows.get(1).getSources()).isNull(); // 빈 목록은 칸을 쓰지 않는다 — 옛 턴과 같은 모양
        // 깨진 글 · 모양이 틀린 줄(DB 를 손으로 고친 경우)
        em.createNativeQuery("update user_assistant_turn set sources = '{broken' where row_id = " + rows.get(2).getRowId())
            .executeUpdate();
        em.clear();

        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        Detail detail = sut.read(ALICE, id);
        long queries = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);

        assertThat(detail.turns()).extracting(TurnView::sources).containsExactly(sources, List.of(), List.of());
        assertThat(queries).isEqualTo(2); // 대화 한 번 + 턴 한 번 — 근거 목록 때문에 늘지 않는다
        assertThat(sut.sourcesOf("[{\"n\":0,\"title\":\"x\",\"from\":\"\"},{\"n\":2,\"title\":\"y\",\"from\":\"z\"}]"))
            .containsExactly(new io.groo.damda.assistant.service.dto.ChatSource(2, "y", "z"));
        assertThat(sut.sourcesText(List.of())).isNull();
    }
}
