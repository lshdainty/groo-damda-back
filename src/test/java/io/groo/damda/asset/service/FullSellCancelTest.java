package io.groo.damda.asset.service;

import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetQueryDslRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTradeRepository;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto.CreateTradeCommand;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.stock.repository.StockMasterQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.mock;

/**
 * 전량 매도의 취소(QA 12-30 #500 후속) — 다 팔아 지워진 보유 행이 관건이라 진짜 JPA(H2)로 굴린다.
 *
 * <p>매매를 글로 적는다: {@code "B2@4"} = 4일에 2주 매수(주당 10,000), {@code "S12@5"} = 5일에 12주 매도(주당 13,000).
 * 적힌 차례가 넣는 차례라, 날짜가 앞서면 과거 날짜 끼우기다. 모든 취소 순서를 돌려 끝이 늘 처음과 같은지 본다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        AssetQueryDslRepository.class, StockMasterQueryDslRepository.class})
@ActiveProfiles("test")
@DisplayName("전량 매도 취소 — 수량 · 원가 · 평가가 팔기 전으로")
class FullSellCancelTest {

    private static final String NAME = "금괴";
    private static final long VALUE = 123_456L;
    private static final long COST = 100_000L;

    @Autowired private TestEntityManager em;
    @Autowired private AssetRepository assetRepository;
    @Autowired private AssetHoldingRepository holdingRepository;
    @Autowired private AssetTradeRepository tradeRepository;
    @Autowired private StockMasterRepository stockMasterRepository;

    private AssetTradeServiceImpl sut;
    private User user;
    /** 마지막에 찍힌 보유 평가 앵커 — 지금 계좌의 보유 평가 합. */
    private long anchor;
    /** 평가에 봐주는 원 단위 반올림. */
    private long slack;

    @BeforeEach
    void setUp() {
        user = em.persist(User.createUser(null, "sell-user", "테스터", "sell@hangroo.io"));
        UserRepository users = mock(UserRepository.class);
        given(users.findById(user.getRowId())).willReturn(Optional.of(user));
        UserClock clock = mock(UserClock.class);
        given(clock.now(any())).willReturn(LocalDateTime.of(2026, 8, 31, 0, 0));
        AssetBalanceHistoryService balances = mock(AssetBalanceHistoryService.class);
        given(balances.balanceAt(any(), any())).willReturn(AssetBalanceHistoryService.Split.ZERO);
        willAnswer(inv -> {
            anchor = inv.getArgument(1);
            return null;
        }).given(balances).recordValuation(any(), anyLong(), any());
        sut = new AssetTradeServiceImpl(tradeRepository, holdingRepository, assetRepository, users,
            mock(ExpenseRepository.class), balances, clock, mock(AssetService.class),
            new StockMasterResolver(stockMasterRepository), mock(io.groo.core.util.MessageResolver.class));
    }

    // === 도우미 ================================================================

    private Long account(boolean linked, Long value) {
        Asset a = em.persist(Asset.createAsset(user, "증권", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null));
        AssetHolding h = AssetHolding.create(a, HoldingType.STOCK, linked ? YNType.Y : YNType.N,
            linked ? "KOSPI" : null, linked ? NAME : null, new BigDecimal("10"),
            linked ? null : NAME, value, COST, 3);
        h.changeAlias("내 종목");
        em.persist(h);
        return a.getRowId();
    }

    private Long add(Long assetId, boolean linked, String spec) {
        String[] p = spec.substring(1).split("@");
        boolean sell = spec.charAt(0) == 'S';
        long amount = Long.parseLong(p[0]) * (sell ? 13_000L : 10_000L);
        Long id = sut.createTrade(new CreateTradeCommand(user.getRowId(), assetId,
            sell ? TradeType.SELL : TradeType.BUY, HoldingType.STOCK, null, NAME, linked,
            new BigDecimal(p[0]), amount, 0L,
            LocalDateTime.of(2026, 8, Integer.parseInt(p[1]), 10, 0), null, null)).rowId();
        sync();
        return id;
    }

    private void cancel(Long tradeId) {
        sut.deleteTrade(tradeId, user.getRowId());
        sync();
    }

    private void sync() {
        em.flush();
        em.clear();
    }

    private AssetHolding held(Long assetId) {
        List<AssetHolding> rows = holdingRepository.findActiveByAsset(assetId);
        assertThat(rows).hasSizeLessThanOrEqualTo(1);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void assertStart(Long assetId, Long value, String how) {
        AssetHolding h = held(assetId);
        assertThat(h).as(how).isNotNull();
        assertThat(h.getQuantity()).as(how + " 수량").isEqualByComparingTo("10");
        assertThat(h.getTotalCost()).as(how + " 원가").isEqualTo(COST);
        if (value == null) {
            assertThat(h.getHoldingValue()).as(how + " 평가").isNull();
        } else {
            assertThat(h.getHoldingValue()).as(how + " 평가").isCloseTo(value, within(slack));
        }
        assertThat(anchor).as(how + " 평가 앵커")
            .isEqualTo(h.getHoldingValue() != null ? h.getHoldingValue() : COST);
        assertThat(h.getHoldingAlias()).as(how + " 별칭").isEqualTo("내 종목");
        assertThat(h.getSortOrder()).as(how + " 자리").isEqualTo(3);
    }

    private static List<List<Integer>> permutations(int n) {
        List<List<Integer>> out = new ArrayList<>();
        out.add(List.of());
        for (int i = 0; i < n; i++) {
            List<List<Integer>> next = new ArrayList<>();
            for (List<Integer> p : out) {
                for (int at = 0; at <= p.size(); at++) {
                    List<Integer> q = new ArrayList<>(p);
                    q.add(at, i);
                    next.add(q);
                }
            }
            out = next;
        }
        return out;
    }

    private void everyOrder(String line, boolean linked, Long value) {
        String[] specs = line.split(" ");
        for (List<Integer> order : permutations(specs.length)) {
            Long assetId = account(linked, value);
            List<Long> ids = new ArrayList<>();
            for (String s : specs) {
                ids.add(add(assetId, linked, s));
            }
            order.forEach(i -> cancel(ids.get(i)));
            assertStart(assetId, value, line + " 취소 " + order);
        }
    }

    // === 시험 ==================================================================

    @ParameterizedTest(name = "{0}")
    @DisplayName("모든 취소 순서 — 끝나면 10주 · 원가 100,000 · 평가 123,456")
    @ValueSource(strings = {
        "S10@5",                    // QA 1) 전량 매도만
        "B2@4 S12@5",               // QA 2) 매수 → 전량 매도
        "S10@5 B3@6",               // 전량 매도 뒤 다시 매수
        "B2@4 S12@5 B3@6",
        "S10@5 B3@6 S3@7 B1@8",     // 두 번 다 팔기
        "S10@5 B2@4",               // 전량 매도보다 앞 날짜로 매수 끼우기
        "S10@5 B3@6 B2@4",
    })
    void everyCancelOrderRestoresStart(String line) {
        everyOrder(line, false, VALUE);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("일부를 남기고 판 매도가 끼면 — 수량 · 원가는 정확히, 평가는 원 단위 저장의 반올림(남은 비율의 역수 배) 안에서")
    @ValueSource(strings = {
        "S3@4 S7@5",                // 나눠서 다 팔기
        "S8@5 B5@6 S2@4",           // 끼운 매도 때문에 가운데서 0 이 됨
        "B2@4 S12@5 B3@6 S1@7",
        "B2@4 S11@5 B5@6",          // 매수를 취소하면 가운데서 보유보다 많이 판 상태
        "B2@4 S5@6 B4@7 S2@5",      // 0 이 되지 않는 끼우기(회귀)
    })
    void partialSellWithinRounding(String line) {
        slack = 12L;
        everyOrder(line, false, VALUE);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("연동 종목(평가액 없음) — 수량 · 원가가 처음으로, 평가액은 계속 비어 있다")
    @ValueSource(strings = {"S10@5", "B2@4 S12@5", "S3@4 S7@5", "B2@4 S12@5 B3@6"})
    void linkedEveryOrder(String line) {
        everyOrder(line, true, null);
    }

    @Test
    @DisplayName("매수만 먼저 취소 — 보유는 없는 채로, 매도의 손익은 처음 10주의 원가로")
    void buyCancelledFirst() {
        Long assetId = account(false, VALUE);
        Long buy = add(assetId, false, "B2@4");
        Long sell = add(assetId, false, "S12@5");

        cancel(buy);

        assertThat(held(assetId)).isNull();
        assertThat(anchor).isZero();
        assertThat(tradeRepository.findById(sell).orElseThrow().getRealizedPl()).isEqualTo(156_000L - COST);
    }

    @Test
    @DisplayName("다시 매수한 뒤 전량 매도만 취소 — 그 매도를 안 한 것과 같다(10 + 3주)")
    void sellCancelledWithRebuy() {
        Long assetId = account(false, VALUE);
        Long sell = add(assetId, false, "S10@5");
        add(assetId, false, "B3@6");

        cancel(sell);

        AssetHolding h = held(assetId);
        assertThat(h.getQuantity()).isEqualByComparingTo("13");
        assertThat(h.getTotalCost()).isEqualTo(130_000L);
        assertThat(h.getHoldingValue()).isEqualTo(VALUE + 30_000L);
        assertThat(anchor).isEqualTo(VALUE + 30_000L);
    }

    @Test
    @DisplayName("평가액 0(값어치 없는 종목)도 0 으로 돌아온다 — 원가로 부풀지 않는다")
    void zeroValueStaysZero() {
        everyOrder("S10@5", false, 0L);
    }

    @Test
    @DisplayName("고치기 전에 저장된 전량 매도 — 평가를 남기지 않아 원가로 되살아난다. 수량 · 원가는 취소 순서와 무관하게 맞다")
    void storedBeforeFix() {
        for (boolean buyFirst : new boolean[] {true, false}) {
            Long assetId = account(false, VALUE);
            Long rowId = held(assetId).getRowId();
            Long buy = add(assetId, false, "B2@4");
            Long sell = add(assetId, false, "S12@5");
            // 고치기 전 전량 매도가 남긴 모양 — 수량 0 · 원가 0 · 평가 0
            AssetHolding closed = holdingRepository.findById(rowId).orElseThrow();
            ReflectionTestUtils.setField(closed, "totalCost", 0L);
            ReflectionTestUtils.setField(closed, "holdingValue", 0L);
            sync();

            cancel(buyFirst ? buy : sell);
            cancel(buyFirst ? sell : buy);

            AssetHolding h = held(assetId);
            assertThat(h.getQuantity()).isEqualByComparingTo("10");
            assertThat(h.getTotalCost()).isEqualTo(COST);
            assertThat(h.getHoldingValue()).isNull();
            assertThat(anchor).isEqualTo(COST);
        }
    }

    @Test
    @DisplayName("고치기 전에 취소해 새 행으로 되살아난 보유 — 옛 행에 묶인 매매를 취소하면 전처럼 그 보유에서 빠진다")
    void revivedBeforeFix() {
        Long assetId = account(false, null);
        Long oldRow = held(assetId).getRowId();
        Long partial = add(assetId, false, "S3@3");
        Long buy = add(assetId, false, "B2@2");
        // 고치기 전: 9주를 다 팔고(옛 행 지움) 그 매도를 취소 → 새 행 9주. 매매는 옛 행에 묶인 채다.
        AssetHolding old = holdingRepository.findById(oldRow).orElseThrow();
        long cost = old.getTotalCost();
        ReflectionTestUtils.setField(old, "quantity", BigDecimal.ZERO);
        ReflectionTestUtils.setField(old, "totalCost", 0L);
        old.deleteHolding();
        sync();
        em.persist(AssetHolding.create(assetRepository.findById(assetId).orElseThrow(), HoldingType.STOCK,
            YNType.N, null, null, new BigDecimal("9"), NAME, null, cost, 3));
        sync();

        cancel(buy);

        assertThat(held(assetId).getQuantity()).isEqualByComparingTo("7");
        cancel(partial);
        assertThat(held(assetId).getQuantity()).isEqualByComparingTo("10");
    }
}
