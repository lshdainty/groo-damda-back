package io.groo.damda.assistant.repository;

import io.groo.damda.assistant.domain.UserAssistantSetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserAssistantSettingRepository extends JpaRepository<UserAssistantSetting, Long> {

    /** 사람당 하나(UK user_row_id). */
    Optional<UserAssistantSetting> findByUserRowId(Long userRowId);

    /** 해지 때 행째 지운다(동의 시각 · 상한까지). 지운 행 수. 엔티티를 읽어 지우는 파생 삭제라 영속성 컨텍스트를 비우지 않는다(해지 트랜잭션의 다른 엔티티가 살아 있게). */
    long deleteByUserRowId(Long userRowId);
}
