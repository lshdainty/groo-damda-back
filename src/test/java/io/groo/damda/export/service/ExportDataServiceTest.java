package io.groo.damda.export.service;

import io.groo.core.time.ServiceClock;
import io.groo.core.time.UserClock;
import io.groo.core.time.UserZoneProvider;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetTransfer;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTransferRepository;
import io.groo.damda.asset.service.AssetBalanceHistoryService;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.calendar.domain.CalendarEvent;
import io.groo.damda.calendar.repository.CalendarEventRepository;
import io.groo.damda.calendar.type.CalendarEventType;
import io.groo.damda.expense.domain.Expense;
import io.groo.damda.expense.domain.ExpenseBudget;
import io.groo.damda.expense.repository.ExpenseBudgetRepository;
import io.groo.damda.expense.repository.ExpenseCategoryRepository;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.expense.type.ExpenseType;
import io.groo.damda.dataimport.service.ImportColumnMapper;
import io.groo.damda.dataimport.type.ImportField;
import io.groo.damda.dataimport.type.ImportSource;
import io.groo.damda.export.repository.ExportCountRepository;
import io.groo.damda.export.type.ExportType;
import io.groo.damda.memo.domain.Memo;
import io.groo.damda.memo.repository.MemoRepository;
import io.groo.damda.todo.domain.Todo;
import io.groo.damda.todo.repository.TodoRepository;
import io.groo.damda.todo.type.TodoPriority;
import io.groo.damda.todo.type.TodoType;
import io.groo.damda.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 내보내기 표의 <b>일시 열</b> 규칙 검증 (QA #51).
 *
 * <p>지키는 계약은 두 가지다.
 * <ol>
 *   <li>{@code [userClock]} 열(거래일·일정 시작/종료)은 <b>변환하지 않는다</b> — 이미 사용자 벽시계다.
 *       한 번 더 변환하면 자정 근처가 하루 밀린다.</li>
 *   <li>{@code [UTC]} 열(메모 생성일·할 일 완료일)만 사용자 타임존으로 바꾼다 — 같은 ZIP 안에서
 *       9시간이 어긋나던 원인.</li>
 * </ol>
 * 형식은 두 경우 모두 {@code yyyy-MM-dd HH:mm}(날짜 전용 열은 {@code yyyy-MM-dd}).
 */
@ExtendWith(MockitoExtension.class)
class ExportDataServiceTest {

    @Mock private ExpenseRepository expenseRepository;
    @Mock private ExpenseCategoryRepository expenseCategoryRepository;
    @Mock private ExpenseBudgetRepository expenseBudgetRepository;
    @Mock private AssetRepository assetRepository;
    @Mock private AssetBalanceHistoryService balanceHistoryService;
    @Mock private AssetTransferRepository assetTransferRepository;
    @Mock private MemoRepository memoRepository;
    @Mock private CalendarEventRepository calendarEventRepository;
    @Mock private TodoRepository todoRepository;
    @Mock private ExportCountRepository exportCountRepository;

    private static final long USER_ID = 7L;
    private static final LocalDate START = LocalDate.of(2026, 9, 1);
    private static final LocalDate END = LocalDate.of(2026, 9, 30);

    /** 사용자 타임존을 바꿔 가며 같은 데이터를 내보내 본다 — 값이 하드코딩이 아님을 증명하기 위해. */
    private ExportDataService sut(UserZoneProvider zoneProvider) {
        UserClock userClock = new UserClock(zoneProvider, new ServiceClock("Asia/Seoul"));
        return new ExportDataService(
            expenseRepository, expenseCategoryRepository, expenseBudgetRepository, assetRepository,
            balanceHistoryService, assetTransferRepository, memoRepository, calendarEventRepository, todoRepository, exportCountRepository, userClock);
    }

    private ExportDataService sutInSeoul() {
        return sut(rowId -> ZoneId.of("Asia/Seoul"));
    }

    private User user() {
        User u = User.createUser(null, "tester", "테스터", "tester@porest.com");
        ReflectionTestUtils.setField(u, "rowId", USER_ID);
        return u;
    }

    private Memo memo(LocalDateTime createAtUtc) {
        Memo m = Memo.createMemo(user(), "회의록", "내용", null, null, "#000000");
        ReflectionTestUtils.setField(m, "createAt", createAtUtc);
        return m;
    }

    private Todo todo(LocalDate dueDate, LocalDateTime completedAtUtc) {
        Todo t = Todo.createTodo(user(), "장보기", "우유", TodoPriority.HIGH, "생활", dueDate, TodoType.TASK);
        ReflectionTestUtils.setField(t, "completedAt", completedAtUtc);
        return t;
    }

    private Expense expense(LocalDateTime expenseDate) {
        return Expense.createExpense(user(), null, null, ExpenseType.EXPENSE, 1000L, "커피",
            expenseDate, "카페", "CARD", null, null, null, null);
    }

    private CalendarEvent event(LocalDateTime start, LocalDateTime end) {
        return CalendarEvent.createEvent(user(), "회의", "설명", CalendarEventType.WORK, null,
            start, end, null, null, "회의실", null, null);
    }

    // ── [UTC] 열: 사용자 타임존으로 변환 ──────────────────────────────
    @Nested
    @DisplayName("[UTC] 열 — toUserZone 후 출력")
    class UtcColumns {

        @Test
        @DisplayName("메모 생성일 — UTC 00:01:36.625966 → KST 09:01 (마이크로초 제거)")
        void memoCreateAtConvertedToUserZone() {
            given(memoRepository.findAllByUser(USER_ID, null))
                .willReturn(List.of(memo(LocalDateTime.of(2026, 9, 3, 0, 1, 36, 625_966_000))));

            ExportTable t = sutInSeoul().buildTable(ExportType.MEMO, USER_ID, START, END, false);

            assertThat(t.headers().get(3)).isEqualTo("생성일");
            assertThat(t.rows().get(0).get(3)).isEqualTo("2026-09-03 09:01");
        }

        @Test
        @DisplayName("할 일 완료일 — 날짜가 넘어가는 경계(UTC 09-02 15:00 → KST 09-03 00:00)")
        void todoCompletedAtCrossesDate() {
            given(todoRepository.findByUserAndDueDateBetween(USER_ID, START, END))
                .willReturn(List.of(todo(LocalDate.of(2026, 9, 3), LocalDateTime.of(2026, 9, 2, 15, 0))));

            ExportTable t = sutInSeoul().buildTable(ExportType.TODO, USER_ID, START, END, false);

            assertThat(t.headers().get(6)).isEqualTo("완료일");
            assertThat(t.rows().get(0).get(6)).isEqualTo("2026-09-03 00:00");
        }

        @Test
        @DisplayName("타임존은 사용자마다 해석된다 — UTC 사용자에게는 변환 없이 그대로")
        void conversionFollowsUserZone() {
            given(memoRepository.findAllByUser(USER_ID, null))
                .willReturn(List.of(memo(LocalDateTime.of(2026, 9, 3, 0, 1, 36, 625_966_000))));

            ExportTable t = sut(rowId -> ZoneId.of("UTC"))
                .buildTable(ExportType.MEMO, USER_ID, START, END, false);

            assertThat(t.rows().get(0).get(3)).isEqualTo("2026-09-03 00:01");
        }

        @Test
        @DisplayName("사용자 타임존을 못 구하면 서비스 기준(Asia/Seoul)으로 폴백한다")
        void fallsBackToServiceZone() {
            given(memoRepository.findAllByUser(USER_ID, null))
                .willReturn(List.of(memo(LocalDateTime.of(2026, 9, 3, 0, 1, 36, 625_966_000))));

            ExportTable t = sut(rowId -> null).buildTable(ExportType.MEMO, USER_ID, START, END, false);

            assertThat(t.rows().get(0).get(3)).isEqualTo("2026-09-03 09:01");
        }

        @Test
        @DisplayName("완료되지 않은 할 일 — 완료일은 빈 문자열")
        void nullCompletedAtIsBlank() {
            given(todoRepository.findByUserAndDueDateBetween(USER_ID, START, END))
                .willReturn(List.of(todo(LocalDate.of(2026, 9, 3), null)));

            ExportTable t = sutInSeoul().buildTable(ExportType.TODO, USER_ID, START, END, false);

            assertThat(t.rows().get(0).get(6)).isEmpty();
        }
    }

    // ── [userClock] 열: 변환하지 않고 형식만 통일 ────────────────────
    @Nested
    @DisplayName("[userClock] 열 — 변환 없이 형식만 통일")
    class WallClockColumns {

        @Test
        @DisplayName("거래일 — 벽시계 09:22 는 09:22 그대로(9시간 더 밀지 않는다), 초·나노는 잘린다")
        void expenseDateNotConverted() {
            given(expenseRepository.findByDateRange(USER_ID, START, END))
                .willReturn(List.of(expense(LocalDateTime.of(2026, 9, 3, 9, 22, 33, 500_000_000))));

            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);

            assertThat(t.headers().get(0)).isEqualTo("날짜");
            assertThat(t.rows().get(0).get(0)).isEqualTo("2026-09-03 09:22");
        }

        /**
         * 환불된 거래도 <b>행으로는 실린다</b> — 받아 간 자료가 화면과 달라지면 안 된다.
         *
         * <p>다만 합계에는 안 들어가므로 그 사실을 칸으로 알려 준다. 칸이 없으면 사용자가
         * 스프레드시트에서 직접 더했을 때 앱이 보여 준 합계와 어긋난다(설계 5절).
         */
        @Test
        @DisplayName("거래 — 환불된 행은 '환불' 칸이 Y 다")
        void refundedRowIsMarked() {
            Expense refunded = expense(LocalDateTime.of(2026, 9, 3, 9, 22));
            refunded.markRefunded(LocalDateTime.of(2026, 9, 5, 10, 0));
            given(expenseRepository.findByDateRange(USER_ID, START, END))
                // 저장소처럼 최신부터 — 표는 이체와 합치며 날짜 내림차순으로 다시 세운다
                .willReturn(List.of(refunded, expense(LocalDateTime.of(2026, 9, 2, 9, 0))));

            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);

            int refundedAt = t.headers().indexOf("환불");
            assertThat(refundedAt).isEqualTo(8);
            assertThat(t.fileRows()).hasSize(2);
            // 파일은 Y · N 그대로(가져오기 · 사용자 스프레드시트 보호), 화면용 셀은 true · false 키
            assertThat(t.fileRows().get(0).get(refundedAt)).isEqualTo("Y");
            assertThat(t.fileRows().get(1).get(refundedAt)).isEqualTo("N");
            assertThat(t.rows().get(0).get(refundedAt)).isEqualTo("true");
            assertThat(t.rows().get(1).get(refundedAt)).isEqualTo("false");
        }

        @Test
        @DisplayName("일정 시작·종료 — 벽시계 그대로, 초가 0 이어도 자릿수가 같다")
        void calendarDatesNotConverted() {
            given(calendarEventRepository.findByUserAndDateRange(anyLong(), any(), any()))
                .willReturn(List.of(event(
                    LocalDateTime.of(2026, 9, 3, 9, 0),
                    LocalDateTime.of(2026, 9, 3, 10, 30, 15))));

            ExportTable t = sutInSeoul().buildTable(ExportType.CALENDAR, USER_ID, START, END, false);

            assertThat(t.headers().get(1)).isEqualTo("시작");
            assertThat(t.headers().get(2)).isEqualTo("종료");
            assertThat(t.rows().get(0).get(1)).isEqualTo("2026-09-03 09:00");
            assertThat(t.rows().get(0).get(2)).isEqualTo("2026-09-03 10:30");
        }

        @Test
        @DisplayName("할 일 마감일 — date 컬럼이라 시:분을 만들지 않는다(yyyy-MM-dd 유지)")
        void todoDueDateStaysDateOnly() {
            given(todoRepository.findByUserAndDueDateBetween(USER_ID, START, END))
                .willReturn(List.of(todo(LocalDate.of(2026, 9, 3), null)));

            ExportTable t = sutInSeoul().buildTable(ExportType.TODO, USER_ID, START, END, false);

            assertThat(t.headers().get(5)).isEqualTo("마감일");
            assertThat(t.rows().get(0).get(5)).isEqualTo("2026-09-03");
        }
    }

    @Nested
    @DisplayName("예산 표 — 기간 폭과 무관하게 한 번만 조회한다(보안 점검 DAM-2)")
    class BudgetTable {

        private ExpenseBudget budget(int year, int month, long amount) {
            return ExpenseBudget.createBudget(user(), null, amount, year, month);
        }

        @Test
        @DisplayName("10년 기간도 저장소 조회는 1번 — 종전엔 달마다(120번) 조회했다")
        void singleQueryForWideRange() {
            given(expenseBudgetRepository.findByUser(USER_ID, null, null)).willReturn(List.of());

            sutInSeoul().buildTable(ExportType.BUDGET, USER_ID,
                LocalDate.of(2017, 1, 1), LocalDate.of(2026, 12, 31), false);

            verify(expenseBudgetRepository, times(1)).findByUser(anyLong(), any(), any());
        }

        @Test
        @DisplayName("기간 밖 달은 빼고, 이른 달부터 싣는다")
        void filtersAndSortsByMonth() {
            // 저장소는 최근 달부터 준다(year desc, month desc)
            given(expenseBudgetRepository.findByUser(USER_ID, null, null)).willReturn(List.of(
                budget(2026, 10, 400L),
                budget(2026, 9, 300L),
                budget(2026, 8, 200L),
                budget(2026, 7, 100L)));

            ExportTable t = sutInSeoul().buildTable(ExportType.BUDGET, USER_ID,
                LocalDate.of(2026, 8, 15), LocalDate.of(2026, 9, 10), false);

            assertThat(t.rows()).extracting(r -> r.get(1) + ":" + r.get(3))
                .containsExactly("8:200", "9:300");
        }
    }

    // ── 열 키: 화면이 번역하는 안정된 키 + 파일 머리는 그대로 ──────────────────
    @Nested
    @DisplayName("열 키 — 화면 번역용 키, 파일 머리 글은 바꾸지 않는다")
    class ColumnKeys {

        /** 웹 translations.csv(export:section.column.*) · 앱(amount 열) 과 맞물린 계약. */
        private static final Map<ExportType, List<String>> KEYS = Map.of(
            ExportType.EXPENSE, List.of("date", "type", "category", "asset", "amount", "description",
                "merchant", "paymentMethod", "refunded", "fee", "receivedAmount"),
            ExportType.ASSET, List.of("assetName", "type", "balance", "currency", "institution", "memo",
                "includedInTotal", "amountHidden"),
            ExportType.BUDGET, List.of("year", "month", "category", "budgetAmount"),
            ExportType.CATEGORY, List.of("categoryName", "type", "parentCategory", "sortOrder"),
            ExportType.MEMO, List.of("title", "content", "pinned", "createdAt"),
            ExportType.CALENDAR, List.of("title", "start", "end", "allDay", "type", "label", "calendar",
                "location", "description"),
            ExportType.TODO, List.of("title", "type", "status", "priority", "category", "dueDate",
                "completedAt", "content"));

        @Test
        @DisplayName("7종 모두 — 열 키가 머리 글과 같은 수 · 같은 순서이고, 한글 없는 영문 키다")
        void everyTypeHasAsciiKeysAlignedWithHeaders() {
            for (ExportType type : ExportType.values()) {
                ExportTable t = sutInSeoul().buildTable(type, USER_ID, START, END, false);

                assertThat(t.columnKeys()).as(type.name()).containsExactlyElementsOf(KEYS.get(type));
                assertThat(t.columnKeys()).as(type.name()).hasSameSizeAs(t.headers());
                assertThat(t.columnKeys()).as(type.name()).allMatch(k -> k.matches("[a-z][A-Za-z]*"));
            }
        }

        /** 셀 종류 — 화면이 셀 값을 무엇으로 번역할지. text 는 그대로 그린다. */
        private static final Map<ExportType, List<String>> KINDS = Map.of(
            ExportType.EXPENSE, List.of("text", "expenseType", "text", "text", "text", "text",
                "text", "paymentMethod", "boolean", "text", "text"),
            ExportType.ASSET, List.of("text", "assetType", "text", "text", "text", "text",
                "boolean", "boolean"),
            ExportType.BUDGET, List.of("text", "text", "text", "text"),
            ExportType.CATEGORY, List.of("text", "expenseType", "text", "text"),
            ExportType.MEMO, List.of("text", "text", "boolean", "text"),
            ExportType.CALENDAR, List.of("text", "text", "text", "boolean", "eventType", "text", "text",
                "text", "text"),
            ExportType.TODO, List.of("text", "todoType", "todoStatus", "todoPriority", "text", "text",
                "text", "text"));

        @Test
        @DisplayName("7종 모두 — 셀 종류가 열마다 정해져 있다(예/아니오 · 유형 · 상태 · 우선순위 · 결제수단)")
        void everyTypeHasCellKinds() {
            for (ExportType type : ExportType.values()) {
                ExportTable t = sutInSeoul().buildTable(type, USER_ID, START, END, false);

                assertThat(t.columns()).as(type.name())
                    .extracting(c -> c.kind().wire())
                    .containsExactlyElementsOf(KINDS.get(type));
            }
        }

        @Test
        @DisplayName("엑셀 숫자 칸 열 — 금액 · 잔액 · 예산액은 AMOUNT, 연도 · 월 · 정렬순서는 NUMBER, 나머지는 글/키")
        void numberColumnsAreMarkedForExcel() {
            Map<ExportType, Map<String, ExportCellKind>> numeric = Map.of(
                ExportType.EXPENSE, Map.of("amount", ExportCellKind.AMOUNT, "fee", ExportCellKind.AMOUNT,
                    "receivedAmount", ExportCellKind.AMOUNT),
                ExportType.ASSET, Map.of("balance", ExportCellKind.AMOUNT),
                ExportType.BUDGET, Map.of("year", ExportCellKind.NUMBER, "month", ExportCellKind.NUMBER,
                    "budgetAmount", ExportCellKind.AMOUNT),
                ExportType.CATEGORY, Map.of("sortOrder", ExportCellKind.NUMBER));
            for (ExportType type : ExportType.values()) {
                ExportTable t = sutInSeoul().buildTable(type, USER_ID, START, END, false);
                Map<String, ExportCellKind> expected = numeric.getOrDefault(type, Map.of());
                for (ExportColumn c : t.columns()) {
                    if (expected.containsKey(c.key())) {
                        assertThat(c.kind()).as(type + "." + c.key()).isEqualTo(expected.get(c.key()));
                    } else {
                        assertThat(c.kind().excelFormat()).as(type + "." + c.key()).isNull();
                    }
                }
            }
        }

        @Test
        @DisplayName("셀은 안정 키(true · false · enum 이름), 파일은 예 · 아니오 그대로 — 메모 고정 · 일정 종일 · 할 일 enum")
        void cellsAreKeysWhileFileKeepsText() {
            given(memoRepository.findAllByUser(USER_ID, null))
                .willReturn(List.of(memo(LocalDateTime.of(2026, 9, 3, 0, 0))));
            given(calendarEventRepository.findByUserAndDateRange(anyLong(), any(), any()))
                .willReturn(List.of(event(LocalDateTime.of(2026, 9, 3, 9, 0), LocalDateTime.of(2026, 9, 3, 10, 0))));
            given(todoRepository.findByUserAndDueDateBetween(USER_ID, START, END))
                .willReturn(List.of(todo(LocalDate.of(2026, 9, 3), null)));
            given(expenseRepository.findByDateRange(USER_ID, START, END))
                .willReturn(List.of(expense(LocalDateTime.of(2026, 9, 3, 9, 0))));

            ExportTable memo = sutInSeoul().buildTable(ExportType.MEMO, USER_ID, START, END, false);
            assertThat(memo.rows().get(0).get(2)).isEqualTo("false");
            assertThat(memo.fileRows().get(0).get(2)).isEqualTo("아니오");

            ExportTable cal = sutInSeoul().buildTable(ExportType.CALENDAR, USER_ID, START, END, false);
            assertThat(cal.rows().get(0).get(3)).isIn("true", "false");
            assertThat(cal.fileRows().get(0).get(3)).isIn("예", "아니오");
            assertThat(cal.rows().get(0).get(4)).isEqualTo("WORK");
            assertThat(cal.fileRows().get(0).get(4)).isEqualTo("WORK");

            ExportTable todo = sutInSeoul().buildTable(ExportType.TODO, USER_ID, START, END, false);
            assertThat(todo.rows().get(0).subList(1, 4)).containsExactly("TASK", "PENDING", "HIGH");
            assertThat(todo.fileRows().get(0).subList(1, 4)).containsExactly("TASK", "PENDING", "HIGH");

            ExportTable exp = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);
            assertThat(exp.rows().get(0).get(1)).isEqualTo("EXPENSE");
            assertThat(exp.rows().get(0).get(7)).isEqualTo("CARD");
            assertThat(exp.fileRows().get(0)).containsExactly(
                "2026-09-03 09:00", "EXPENSE", "", "", "1000", "커피", "카페", "CARD", "N", "", "");
        }

        @Test
        @DisplayName("거래 파일 머리는 한국어 그대로 — 담다 백업 가져오기(POREST)가 이 글로 열을 찾는다")
        void expenseFileHeadersStayKorean() {
            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);

            assertThat(t.headers()).containsExactly("날짜", "유형", "카테고리", "자산", "금액", "설명",
                "거래처", "결제수단", "환불", "수수료", "받는 금액");
        }

        @Test
        @DisplayName("새 두 머리(수수료 · 받는 금액)는 담다 백업 가져오기가 어느 필드에도 잇지 않는다 — 금액은 '금액' 그대로")
        void newHeadersDoNotStealImportFields() {
            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);

            var mapping = ImportColumnMapper.suggest(ImportSource.POREST, t.headers());

            // '받은 금액' 같은 머리면 동의어(입금 · 받은금액)로 AMOUNT_IN 이 잡혀 단일 금액 매핑이 버려진다
            assertThat(mapping).doesNotContainKeys(ImportField.AMOUNT_IN, ImportField.AMOUNT_OUT);
            assertThat(mapping.get(ImportField.AMOUNT)).isEqualTo(t.headers().indexOf("금액"));
            assertThat(mapping.values()).doesNotContain(
                t.headers().indexOf("수수료"), t.headers().indexOf("받는 금액"));
            // 옛 파일(두 열 없음)과 같은 매핑
            var old = ImportColumnMapper.suggest(ImportSource.POREST, t.headers().subList(0, 9));
            assertThat(mapping).isEqualTo(old);
        }
    }

    // ── 자산 잔액: 화면과 같은 이력 집계, 한 번에 (QA 12-25 F1) ─────────────────
    @Nested
    @DisplayName("자산 · 계좌 잔액 — 목록 화면과 같은 이력 집계를 싣는다")
    class AssetBalance {

        private Asset asset(long rowId, String name, AssetType type) {
            Asset a = Asset.createAsset(user(), name, type, 0L, "KRW", null, null, null, null, 0,
                io.groo.core.type.YNType.Y, null, null, null, null);
            ReflectionTestUtils.setField(a, "rowId", rowId);
            return a;
        }

        @Test
        @DisplayName("마이너스 통장 음수 · 일반 통장 · 집계 없는 자산(0) — 자산 수와 무관하게 집계 1회")
        void balancesComeFromHistoryAggregateInOneCall() {
            Asset overdraft = asset(1L, "QA마통", AssetType.BANK_ACCOUNT);
            Asset bank = asset(2L, "QA통장2", AssetType.BANK_ACCOUNT);
            Asset empty = asset(3L, "새 지갑", AssetType.CASH);
            given(assetRepository.findByUser(USER_ID)).willReturn(List.of(overdraft, bank, empty));
            given(balanceHistoryService.balancesAt(any(), any())).willReturn(Map.of(
                1L, new AssetBalanceHistoryService.Split(-997_000L, 0L),
                2L, new AssetBalanceHistoryService.Split(5_000L, 650L)));

            ExportTable t = sutInSeoul().buildTable(ExportType.ASSET, USER_ID, START, END, false);

            assertThat(t.rows()).extracting(r -> r.get(0) + ":" + r.get(2))
                .containsExactly("QA마통:-997000", "QA통장2:5650", "새 지갑:0");
            verify(balanceHistoryService, times(1)).balancesAt(any(), any());
        }

        @Test
        @DisplayName("가리기를 켜면 잔액은 **** — 집계값이 있어도 싣지 않는다")
        void maskHidesBalance() {
            given(assetRepository.findByUser(USER_ID)).willReturn(List.of(asset(1L, "QA마통", AssetType.BANK_ACCOUNT)));
            given(balanceHistoryService.balancesAt(any(), any())).willReturn(Map.of(
                1L, new AssetBalanceHistoryService.Split(-997_000L, 0L)));

            ExportTable t = sutInSeoul().buildTable(ExportType.ASSET, USER_ID, START, END, true);

            assertThat(t.rows().get(0).get(2)).isEqualTo("****");
        }
    }

    // ── 거래 내역의 이체 줄 (QA 12-25 W1 판단 4 — 사용자 결정: 이체도 싣는다) ─────────────
    @Nested
    @DisplayName("거래 내역 — 이체도 같은 열 구성으로 싣는다")
    class TransferRows {

        private Asset account(long rowId, String name) {
            Asset a = Asset.createAsset(user(), name, AssetType.BANK_ACCOUNT, 0L, "KRW", null, null, null, null, 0,
                io.groo.core.type.YNType.Y, null, null, null, null);
            ReflectionTestUtils.setField(a, "rowId", rowId);
            return a;
        }

        private AssetTransfer transfer(LocalDateTime at, long amount) {
            return AssetTransfer.createTransfer(user(), account(1L, "월급통장"), account(2L, "생활비통장"),
                amount, 500L, 0L, "생활비", at);
        }

        @Test
        @DisplayName("이체 줄 — 유형 TRANSFER · 자산 \"보낸 → 받은\" · 보낸 금액, 이체에 없는 칸은 비운다")
        void transferRowUsesExpenseColumns() {
            given(assetTransferRepository.findByUser(USER_ID, START, END))
                .willReturn(List.of(transfer(LocalDateTime.of(2026, 9, 5, 9, 30), 200_000L)));

            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);

            assertThat(t.rows()).containsExactly(List.of(
                "2026-09-05 09:30", "TRANSFER", "", "월급통장 → 생활비통장", "200000", "생활비", "", "", "",
                "500", ""));
            // 파일 글도 같다 — 환불 칸은 Y/N 이 아니라 빈칸, 유형은 키 그대로(가져오기는 이체를 건너뜀으로 센다)
            assertThat(t.fileRows().get(0).get(1)).isEqualTo("TRANSFER");
            assertThat(t.fileRows().get(0).get(8)).isEmpty();
        }

        @Test
        @DisplayName("수수료 0 은 빈칸, 통화가 다른 이체는 받는 금액(받는 계좌 통화)을 싣는다")
        void feeAndReceivedAmount() {
            AssetTransfer noFee = AssetTransfer.createTransfer(user(), account(1L, "월급통장"),
                account(2L, "생활비통장"), 10_000L, 0L, 0L, "", LocalDateTime.of(2026, 9, 6, 9, 0));
            AssetTransfer fx = transfer(LocalDateTime.of(2026, 9, 5, 9, 30), 1_300_000L);
            ReflectionTestUtils.setField(fx, "toAmount", 1_000L);
            given(assetTransferRepository.findByUser(USER_ID, START, END)).willReturn(List.of(noFee, fx));

            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);
            int fee = t.columnKeys().indexOf("fee");
            int received = t.columnKeys().indexOf("receivedAmount");

            assertThat(t.rows().get(0).get(fee)).isEmpty();
            assertThat(t.rows().get(0).get(received)).isEmpty();
            assertThat(t.rows().get(1).get(fee)).isEqualTo("500");
            assertThat(t.rows().get(1).get(received)).isEqualTo("1000");
            assertThat(t.columns().get(fee).kind()).isEqualTo(ExportCellKind.AMOUNT);
            assertThat(t.columns().get(received).kind()).isEqualTo(ExportCellKind.AMOUNT);
        }

        @Test
        @DisplayName("거래와 이체를 날짜 내림차순으로 합친다")
        void mergesByDateDesc() {
            given(expenseRepository.findByDateRange(USER_ID, START, END)).willReturn(List.of(
                expense(LocalDateTime.of(2026, 9, 20, 12, 0)),
                expense(LocalDateTime.of(2026, 9, 3, 8, 0))));
            given(assetTransferRepository.findByUser(USER_ID, START, END)).willReturn(List.of(
                transfer(LocalDateTime.of(2026, 9, 10, 9, 0), 1L)));

            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, false);

            assertThat(t.rows()).extracting(r -> r.get(0) + " " + r.get(1)).containsExactly(
                "2026-09-20 12:00 EXPENSE", "2026-09-10 09:00 TRANSFER", "2026-09-03 08:00 EXPENSE");
        }

        @Test
        @DisplayName("가리기를 켜면 이체 금액도 ****")
        void maskHidesTransferAmount() {
            given(assetTransferRepository.findByUser(USER_ID, START, END))
                .willReturn(List.of(transfer(LocalDateTime.of(2026, 9, 5, 9, 30), 200_000L)));

            ExportTable t = sutInSeoul().buildTable(ExportType.EXPENSE, USER_ID, START, END, true);

            assertThat(t.rows().get(0).get(4)).isEqualTo("****");
            // 수수료 · 받는 금액도 금융 금액이라 함께 가린다(빈칸은 빈칸 그대로)
            assertThat(t.rows().get(0).get(9)).isEqualTo("****");
            assertThat(t.rows().get(0).get(10)).isEmpty();
        }

        @Test
        @DisplayName("건수 = 거래 + 이체")
        void countIncludesTransfers() {
            given(exportCountRepository.countExpense(USER_ID, START, END)).willReturn(3L);
            given(exportCountRepository.countTransfer(USER_ID, START, END)).willReturn(2L);

            assertThat(sutInSeoul().count(ExportType.EXPENSE, USER_ID, START, END)).isEqualTo(5L);
        }
    }
}
