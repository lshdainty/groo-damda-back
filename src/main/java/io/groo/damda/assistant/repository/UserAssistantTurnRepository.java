package io.groo.damda.assistant.repository;

import io.groo.damda.assistant.domain.UserAssistantTurn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserAssistantTurnRepository extends JpaRepository<UserAssistantTurn, Long> {

    /** 대화 하나의 턴들(많아야 20줄) — 한 번에. */
    List<UserAssistantTurn> findByConversationRowIdOrderByTurnNoAsc(Long conversationRowId);

    /** 대화 묶음의 턴을 한 문장으로 지운다(줄마다 돌지 않는다). */
    @Modifying(flushAutomatically = true)
    @Query("delete from UserAssistantTurn t where t.conversationRowId in :conversationRowIds")
    int deleteByConversationRowIds(@Param("conversationRowIds") List<Long> conversationRowIds);
}
