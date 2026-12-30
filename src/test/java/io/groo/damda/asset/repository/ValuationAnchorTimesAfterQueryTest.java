package io.groo.damda.asset.repository;

import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.service.AssetBalanceHistoryService;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.user.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 지금보다 늦게 찍힌 보유 평가 앵커 시각 조회 — 지금보다 늦은 매매를 받던 때(QA 12-30 1번 전) 남은 앵커를
 * 매매 뒤 다시 맞추는 데 쓴다. 매매가 찍는 평가(VALUATION · HOLDING)만, 기준시각 뒤만, 지운 것은 빼고, 겹치면 하나.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, LoginUserAuditorAware.class})
@ActiveProfiles("test")
@DisplayName("지금 뒤 평가 앵커 시각 조회")
class ValuationAnchorTimesAfterQueryTest {

    @Autowired private TestEntityManager em;
    @Autowired private AssetBalanceHistoryRepository repository;

    private AssetBalanceHistoryService service;
    private User user;

    /** [userClock] 지금. */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 30, 10, 0);

    @BeforeEach
    void setUp() {
        service = new AssetBalanceHistoryService(repository, null, null, null);
        user = em.persist(User.createUser(null, "tester", "테스터", "tester@porest.com"));
    }

    private Asset persistInvestment(String name) {
        return em.persist(Asset.createAsset(user, name, AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null));
    }

    @Test
    @DisplayName("지금 뒤 평가 앵커만 시각 오름차순으로 — 지금 · 이전 · 예수금 flow · 다른 자산 · 수동 앵커는 빼고, 겹치면 하나")
    void returnsLaterValuationAnchorsOnly() {
        Asset asset = persistInvestment("증권");
        Asset other = persistInvestment("다른 증권");
        LocalDateTime evening = LocalDateTime.of(2026, 12, 30, 23, 6);
        LocalDateTime nextWeek = LocalDateTime.of(2027, 1, 6, 9, 0);

        service.recordValuation(asset, 1_000_000L, NOW.minusHours(1));
        service.recordValuation(asset, 1_000_000L, NOW);
        service.recordValuation(asset, 1_060_000L, nextWeek);
        service.recordValuation(asset, 1_060_000L, evening);
        service.recordValuation(asset, 1_000_000L, evening);
        service.recordTrade(asset, 1L, -60_000L, LocalDateTime.of(2026, 12, 30, 23, 30));
        service.recordManual(asset, 5_000_000L, LocalDateTime.of(2026, 12, 31, 9, 0));
        service.recordValuation(other, 300_000L, evening);
        em.flush();
        em.clear();

        assertThat(service.valuationAnchorTimesAfter(asset, NOW)).containsExactly(evening, nextWeek);
        assertThat(service.valuationAnchorTimesAfter(other, NOW)).containsExactly(evening);
        assertThat(service.valuationAnchorTimesAfter(asset, nextWeek)).isEmpty();
        assertThat(service.valuationAnchorTimesAfter(null, NOW)).isEmpty();
    }

    @Test
    @DisplayName("취소로 지운 앵커는 빠진다")
    void skipsDeleted() {
        Asset asset = persistInvestment("증권");
        LocalDateTime evening = LocalDateTime.of(2026, 12, 30, 23, 6);
        service.recordValuation(asset, 1_060_000L, evening);
        em.flush();
        em.clear();
        repository.findAll().forEach(h -> h.softDelete());
        em.flush();
        em.clear();

        assertThat(service.valuationAnchorTimesAfter(asset, NOW)).isEmpty();
    }
}
