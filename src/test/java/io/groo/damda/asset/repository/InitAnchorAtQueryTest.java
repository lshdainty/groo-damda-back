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
 * 매매 하한 = 자산의 시작 잔액(INIT) 앵커 시각 — 조회가 그 시각을 내고, 그 기준이 집계와 맞는지.
 *
 * <p>하한을 "INIT 시각 이상은 된다" 로 잡은 근거를 실제 집계 쿼리로 고정한다 — INIT 와 같은 시각의 flow 는
 * 잔액에 잡히고, 그보다 1분 이른 flow 는 INIT 에 가려 사라진다(QA 2026-12-03 의 cashBalance 0 기전).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, LoginUserAuditorAware.class})
@ActiveProfiles("test")
@DisplayName("INIT 앵커 시각 조회 — 매매 하한")
class InitAnchorAtQueryTest {

    @Autowired private TestEntityManager em;
    @Autowired private AssetBalanceHistoryRepository repository;

    private AssetBalanceHistoryService service;
    private User user;

    /** [userClock] 자산을 만든 벽시계 — 초가 붙어 있다. */
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 3, 19, 13, 37);
    /** INIT 앵커는 분 시작으로 내려 찍힌다. */
    private static final LocalDateTime INIT_AT = LocalDateTime.of(2026, 12, 3, 19, 13);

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
    @DisplayName("INIT 를 찍으면 그 시각(분 시작)이 나온다 — 앵커가 없는 자산 · 지운 앵커는 null")
    void returnsInitAnchorMinute() {
        Asset asset = persistInvestment("증권");
        Asset legacy = persistInvestment("옛 증권");
        service.recordInit(asset, CREATED);
        // 다른 앵커 · flow 는 하한에 끼지 않는다
        service.recordValuation(asset, 500_000L, LocalDateTime.of(2026, 12, 3, 8, 0));
        service.recordTrade(asset, 1L, -1_000L, LocalDateTime.of(2026, 12, 3, 20, 0));
        em.flush();
        em.clear();

        assertThat(service.initAnchorAt(asset)).isEqualTo(INIT_AT);
        assertThat(service.initAnchorAt(legacy)).isNull();
        assertThat(service.initAnchorAt(null)).isNull();
    }

    @Test
    @DisplayName("근거 — INIT 와 같은 시각의 매매 flow 는 잔액에 잡히고, 1분 이른 flow 는 INIT 에 가려진다")
    void sameMinuteCountsEarlierIsHidden() {
        Asset asset = persistInvestment("증권");
        service.recordInit(asset, CREATED);
        service.recordTrade(asset, 1L, -151_000L, INIT_AT.minusMinutes(1));
        service.recordTrade(asset, 2L, 259_500L, INIT_AT);
        em.flush();
        em.clear();

        // 시작 잔액 0 + 같은 시각 매도 259,500 만 — 18:12 의 −151,000 은 앵커에 가려 빠진다
        assertThat(service.balanceAt(asset, LocalDateTime.of(2026, 12, 3, 23, 0)).cash()).isEqualTo(259_500L);
    }
}
