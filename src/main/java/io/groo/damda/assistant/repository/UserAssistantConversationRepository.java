package io.groo.damda.assistant.repository;

import io.groo.damda.assistant.domain.UserAssistantConversation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface UserAssistantConversationRepository extends JpaRepository<UserAssistantConversation, Long> {

    /** 주인 확인을 같이 한다 — 남의 것 · 없는 것은 똑같이 비어 있다. */
    Optional<UserAssistantConversation> findByPublicIdAndUserRowId(String publicId, Long userRowId);

    /** 목록 — 대화 표만 읽는다(턴은 읽지 않는다). 정렬은 부르는 쪽의 Pageable(마지막 턴 · 행 번호 내림). */
    Page<UserAssistantConversation> findByUserRowId(Long userRowId, Pageable pageable);

    boolean existsByPublicId(String publicId);

    /** 전부 지우기 · 해지 — 그 사람의 대화 행 번호들. */
    @Query("select c.rowId from UserAssistantConversation c where c.userRowId = :userRowId")
    List<Long> findRowIdsByUserRowId(@Param("userRowId") Long userRowId);

    /**
     * 전부 지우기 — 아직 챗봇 기억이 살아 있을 수 있는 대화의 챗봇 id(마지막 턴이 since 뒤 · id 있음). 옛 {@code is_closed} 는
     * 보지 않는다 — 닫힘(20턴)이어도 챗봇 기억은 30분 동안 살아 있을 수 있다.
     */
    @Query("select c.agentConversationId from UserAssistantConversation c where c.userRowId = :userRowId"
        + " and c.lastTurnAt >= :since and c.agentConversationId is not null")
    List<String> findLiveAgentIds(@Param("userRowId") Long userRowId, @Param("since") LocalDateTime since);

    /** 90일 삭제 — 마지막 턴이 cutoff 앞인 대화의 행 번호(한 번에 limit 개까지). */
    @Query("select c.rowId from UserAssistantConversation c where c.lastTurnAt < :cutoff order by c.rowId")
    List<Long> findRowIdsIdleBefore(@Param("cutoff") LocalDateTime cutoff, Pageable limit);

    @Modifying(flushAutomatically = true)
    @Query("delete from UserAssistantConversation c where c.rowId in :rowIds")
    int deleteByRowIds(@Param("rowIds") List<Long> rowIds);
}
