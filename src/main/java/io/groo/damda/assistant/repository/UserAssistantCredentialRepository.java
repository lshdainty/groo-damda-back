package io.groo.damda.assistant.repository;

import io.groo.damda.assistant.domain.UserAssistantCredential;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserAssistantCredentialRepository extends JpaRepository<UserAssistantCredential, Long> {

    /** 사람당 하나(UK user_row_id). */
    Optional<UserAssistantCredential> findByUserRowId(Long userRowId);

    /** 행째 지운다 — 지운 키의 암호문을 남기지 않는다. 지운 행 수. 엔티티를 읽어 지우는 파생 삭제라 영속성 컨텍스트를 비우지 않는다(해지 트랜잭션의 다른 엔티티가 살아 있게). */
    long deleteByUserRowId(Long userRowId);
}
