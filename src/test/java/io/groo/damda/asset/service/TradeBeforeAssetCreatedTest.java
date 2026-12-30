package io.groo.damda.asset.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.core.util.MessageResolver;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.domain.AssetTrade;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTradeRepository;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto.CreateTradeCommand;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto.TradePreview;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.expense.domain.Expense;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.support.message.TestMessages;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 자산을 만든 시각(INIT 앵커)보다 이른 매매는 저장 전에 막는다 — 사용자 결정(QA 2026-12-03).
 *
 * <p>QA(dev): 19:13 에 만든 증권 계좌에 같은 날 10:00 · 12:00 매매를 넣으니 예수금 flow(−151,000 · +259,500)가
 * INIT 앵커에 가려 cashBalance 가 0 으로 남았다. 시작 잔액 = 만든 시각의 잔액이라는 뜻을 지키려고, 그 앞의
 * 매매를 생성 · 미리보기 모두 400(AST_046)으로 끊는다. 같은 시각 · 이후는 된다. 취소는 막지 않는다.
 * 기초 보유(OPENING)는 예수금을 안 움직여 제한하지 않는다.
 *
 * <p>문구는 실물 번들로 확인한다 — 만든 시각이 요청 Locale 문장에 들어가는지가 회귀 대상이다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("자산을 만든 시각보다 이른 매매 막기")
class TradeBeforeAssetCreatedTest {

    @Mock private AssetTradeRepository tradeRepository;
    @Mock private AssetHoldingRepository holdingRepository;
    @Mock private AssetRepository assetRepository;
    @Mock private UserRepository userRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private AssetBalanceHistoryService balanceHistoryService;
    @Mock private UserClock userClock;
    @Mock private AssetService assetService;
    @Mock private io.groo.damda.stock.service.StockMasterResolver stockMasterResolver;
    @Spy private MessageResolver messageResolver = new MessageResolver(TestMessages.messageSource());
    @InjectMocks private AssetTradeServiceImpl sut;

    private static final long USER_ID = 1L;
    private static final long ASSET_ID = 11L;
    private static final String SAMSUNG = "005930";
    /** [userClock] 자산을 만든 시각 = INIT 앵커(분 단위). */
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 3, 19, 13);
    /** [userClock] 지금. */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 19, 30);

    private Asset account;
    private final List<AssetHolding> holdings = new ArrayList<>();
    private final List<AssetTrade> trades = new ArrayList<>();
    private final List<Expense> expenses = new ArrayList<>();

    @BeforeEach
    void setUp() {
        LocaleContextHolder.setLocale(Locale.KOREAN);
        User user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        given(userRepository.findById(USER_ID)).willReturn(Optional.of(user));
        given(userClock.now(USER_ID)).willReturn(NOW);

        account = Asset.createAsset(user, "증권", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(account, "rowId", ASSET_ID);
        given(assetRepository.findById(ASSET_ID)).willReturn(Optional.of(account));
        given(balanceHistoryService.initAnchorAt(account)).willReturn(CREATED);
        given(balanceHistoryService.balanceAt(any(), any()))
            .willReturn(new AssetBalanceHistoryService.Split(0L, 0L));

        given(holdingRepository.findActiveByAsset(ASSET_ID)).willAnswer(inv -> holdings.stream()
            .filter(h -> h.getIsDeleted() == YNType.N).toList());
        willAnswer(inv -> {
            AssetHolding h = inv.getArgument(0);
            if (h.getRowId() == null) {
                ReflectionTestUtils.setField(h, "rowId", 500L + holdings.size());
            }
            if (!holdings.contains(h)) {
                holdings.add(h);
            }
            return h;
        }).given(holdingRepository).save(any(AssetHolding.class));
        willAnswer(inv -> {
            AssetTrade t = inv.getArgument(0);
            ReflectionTestUtils.setField(t, "rowId", (long) (trades.size() + 1));
            trades.add(t);
            return t;
        }).given(tradeRepository).save(any(AssetTrade.class));
        given(tradeRepository.findById(any())).willAnswer(inv -> {
            Long id = inv.getArgument(0);
            return trades.stream().filter(t -> id.equals(t.getRowId())).findFirst();
        });
        given(tradeRepository.findForReplay(any(), any(), any())).willAnswer(inv -> {
            Long holdingRowId = inv.getArgument(1);
            String key = inv.getArgument(2);
            return trades.stream()
                .filter(t -> t.getIsDeleted() == YNType.N)
                .filter(t -> (holdingRowId != null && holdingRowId.equals(t.getHoldingRowId()))
                    || (t.getHoldingRowId() == null && key != null && key.equals(t.getHoldingKey())))
                .sorted(Comparator.comparing(AssetTrade::getTradeDate).thenComparing(AssetTrade::getRowId))
                .toList();
        });
        willAnswer(inv -> {
            Expense e = inv.getArgument(0);
            ReflectionTestUtils.setField(e, "rowId", 900L + expenses.size());
            expenses.add(e);
            return e;
        }).given(expenseRepository).save(any(Expense.class));
        given(expenseRepository.findById(any())).willAnswer(inv -> {
            Long id = inv.getArgument(0);
            return expenses.stream().filter(e -> id.equals(e.getRowId())).findFirst();
        });
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    // === 헬퍼 ==================================================================

    private static CreateTradeCommand trade(TradeType type, String qty, long amount, LocalDateTime at) {
        return new CreateTradeCommand(USER_ID, ASSET_ID, type, HoldingType.STOCK,
            null, SAMSUNG, true, new BigDecimal(qty), amount, 0L, at, null, null);
    }

    private static CreateTradeCommand fx(TradeType type, String qty, String usd, LocalDateTime at) {
        return new CreateTradeCommand(USER_ID, ASSET_ID, type, HoldingType.STOCK, null, "AAPL", true,
            new BigDecimal(qty), null, null, at, null, null,
            "USD", new BigDecimal(usd), BigDecimal.ZERO, new BigDecimal("1400"));
    }

    private static LocalDateTime today(int hour, int minute) {
        return LocalDateTime.of(2026, 12, 3, hour, minute);
    }

    private static void assertRejected(ThrowingCallable call) {
        assertThatThrownBy(call)
            .isInstanceOf(InvalidValueException.class)
            .satisfies(e -> assertThat(((InvalidValueException) e).getErrorCode())
                .isEqualTo(DeskErrorCode.ASSET_TRADE_BEFORE_ASSET_CREATED))
            .hasMessageContaining("2026-12-03 19:13");
    }

    // === 생성 ==================================================================

    @Nested
    @DisplayName("매매 생성")
    class Create {

        @Test
        @DisplayName("QA 재현 — 19:13 에 만든 자산에 10:00 매수 · 12:00 매도 → 둘 다 400, 아무것도 안 남는다")
        void rejectsEarlierSameDay() {
            assertRejected(() -> sut.createTrade(trade(TradeType.BUY, "1", 151_000L, today(10, 0))));
            assertRejected(() -> sut.createTrade(trade(TradeType.SELL, "1", 259_500L, today(12, 0))));

            verify(tradeRepository, never()).save(any(AssetTrade.class));
            verify(balanceHistoryService, never()).recordTrade(any(), any(), anyLong(), any());
            verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
        }

        @Test
        @DisplayName("1분 이른 시각도 막는다 — 지난 날짜도")
        void rejectsOneMinuteEarlierAndPastDate() {
            assertRejected(() -> sut.createTrade(trade(TradeType.BUY, "1", 151_000L, today(19, 12))));
            assertRejected(() -> sut.createTrade(
                trade(TradeType.BUY, "1", 151_000L, LocalDateTime.of(2026, 11, 30, 10, 0))));
        }

        @Test
        @DisplayName("만든 시각과 같은 시각 · 이후 · 시각 생략(지금)은 된다")
        void allowsSameTimeAndLater() {
            sut.createTrade(trade(TradeType.BUY, "1", 151_000L, CREATED));
            sut.createTrade(trade(TradeType.BUY, "1", 151_000L, CREATED.plusSeconds(30)));
            sut.createTrade(trade(TradeType.SELL, "1", 259_500L, today(19, 20)));
            sut.createTrade(trade(TradeType.BUY, "1", 100_000L, null));

            assertThat(trades).extracting(AssetTrade::getTradeDate)
                .containsExactly(CREATED, CREATED.plusSeconds(30), today(19, 20), NOW);
        }

        @Test
        @DisplayName("달러 결제 매매도 같은 규칙 — 이르면 400(외화 줄도 안 생긴다), 이후는 된다")
        void fxSettledFollowsSameRule() {
            assertRejected(() -> sut.createTrade(fx(TradeType.BUY, "1", "100", today(10, 0))));
            assertThat(holdings).isEmpty();

            sut.createTrade(fx(TradeType.BUY, "1", "100", today(19, 20)));
            assertThat(trades).hasSize(1);
            assertThat(trades.get(0).isFxSettled()).isTrue();
        }

        @Test
        @DisplayName("기초 보유(OPENING)는 예외 — 예수금을 안 움직여 만든 시각 앞이어도 된다")
        void openingIsExempt() {
            sut.createTrade(trade(TradeType.OPENING, "10", 600_000L, LocalDateTime.of(2024, 5, 1, 9, 0)));

            assertThat(trades).hasSize(1);
            verify(balanceHistoryService, never()).recordTrade(any(), any(), anyLong(), any());
        }

        @Test
        @DisplayName("INIT 앵커가 없는 옛 자산은 막지 않는다")
        void noAnchorNoLimit() {
            given(balanceHistoryService.initAnchorAt(account)).willReturn(null);

            assertThatCode(() -> sut.createTrade(trade(TradeType.BUY, "1", 151_000L, today(10, 0))))
                .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("문구는 요청 Locale — 영어면 영어 문장에 만든 시각")
        void englishMessage() {
            LocaleContextHolder.setLocale(Locale.ENGLISH);

            assertThatThrownBy(() -> sut.createTrade(trade(TradeType.BUY, "1", 151_000L, today(10, 0))))
                .hasMessage("This asset was created at 2026-12-03 19:13. Trades before that cannot be recorded, "
                    + "so pick a trade date at or after 2026-12-03 19:13");
        }

        @Test
        @DisplayName("한국어 문구")
        void koreanMessage() {
            assertThatThrownBy(() -> sut.createTrade(trade(TradeType.BUY, "1", 151_000L, today(10, 0))))
                .hasMessage("이 자산은 2026-12-03 19:13에 만들었어요. 그보다 이른 매매는 적을 수 없으니 "
                    + "거래 일시를 2026-12-03 19:13 이후로 골라주세요");
        }
    }

    // === 미리보기 ===============================================================

    @Nested
    @DisplayName("미리보기")
    class Preview {

        @Test
        @DisplayName("이른 시각이면 저장과 같이 400 — 원화 · 달러 결제 모두")
        void rejectsEarlier() {
            assertRejected(() -> sut.previewTrade(trade(TradeType.BUY, "1", 151_000L, today(10, 0))));
            assertRejected(() -> sut.previewTrade(trade(TradeType.SELL, "1", 259_500L, today(12, 0))));
            assertRejected(() -> sut.previewTrade(fx(TradeType.BUY, "1", "100", today(10, 0))));
        }

        @Test
        @DisplayName("통과하면 가장 이른 허용 시각(= 만든 시각)을 실어 준다 — 원화 · 달러 결제 모두")
        void carriesEarliestTradeAt() {
            TradePreview krw = sut.previewTrade(trade(TradeType.BUY, "1", 151_000L, CREATED));
            TradePreview usd = sut.previewTrade(fx(TradeType.BUY, "1", "100", today(19, 20)));
            TradePreview defaultNow = sut.previewTrade(trade(TradeType.BUY, "1", 151_000L, null));

            assertThat(krw.earliestTradeAt()).isEqualTo(CREATED);
            assertThat(usd.earliestTradeAt()).isEqualTo(CREATED);
            assertThat(usd.fxCurrency()).isEqualTo("USD");
            assertThat(defaultNow.earliestTradeAt()).isEqualTo(CREATED);
        }

        @Test
        @DisplayName("기초 보유 · 앵커 없는 자산은 하한이 없다(null)")
        void noLimit() {
            assertThat(sut.previewTrade(trade(TradeType.OPENING, "10", 600_000L,
                LocalDateTime.of(2024, 5, 1, 9, 0))).earliestTradeAt()).isNull();

            given(balanceHistoryService.initAnchorAt(account)).willReturn(null);
            assertThat(sut.previewTrade(trade(TradeType.BUY, "1", 151_000L, today(10, 0)))
                .earliestTradeAt()).isNull();
        }
    }

    // === 지금 뒤 =================================================================

    @Nested
    @DisplayName("지금 뒤 시각 막기(QA 12-30 1번 — 매매 일시는 지금까지만)")
    class FutureDate {

        private void assertFuture(ThrowingCallable call) {
            assertThatThrownBy(call)
                .isInstanceOf(InvalidValueException.class)
                .satisfies(e -> assertThat(((InvalidValueException) e).getErrorCode())
                    .isEqualTo(DeskErrorCode.ASSET_TRADE_FUTURE_DATE));
        }

        @Test
        @DisplayName("내일 매매는 생성 · 미리보기 모두 400(AST_047), 아무것도 안 남는다 — 원화 · 달러 결제 · 기초 보유")
        void rejectsTomorrow() {
            LocalDateTime tomorrow = LocalDateTime.of(2026, 12, 4, 0, 0);
            assertFuture(() -> sut.createTrade(trade(TradeType.BUY, "1", 151_000L, tomorrow)));
            assertFuture(() -> sut.createTrade(fx(TradeType.BUY, "1", "100", tomorrow)));
            assertFuture(() -> sut.createTrade(trade(TradeType.OPENING, "10", 600_000L, tomorrow)));
            assertFuture(() -> sut.previewTrade(trade(TradeType.SELL, "1", 259_500L, tomorrow.plusDays(30))));

            verify(tradeRepository, never()).save(any(AssetTrade.class));
            assertThat(holdings).isEmpty();
        }

        @Test
        @DisplayName("QA 재현 — 오늘이라도 지금(19:30)보다 늦은 시각(23:06 · 19:36)은 생성 · 미리보기 모두 400")
        void rejectsLaterTimeToday() {
            assertFuture(() -> sut.createTrade(trade(TradeType.BUY, "1", 60_000L, today(23, 6))));
            assertFuture(() -> sut.createTrade(fx(TradeType.BUY, "1", "100", today(19, 36))));
            assertFuture(() -> sut.createTrade(trade(TradeType.OPENING, "10", 600_000L, today(23, 59))));
            assertFuture(() -> sut.previewTrade(trade(TradeType.BUY, "1", 60_000L, today(23, 6))));
            // 허용 오차(5분)를 1초라도 넘으면 막는다
            assertFuture(() -> sut.createTrade(trade(TradeType.BUY, "1", 60_000L, NOW.plusMinutes(5).plusSeconds(1))));

            verify(tradeRepository, never()).save(any(AssetTrade.class));
            verify(balanceHistoryService, never()).recordValuation(any(), anyLong(), any());
            assertThat(holdings).isEmpty();
        }

        @Test
        @DisplayName("기기 시계가 조금 빠르면(5분 안) 지금으로 적는다 — 미리보기도 통과")
        void clampsSlightlyFastClockToNow() {
            sut.createTrade(trade(TradeType.BUY, "1", 60_000L, NOW.plusMinutes(2)));
            sut.createTrade(fx(TradeType.BUY, "1", "100", NOW.plusMinutes(5)));
            assertThat(sut.previewTrade(trade(TradeType.BUY, "1", 60_000L, NOW.plusMinutes(5)))
                .earliestTradeAt()).isEqualTo(CREATED);

            assertThat(trades).extracting(AssetTrade::getTradeDate).containsExactly(NOW, NOW);
        }

        @Test
        @DisplayName("지금 · 지금보다 이른 시각은 그대로 적는다")
        void keepsNowAndEarlier() {
            sut.createTrade(trade(TradeType.BUY, "1", 60_000L, NOW));
            sut.createTrade(trade(TradeType.BUY, "1", 60_000L, today(19, 29)));

            assertThat(trades).extracting(AssetTrade::getTradeDate).containsExactly(NOW, today(19, 29));
        }

        @Test
        @DisplayName("문구(실물 번들) — 한국어 · 영어")
        void messages() {
            assertThat(messageResolver.getMessage(DeskErrorCode.ASSET_TRADE_FUTURE_DATE))
                .isEqualTo("거래 일시는 지금까지만 고를 수 있어요");
            LocaleContextHolder.setLocale(Locale.ENGLISH);
            assertThat(messageResolver.getMessage(DeskErrorCode.ASSET_TRADE_FUTURE_DATE))
                .isEqualTo("You can pick a trade date and time up to now.");
        }
    }

    // === 취소 ==================================================================

    @Nested
    @DisplayName("매매 취소")
    class Cancel {

        @Test
        @DisplayName("규칙 전에 들어간 옛 매매(만든 시각 앞)도 지울 수 있다")
        void deletesLegacyEarlierTrade() {
            // 규칙이 없던 때 저장된 10:00 매수 — 하한이 없는 상태로 넣는다
            given(balanceHistoryService.initAnchorAt(account)).willReturn(null);
            sut.createTrade(trade(TradeType.BUY, "1", 151_000L, today(10, 0)));
            given(balanceHistoryService.initAnchorAt(account)).willReturn(CREATED);

            assertThatCode(() -> sut.deleteTrade(1L, USER_ID)).doesNotThrowAnyException();
            assertThat(trades.get(0).getIsDeleted()).isEqualTo(YNType.Y);
            verify(balanceHistoryService).removeTrade(1L);
        }
    }
}
