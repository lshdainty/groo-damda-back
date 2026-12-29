package io.groo.damda.export.repository;

import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetTransfer;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 내보내기 이체 건수 — 목록 질의({@code AssetTransferQueryDslRepository#findByUser})와 같은 경계 · 같은 거름을 쓰는지.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class, ExportCountRepository.class})
@ActiveProfiles("test")
class ExportCountRepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private ExportCountRepository repository;

    private User persistUser(String userId) {
        return em.persist(User.createUser(null, userId, "테스터", userId + "@porest.com"));
    }

    private Asset persistAsset(User user, String name) {
        return em.persist(Asset.createAsset(user, name, AssetType.BANK_ACCOUNT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null));
    }

    private AssetTransfer persistTransfer(User user, Asset from, Asset to, LocalDateTime at) {
        return em.persist(AssetTransfer.createTransfer(user, from, to, 1000L, 0L, 0L, "이체", at));
    }

    @Test
    @DisplayName("countTransfer — 시작일 00:00 · 끝날 23:59 포함, 다음 날 00:00 · 남의 것 · 지운 것은 빼고 센다")
    void countTransferMirrorsListBoundaries() {
        User user = persistUser("u1");
        User other = persistUser("u2");
        Asset from = persistAsset(user, "출금계좌");
        Asset to = persistAsset(user, "입금계좌");
        persistTransfer(user, from, to, LocalDateTime.of(2026, 9, 1, 0, 0));    // 시작 경계 — 포함
        persistTransfer(user, from, to, LocalDateTime.of(2026, 9, 30, 23, 59)); // 끝날 밤 — 포함
        persistTransfer(user, from, to, LocalDateTime.of(2026, 10, 1, 0, 0));   // 다음 날 — 제외
        persistTransfer(user, from, to, LocalDateTime.of(2026, 8, 31, 23, 59)); // 전날 — 제외
        persistTransfer(other, from, to, LocalDateTime.of(2026, 9, 15, 12, 0)); // 남의 것 — 제외
        persistTransfer(user, from, to, LocalDateTime.of(2026, 9, 15, 12, 0)).deleteTransfer(); // 지운 것 — 제외
        em.flush();
        em.clear();

        long count = repository.countTransfer(user.getRowId(), LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30));

        assertThat(count).isEqualTo(2L);
    }
}
