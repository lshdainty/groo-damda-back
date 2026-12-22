package io.groo.damda.assistant.repository;

import io.groo.damda.assistant.domain.UserAssistantTurn;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserAssistantTurnRepository extends JpaRepository<UserAssistantTurn, Long> {

    /** 대화 하나의 턴들(많아야 20줄) — 한 번에. */
    List<UserAssistantTurn> findByConversationRowIdOrderByTurnNoAsc(Long conversationRowId);

    /**
     * 다시 심을 앞 턴 — 그 대화에서 outcome 이 주어진 값(answered)인 턴을 턴 번호 내림차순으로 limit 개까지, 쿼리 한 번에.
     * 부르는 쪽이 뒤집어 오래된 것부터 보낸다.
     */
    List<UserAssistantTurn> findByConversationRowIdAndOutcomeOrderByTurnNoDesc(Long conversationRowId, String outcome,
                                                                              Pageable limit);

    /** 대화 묶음의 턴을 한 문장으로 지운다(줄마다 돌지 않는다). */
    @Modifying(flushAutomatically = true)
    @Query("delete from UserAssistantTurn t where t.conversationRowId in :conversationRowIds")
    int deleteByConversationRowIds(@Param("conversationRowIds") List<Long> conversationRowIds);
}
