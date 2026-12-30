package io.groo.damda.export.service;

import io.groo.damda.common.exception.DeskErrorCode;

import io.groo.core.exception.InvalidValueException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.groo.damda.dataimport.service.FileParser;
import io.groo.damda.dataimport.service.ImportColumnMapper;
import io.groo.damda.dataimport.service.ParsedFile;
import io.groo.damda.dataimport.service.StandardRow;
import io.groo.damda.dataimport.type.ImportSource;
import io.groo.damda.export.controller.dto.ExportApiDto;
import io.groo.damda.export.type.ExportFormat;
import io.groo.damda.export.type.ExportPeriod;
import io.groo.damda.export.type.ExportType;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import io.groo.core.time.ServiceClock;
import io.groo.core.time.UserClock;

/**
 * 데이터 내보내기 오케스트레이션 단위 테스트.
 *
 * <p>{@link PeriodResolver}·{@link ExportDataService} 는 mock — 기간 해석/데이터 조회는 신뢰하고,
 * {@link ExportServiceImpl} 의 책임(타입 dedup·선언순 정렬, 파일명/Content-Type 계산,
 * 형식별 분기[CSV/JSON/Excel], 다종 ZIP 패키징, 미리보기 상한, 소유권 userRowId·mask 전달)만 검증한다.
 *
 * <p>{@link ExportFileWriter} 는 static 유틸이라 실제로 실행된다 → writeExport 는 실제 CSV/JSON/xlsx
 * 바이트를 만들어 되읽어 값·이스케이프·구조를 확인한다(입력과 독립된 기대값으로 assert).
 */
@ExtendWith(MockitoExtension.class)
class ExportServiceImplTest {

    @Mock private PeriodResolver periodResolver;
    @Mock private ExportDataService dataService;
    // 날짜 판정은 실제 동작이 필요 — mock 이면 null 이 흘러 파일명 기간이 비어버린다
    @Spy private UserClock userClock = new UserClock(rowId -> null, new ServiceClock("Asia/Seoul"));

    @InjectMocks private ExportServiceImpl sut;

    private static final long USER_ID = 7L;
    private static final LocalDate START = LocalDate.of(2026, 6, 1);
    private static final LocalDate END = LocalDate.of(2026, 6, 30);
    private static final PeriodResolver.DateRange RANGE = new PeriodResolver.DateRange(START, END);
    private static final String RANGE_PART = "2026-06-01_2026-06-30";

    /** 기간 해석은 별도 검증 대상(PeriodResolver 책임) → 고정 범위로 스텁. */
    private void givenResolvedRange() {
        given(periodResolver.resolve(any(), any(), any(), any())).willReturn(RANGE);
    }

    private ExportApiDto.ExportRequest exportReq(ExportFormat format, boolean mask, ExportType... types) {
        return new ExportApiDto.ExportRequest(format, ExportPeriod.THIS_MONTH, null, null, List.of(types), mask);
    }

    private ExportApiDto.CountRequest countReq(ExportType... types) {
        return new ExportApiDto.CountRequest(ExportPeriod.THIS_MONTH, null, null, List.of(types));
    }

    private ExportApiDto.PreviewRequest previewReq(ExportType... types) {
        return previewReq(false, types);
    }

    private ExportApiDto.PreviewRequest previewReq(boolean mask, ExportType... types) {
        return new ExportApiDto.PreviewRequest(ExportPeriod.THIS_MONTH, null, null, List.of(types), mask);
    }

    private ExportTable table(ExportType type, List<String> headers, List<List<String>> rows) {
        // 파일 writer 검증용 — 키는 머리 글 그대로 둔다(키 계약은 ExportDataServiceTest.ColumnKeys)
        return new ExportTable(type,
            headers.stream().map(h -> new ExportColumn(h, h, ExportCellKind.TEXT)).toList(), rows);
    }

    // ── describe: 파일명/Content-Type 계산(데이터 조회 없음) ─────────────────────
    @Nested
    @DisplayName("describe")
    class Describe {

        @Test
        @DisplayName("단일 CSV — groo-<slug>-<기간>.csv + text/csv")
        void singleCsv() {
            givenResolvedRange();
            var d = sut.describe(exportReq(ExportFormat.CSV, false, ExportType.EXPENSE), USER_ID);
            assertThat(d.filename()).isEqualTo("groo-expense-" + RANGE_PART + ".csv");
            assertThat(d.contentType()).isEqualTo("text/csv; charset=UTF-8");
        }

        @Test
        @DisplayName("단일 EXCEL — .xlsx + 스프레드시트 Content-Type")
        void singleExcel() {
            givenResolvedRange();
            var d = sut.describe(exportReq(ExportFormat.EXCEL, false, ExportType.EXPENSE), USER_ID);
            assertThat(d.filename()).isEqualTo("groo-expense-" + RANGE_PART + ".xlsx");
            assertThat(d.contentType())
                .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        }

        @Test
        @DisplayName("다종 CSV — 종류별 파일을 ZIP 으로: groo-export-<기간>.zip + application/zip")
        void multiCsvZips() {
            givenResolvedRange();
            var d = sut.describe(exportReq(ExportFormat.CSV, false, ExportType.EXPENSE, ExportType.TODO), USER_ID);
            assertThat(d.filename()).isEqualTo("groo-export-" + RANGE_PART + ".zip");
            assertThat(d.contentType()).isEqualTo("application/zip");
        }

        @Test
        @DisplayName("다종 JSON — ZIP")
        void multiJsonZips() {
            givenResolvedRange();
            var d = sut.describe(exportReq(ExportFormat.JSON, false, ExportType.EXPENSE, ExportType.MEMO), USER_ID);
            assertThat(d.filename()).isEqualTo("groo-export-" + RANGE_PART + ".zip");
            assertThat(d.contentType()).isEqualTo("application/zip");
        }

        @Test
        @DisplayName("다종 EXCEL — ZIP 안 씀(한 워크북 시트 분리): groo-export-<기간>.xlsx")
        void multiExcelNeverZips() {
            givenResolvedRange();
            var d = sut.describe(exportReq(ExportFormat.EXCEL, false, ExportType.EXPENSE, ExportType.TODO), USER_ID);
            assertThat(d.filename()).isEqualTo("groo-export-" + RANGE_PART + ".xlsx");
            assertThat(d.contentType())
                .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        }

        @Test
        @DisplayName("같은 종류 중복 선택은 1종으로 축약 → 단일 파일명(ZIP 아님)")
        void dedupCollapsesToSingle() {
            givenResolvedRange();
            var d = sut.describe(exportReq(ExportFormat.CSV, false, ExportType.EXPENSE, ExportType.EXPENSE), USER_ID);
            assertThat(d.filename()).isEqualTo("groo-expense-" + RANGE_PART + ".csv");
            assertThat(d.contentType()).isEqualTo("text/csv; charset=UTF-8");
        }

        @Test
        @DisplayName("헤더 계산은 데이터를 조회하지 않는다(dataService 미접근)")
        void doesNotQueryData() {
            givenResolvedRange();
            sut.describe(exportReq(ExportFormat.CSV, false, ExportType.EXPENSE), USER_ID);
            verifyNoInteractions(dataService);
        }
    }

    // ── counts: 종별 건수(정렬·dedup·소유권) ─────────────────────────────────
    @Nested
    @DisplayName("counts")
    class Counts {

        @Test
        @DisplayName("선언 순서로 정렬해 종별 건수를 매핑하고 호출자 userRowId 를 그대로 위임한다")
        void ordersMapsAndForwardsOwnership() {
            givenResolvedRange();
            given(dataService.count(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END))).willReturn(3L);
            given(dataService.count(eq(ExportType.TODO), eq(USER_ID), eq(START), eq(END))).willReturn(5L);

            // 요청은 [TODO, EXPENSE] 지만 선언 순서(EXPENSE→TODO)로 정렬돼 나와야 한다.
            var res = sut.counts(countReq(ExportType.TODO, ExportType.EXPENSE), USER_ID);

            assertThat(res.counts()).containsExactly(
                new ExportApiDto.TypeCount("expense", 3L),
                new ExportApiDto.TypeCount("todo", 5L));
            // 소유권: 남의 데이터 조회 방지 — 조회 계층에 호출자 userRowId 를 그대로 전달.
            verify(dataService).count(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END));
            verify(dataService).count(eq(ExportType.TODO), eq(USER_ID), eq(START), eq(END));
        }

        @Test
        @DisplayName("중복 종류는 한 번만 집계한다(dedup)")
        void dedups() {
            givenResolvedRange();
            given(dataService.count(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END))).willReturn(3L);
            given(dataService.count(eq(ExportType.TODO), eq(USER_ID), eq(START), eq(END))).willReturn(5L);

            var res = sut.counts(countReq(ExportType.EXPENSE, ExportType.EXPENSE, ExportType.TODO), USER_ID);

            assertThat(res.counts()).containsExactly(
                new ExportApiDto.TypeCount("expense", 3L),
                new ExportApiDto.TypeCount("todo", 5L));
        }
    }

    // ── preview: 종별 상위 N행 + 총건수 ─────────────────────────────────────
    @Nested
    @DisplayName("preview")
    class Preview {

        @Test
        @DisplayName("상위 10행으로 자르고 총건수는 원본 크기, 가리기 끔이면 mask=false 로 조회하며 userRowId 위임")
        void truncatesToLimit() {
            givenResolvedRange();
            List<List<String>> rows = new ArrayList<>();
            for (int i = 0; i < 12; i++) rows.add(List.of("r" + i));
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(new ExportTable(ExportType.EXPENSE,
                    List.of(new ExportColumn("date", "날짜", ExportCellKind.TEXT)), rows));

            var res = sut.preview(previewReq(ExportType.EXPENSE), USER_ID);

            assertThat(res.tables()).hasSize(1);
            var pt = res.tables().get(0);
            assertThat(pt.type()).isEqualTo("expense");
            // 화면은 type(slug) · columns(키) 로 번역한다 — 머리 글(날짜)은 파일에만 쓴다
            assertThat(pt.columns()).containsExactly(new ExportApiDto.PreviewColumn("date", "text"));
            assertThat(pt.rows()).hasSize(10);
            assertThat(pt.rows().get(0)).containsExactly("r0");
            assertThat(pt.rows().get(9)).containsExactly("r9");
            assertThat(pt.totalCount()).isEqualTo(12);
            // 가리기를 끄면 원본 조회, 소유권은 userRowId 로 격리한다.
            verify(dataService).buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false));
        }

        @Test
        @DisplayName("가리기 켬 — 미리보기도 파일과 같은 표(mask=true)를 써서 파일과 같은 칸이 가려진다(QA 12-30 3)")
        void maskedPreviewMatchesFile() throws Exception {
            givenResolvedRange();
            ExportTable masked = new ExportTable(ExportType.EXPENSE, List.of(
                new ExportColumn("date", "날짜", ExportCellKind.TEXT),
                new ExportColumn("amount", "금액", ExportCellKind.AMOUNT),
                new ExportColumn("fee", "수수료", ExportCellKind.AMOUNT),
                new ExportColumn("receivedAmount", "받는 금액", ExportCellKind.AMOUNT)),
                List.of(List.of("2026-09-05 09:30", "****", "****", "****")));
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(true)))
                .willReturn(masked);

            var pt = sut.preview(previewReq(true, ExportType.EXPENSE), USER_ID).tables().get(0);
            ByteArrayOutputStream json = new ByteArrayOutputStream();
            sut.writeExport(json, exportReq(ExportFormat.JSON, true, ExportType.EXPENSE), USER_ID);
            JsonNode file = new ObjectMapper().readTree(json.toByteArray()).get(0);

            assertThat(pt.rows().get(0)).containsExactly("2026-09-05 09:30", "****", "****", "****");
            // 파일과 미리보기가 같은 값 — 같은 표 한 경로에서 나온다
            assertThat(pt.rows().get(0)).containsExactly(
                file.get("날짜").asText(), file.get("금액").asText(), file.get("수수료").asText(),
                file.get("받는 금액").asText());
            verify(dataService, never()).buildTable(any(), any(), any(), any(), eq(false));
        }

        @Test
        @DisplayName("행 수가 상한 미만이면 전부 반환하고 총건수와 일치")
        void fewerThanLimit() {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.MEMO), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.MEMO, List.of("제목"),
                    List.of(List.of("a"), List.of("b"), List.of("c"))));

            var res = sut.preview(previewReq(ExportType.MEMO), USER_ID);

            var pt = res.tables().get(0);
            assertThat(pt.rows()).hasSize(3);
            assertThat(pt.totalCount()).isEqualTo(3);
        }

        @Test
        @DisplayName("빈 데이터 — 미리보기 행 없음, 총건수 0")
        void emptyData() {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.ASSET), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.ASSET, List.of("자산명"), List.of()));

            var res = sut.preview(previewReq(ExportType.ASSET), USER_ID);

            var pt = res.tables().get(0);
            assertThat(pt.rows()).isEmpty();
            assertThat(pt.totalCount()).isZero();
        }
    }

    // ── 셀 키 ↔ 파일 글: 화면은 키, 파일은 예 · 아니오 · Y · N 그대로 ─────────────
    @Nested
    @DisplayName("셀 키와 파일 글")
    class CellKeys {

        private ExportTable keyed(ExportType type) {
            return new ExportTable(type, List.of(
                new ExportColumn("includedInTotal", "총자산 포함", ExportCellKind.YES_NO),
                new ExportColumn("refunded", "환불", ExportCellKind.Y_N),
                new ExportColumn("type", "유형", ExportCellKind.ASSET_TYPE)),
                List.of(List.of("true", "false", "CREDIT_CARD"), List.of("false", "true", "LOAN")));
        }

        @Test
        @DisplayName("미리보기 — 셀은 키 그대로, 열마다 셀 종류(boolean · assetType)를 함께 준다")
        void previewSendsKeysWithKinds() {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.ASSET), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(keyed(ExportType.ASSET));

            var pt = sut.preview(previewReq(ExportType.ASSET), USER_ID).tables().get(0);

            assertThat(pt.columns()).containsExactly(
                new ExportApiDto.PreviewColumn("includedInTotal", "boolean"),
                new ExportApiDto.PreviewColumn("refunded", "boolean"),
                new ExportApiDto.PreviewColumn("type", "assetType"));
            assertThat(pt.rows().get(0)).containsExactly("true", "false", "CREDIT_CARD");
        }

        @Test
        @DisplayName("CSV · JSON · Excel 파일 — 예 · 아니오 · Y · N · enum 이름 그대로(내보내기 형식 불변)")
        void filesKeepTextForEveryFormat() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.ASSET), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(keyed(ExportType.ASSET));

            ByteArrayOutputStream csvOut = new ByteArrayOutputStream();
            sut.writeExport(csvOut, exportReq(ExportFormat.CSV, false, ExportType.ASSET), USER_ID);
            assertThat(csvOut.toString(StandardCharsets.UTF_8)).isEqualTo(
                "\uFEFF"
                + "\"총자산 포함\",\"환불\",\"유형\"\r\n"
                + "\"예\",\"N\",\"CREDIT_CARD\"\r\n"
                + "\"아니오\",\"Y\",\"LOAN\"\r\n");

            ByteArrayOutputStream jsonOut = new ByteArrayOutputStream();
            sut.writeExport(jsonOut, exportReq(ExportFormat.JSON, false, ExportType.ASSET), USER_ID);
            JsonNode json = new ObjectMapper().readTree(jsonOut.toByteArray());
            assertThat(json.get(0).get("총자산 포함").asText()).isEqualTo("예");
            assertThat(json.get(0).get("환불").asText()).isEqualTo("N");
            assertThat(json.get(1).get("유형").asText()).isEqualTo("LOAN");

            ByteArrayOutputStream xlsxOut = new ByteArrayOutputStream();
            sut.writeExport(xlsxOut, exportReq(ExportFormat.EXCEL, false, ExportType.ASSET), USER_ID);
            try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(xlsxOut.toByteArray()))) {
                Sheet sheet = wb.getSheetAt(0);
                assertThat(sheet.getSheetName()).isEqualTo("자산·계좌");
                Row r1 = sheet.getRow(1);
                assertThat(r1.getCell(0).getStringCellValue()).isEqualTo("예");
                assertThat(r1.getCell(1).getStringCellValue()).isEqualTo("N");
                assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("아니오");
            }
        }
    }

    // ── Excel 숫자 칸: 금액 · 셈 수 열만, 가린 칸 · 날짜는 글 칸 ──────────────────
    @Nested
    @DisplayName("Excel 숫자 칸")
    class ExcelNumberCells {

        private ExportTable numberTable() {
            return new ExportTable(ExportType.EXPENSE, List.of(
                new ExportColumn("date", "날짜", ExportCellKind.TEXT),
                new ExportColumn("type", "유형", ExportCellKind.EXPENSE_TYPE),
                new ExportColumn("amount", "금액", ExportCellKind.AMOUNT),
                new ExportColumn("year", "연도", ExportCellKind.NUMBER),
                new ExportColumn("description", "설명", ExportCellKind.TEXT)),
                List.of(
                    List.of("2026-09-03 09:30", "EXPENSE", "-997000", "2026", "1000"),
                    List.of("2026-09-04 10:00", "INCOME", "12.50", "9", "메모"),
                    List.of("2026-09-05 11:00", "EXPENSE", "****", "", ""),
                    List.of("2026-09-06 12:00", "EXPENSE", "1234567890123456.78", "1", "")));
        }

        private Workbook export(ExportTable t) throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(t);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.EXCEL, false, ExportType.EXPENSE), USER_ID);
            return WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()));
        }

        @Test
        @DisplayName("금액은 쉼표 숫자 칸, 연도는 쉼표 없는 숫자 칸 — 날짜 · 글 · 유형은 글 칸")
        void amountAndCountColumnsAreNumbers() throws Exception {
            try (Workbook wb = export(numberTable())) {
                Row r1 = wb.getSheetAt(0).getRow(1);
                assertThat(r1.getCell(0).getCellType()).isEqualTo(CellType.STRING);
                assertThat(r1.getCell(0).getStringCellValue()).isEqualTo("2026-09-03 09:30");
                assertThat(r1.getCell(1).getCellType()).isEqualTo(CellType.STRING);
                assertThat(r1.getCell(2).getCellType()).isEqualTo(CellType.NUMERIC);
                assertThat(r1.getCell(2).getNumericCellValue()).isEqualTo(-997000d);
                assertThat(r1.getCell(2).getCellStyle().getDataFormatString()).isEqualTo("#,##0");
                assertThat(r1.getCell(3).getCellType()).isEqualTo(CellType.NUMERIC);
                assertThat(r1.getCell(3).getNumericCellValue()).isEqualTo(2026d);
                assertThat(r1.getCell(3).getCellStyle().getDataFormatString()).isEqualTo("0");
                // 숫자처럼 보여도 글 열(설명)은 글 칸 그대로
                assertThat(r1.getCell(4).getCellType()).isEqualTo(CellType.STRING);
                assertThat(r1.getCell(4).getStringCellValue()).isEqualTo("1000");
            }
        }

        @Test
        @DisplayName("소수는 실제 자릿수만큼 서식(12.50 → 12.5, #,##0.0)")
        void decimalsKeepTheirDigits() throws Exception {
            try (Workbook wb = export(numberTable())) {
                Row r2 = wb.getSheetAt(0).getRow(2);
                assertThat(r2.getCell(2).getCellType()).isEqualTo(CellType.NUMERIC);
                assertThat(r2.getCell(2).getNumericCellValue()).isEqualTo(12.5d);
                assertThat(r2.getCell(2).getCellStyle().getDataFormatString()).isEqualTo("#,##0.0");
            }
        }

        @Test
        @DisplayName("가린 금액(****) · 빈 값은 글 칸, 엑셀 15자리를 넘는 값은 정밀도를 지키려 글 칸")
        void maskedBlankAndTooPreciseStayText() throws Exception {
            try (Workbook wb = export(numberTable())) {
                Sheet sheet = wb.getSheetAt(0);
                assertThat(sheet.getRow(3).getCell(2).getCellType()).isEqualTo(CellType.STRING);
                assertThat(sheet.getRow(3).getCell(2).getStringCellValue()).isEqualTo("****");
                assertThat(sheet.getRow(3).getCell(3).getCellType()).isEqualTo(CellType.STRING);
                assertThat(sheet.getRow(3).getCell(3).getStringCellValue()).isEmpty();
                assertThat(sheet.getRow(4).getCell(2).getCellType()).isEqualTo(CellType.STRING);
                assertThat(sheet.getRow(4).getCell(2).getStringCellValue()).isEqualTo("1234567890123456.78");
            }
        }

        @Test
        @DisplayName("CSV · JSON 은 그대로 — 숫자 칸은 엑셀만")
        void csvAndJsonUnchanged() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(numberTable());
            ByteArrayOutputStream csv = new ByteArrayOutputStream();
            sut.writeExport(csv, exportReq(ExportFormat.CSV, false, ExportType.EXPENSE), USER_ID);
            assertThat(csv.toString(StandardCharsets.UTF_8))
                .contains("\"2026-09-03 09:30\",\"EXPENSE\",\"-997000\",\"2026\",\"1000\"")
                .contains("\"12.50\"");

            ByteArrayOutputStream json = new ByteArrayOutputStream();
            sut.writeExport(json, exportReq(ExportFormat.JSON, false, ExportType.EXPENSE), USER_ID);
            JsonNode root = new ObjectMapper().readTree(json.toByteArray());
            assertThat(root.get(0).get("금액").isTextual()).isTrue();
            assertThat(root.get(0).get("금액").asText()).isEqualTo("-997000");
        }

        @Test
        @DisplayName("내보낸 xlsx 재업로드 왕복 — 숫자 칸 금액 · 글 칸 날짜를 가져오기가 그대로 읽는다")
        void excelNumbersSurviveImportRoundTrip() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(new ExportTable(ExportType.EXPENSE, List.of(
                    new ExportColumn("date", "날짜", ExportCellKind.TEXT),
                    new ExportColumn("type", "유형", ExportCellKind.EXPENSE_TYPE),
                    new ExportColumn("amount", "금액", ExportCellKind.AMOUNT),
                    new ExportColumn("description", "설명", ExportCellKind.TEXT)),
                    List.of(List.of("2026-06-01 09:22", "EXPENSE", "1234000", "점심"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.EXCEL, false, ExportType.EXPENSE), USER_ID);

            ParsedFile parsed = FileParser.parse(new MockMultipartFile("file", "groo-expense.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray()));
            var mapping = ImportColumnMapper.suggest(ImportSource.POREST, parsed.headers());
            StandardRow row = ImportColumnMapper.mapRow(mapping, parsed.rows().get(0), 2);

            assertThat(row.error()).isNull();
            assertThat(row.amount()).isEqualTo(1234000L);
            assertThat(row.date()).isEqualTo(java.time.LocalDateTime.of(2026, 6, 1, 9, 22));
            assertThat(row.memo()).isEqualTo("점심");
        }
    }

    // ── 수수료 · 받는 금액 열이 든 새 파일을 다시 가져온다 ───────────────────────────
    @Nested
    @DisplayName("새 거래 내역 파일(수수료 · 받는 금액 열) 재업로드")
    class FeeColumnsRoundTrip {

        private ExportTable newLayout() {
            List<ExportColumn> cols = List.of(
                new ExportColumn("date", "날짜", ExportCellKind.TEXT),
                new ExportColumn("type", "유형", ExportCellKind.EXPENSE_TYPE),
                new ExportColumn("category", "카테고리", ExportCellKind.TEXT),
                new ExportColumn("asset", "자산", ExportCellKind.TEXT),
                new ExportColumn("amount", "금액", ExportCellKind.AMOUNT),
                new ExportColumn("description", "설명", ExportCellKind.TEXT),
                new ExportColumn("merchant", "거래처", ExportCellKind.TEXT),
                new ExportColumn("paymentMethod", "결제수단", ExportCellKind.PAYMENT_METHOD),
                new ExportColumn("refunded", "환불", ExportCellKind.Y_N),
                new ExportColumn("fee", "수수료", ExportCellKind.AMOUNT),
                new ExportColumn("receivedAmount", "받는 금액", ExportCellKind.AMOUNT));
            return new ExportTable(ExportType.EXPENSE, cols, List.of(
                List.of("2026-06-02 10:00", "TRANSFER", "", "원화통장 → 달러통장", "1300000", "환전", "", "", "",
                    "500", "1000"),
                List.of("2026-06-01 09:22", "EXPENSE", "식비", "카드", "12000", "점심", "식당", "CARD", "false",
                    "", "")));
        }

        private List<StandardRow> roundTrip(ExportFormat format, String name, String contentType) throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(newLayout());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(format, false, ExportType.EXPENSE), USER_ID);
            ParsedFile parsed = FileParser.parse(new MockMultipartFile("file", name, contentType, out.toByteArray()));
            var mapping = ImportColumnMapper.suggest(ImportSource.POREST, parsed.headers());
            List<StandardRow> rows = new ArrayList<>();
            for (int i = 0; i < parsed.rows().size(); i++) {
                rows.add(ImportColumnMapper.mapRow(mapping, parsed.rows().get(i), i + 2));
            }
            return rows;
        }

        private void assertRows(List<StandardRow> rows) {
            // 이체 줄은 오류가 아닌 건너뜀 — 수수료 · 받는 금액이 금액 자리를 빼앗지 않는다
            assertThat(rows.get(0).error()).isEqualTo(StandardRow.ERROR_TRANSFER);
            StandardRow e = rows.get(1);
            assertThat(e.error()).isNull();
            assertThat(e.amount()).isEqualTo(12000L);
            assertThat(e.memo()).isEqualTo("점심");
            assertThat(e.merchant()).isEqualTo("식당");
        }

        @Test
        @DisplayName("CSV — 거래 줄은 그대로 들어오고 이체 줄은 건너뜀")
        void csv() throws Exception {
            assertRows(roundTrip(ExportFormat.CSV, "groo-expense.csv", "text/csv"));
        }

        @Test
        @DisplayName("Excel — 숫자 칸 수수료 · 받는 금액이 있어도 같다")
        void excel() throws Exception {
            assertRows(roundTrip(ExportFormat.EXCEL, "groo-expense.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        }
    }

    // ── writeExport: 실제 CSV/JSON/xlsx 바이트 생성 검증 ──────────────────────
    @Nested
    @DisplayName("writeExport")
    class WriteExport {

        @Test
        @DisplayName("단일 CSV — BOM + RFC4180(모든 셀 인용, 내부 따옴표 이중화, 콤마/개행 보존)")
        void singleCsvEscapesSpecialChars() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.EXPENSE, List.of("설명"),
                    List.of(List.of("a\"b"), List.of("x,y"), List.of("p\nq"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.CSV, false, ExportType.EXPENSE), USER_ID);

            String csv = out.toString(StandardCharsets.UTF_8);
            assertThat(csv).isEqualTo(
                "\uFEFF"
                + "\"설명\"\r\n"
                + "\"a\"\"b\"\r\n"
                + "\"x,y\"\r\n"
                + "\"p\nq\"\r\n");
        }

        @Test
        @DisplayName("CSV 수식 주입 — = + - @ TAB CR 로 시작하는 셀에 공백 접두(인용·이중화와 함께)")
        void csvGuardsFormulaInjection() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.EXPENSE, List.of("거래처", "금액"),
                    List.of(
                        List.of("=HYPERLINK(\"http://evil\",\"x\")", "1000"),
                        List.of("@SUM(A1)", "-50000"),
                        List.of("+1+1", "0"),
                        List.of("-3+2", "0"),
                        List.of("\tTAB", "1"),
                        List.of("\rCR", "1"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.CSV, false, ExportType.EXPENSE), USER_ID);

            String csv = out.toString(StandardCharsets.UTF_8);
            assertThat(csv).isEqualTo(
                "\uFEFF"
                + "\"거래처\",\"금액\"\r\n"
                // 접두는 따옴표 안쪽 — 인용 전에 붙어야 셀이 깨지지 않는다.
                + "\" =HYPERLINK(\"\"http://evil\"\",\"\"x\"\")\",\"1000\"\r\n"
                // 금액 -50000 은 순수 숫자라 접두 대상이 아니다(음수 잔액 보존).
                + "\" @SUM(A1)\",\"-50000\"\r\n"
                + "\" +1+1\",\"0\"\r\n"
                + "\" -3+2\",\"0\"\r\n"
                + "\" \tTAB\",\"1\"\r\n"
                + "\" \rCR\",\"1\"\r\n");
        }

        @Test
        @DisplayName("CSV 수식 가드 — 순수 십진수(음수 잔액 포함)는 접두 없이 숫자로 남는다")
        void csvKeepsPlainNumbersUnprefixed() throws Exception {
            givenResolvedRange();
            // 부채 계열(LOAN·CREDIT_CARD) 잔액은 항상 음수 → 여기에 접두가 붙으면 금액 열이 통째로 텍스트가 된다.
            given(dataService.buildTable(eq(ExportType.ASSET), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.ASSET, List.of("잔액"),
                    List.of(List.of("-5000000"), List.of("+1000"), List.of("-1.5"), List.of("0"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.CSV, false, ExportType.ASSET), USER_ID);

            assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo(
                "\uFEFF"
                + "\"잔액\"\r\n"
                + "\"-5000000\"\r\n"
                + "\"+1000\"\r\n"
                + "\"-1.5\"\r\n"
                + "\"0\"\r\n");
        }

        @Test
        @DisplayName("내보낸 CSV 재업로드 왕복 — 공백 접두는 가져오기 trim 이 벗겨 원래 값이 복원된다")
        void csvFormulaGuardSurvivesImportRoundTrip() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.EXPENSE, List.of("날짜", "유형", "금액", "설명", "거래처"),
                    List.of(List.of("2026-06-01 09:22", "EXPENSE", "1000", "=1+1", "@SUM(A1)"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.CSV, false, ExportType.EXPENSE), USER_ID);

            // 내보낸 바이트를 그대로 다시 업로드한다(가져오기가 하는 일과 같은 경로).
            ParsedFile parsed = FileParser.parse(
                new MockMultipartFile("file", "groo-expense.csv", "text/csv", out.toByteArray()));
            var mapping = ImportColumnMapper.suggest(ImportSource.POREST, parsed.headers());
            StandardRow row = ImportColumnMapper.mapRow(mapping, parsed.rows().get(0), 2);

            assertThat(row.memo()).isEqualTo("=1+1");
            assertThat(row.merchant()).isEqualTo("@SUM(A1)");
            assertThat(row.amount()).isEqualTo(1000L);
            assertThat(row.date()).isEqualTo(java.time.LocalDateTime.of(2026, 6, 1, 9, 22));
            assertThat(row.error()).isNull();
        }

        @Test
        @DisplayName("수식 가드는 CSV 전용 — JSON·xlsx 는 값 그대로(문자열 셀이라 수식으로 평가되지 않는다)")
        void formulaGuardIsCsvOnly() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.EXPENSE, List.of("거래처"), List.of(List.of("=1+1"))));

            // 가드를 cell() 로 옮기면 미리보기 API 응답까지 오염된다 — 자리는 CSV writer 하나뿐이어야 한다.
            ByteArrayOutputStream json = new ByteArrayOutputStream();
            sut.writeExport(json, exportReq(ExportFormat.JSON, false, ExportType.EXPENSE), USER_ID);
            assertThat(new ObjectMapper().readTree(json.toByteArray()).get(0).get("거래처").asText())
                .isEqualTo("=1+1");

            ByteArrayOutputStream xlsx = new ByteArrayOutputStream();
            sut.writeExport(xlsx, exportReq(ExportFormat.EXCEL, false, ExportType.EXPENSE), USER_ID);
            try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(xlsx.toByteArray()))) {
                assertThat(wb.getSheetAt(0).getRow(1).getCell(0).getStringCellValue()).isEqualTo("=1+1");
            }
        }

        @Test
        @DisplayName("단일 JSON — 헤더를 키로 한 객체 배열(값 보존)")
        void singleJsonObjectsPerRow() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.EXPENSE, List.of("제목", "금액"),
                    List.of(List.of("급여", "3,000,000"), List.of("a\"b", "0"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.JSON, false, ExportType.EXPENSE), USER_ID);

            JsonNode root = new ObjectMapper().readTree(out.toByteArray());
            assertThat(root.isArray()).isTrue();
            assertThat(root.size()).isEqualTo(2);
            assertThat(root.get(0).get("제목").asText()).isEqualTo("급여");
            assertThat(root.get(0).get("금액").asText()).isEqualTo("3,000,000");
            assertThat(root.get(1).get("제목").asText()).isEqualTo("a\"b");
            assertThat(root.get(1).get("금액").asText()).isEqualTo("0");
        }

        @Test
        @DisplayName("다종 CSV — 종류별 CSV 를 선언 순서로 ZIP 패키징(엔트리명=slug+기간)")
        void multiCsvZipsPerType() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.EXPENSE, List.of("금액"), List.of(List.of("1000"))));
            given(dataService.buildTable(eq(ExportType.TODO), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.TODO, List.of("제목"), List.of(List.of("장보기"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            // 요청 [TODO, EXPENSE] → 정렬 [EXPENSE, TODO] 순으로 엔트리가 나와야 한다.
            sut.writeExport(out, exportReq(ExportFormat.CSV, false, ExportType.TODO, ExportType.EXPENSE), USER_ID);

            Map<String, String> entries = new LinkedHashMap<>();
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
                ZipEntry e;
                while ((e = zis.getNextEntry()) != null) {
                    entries.put(e.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
                    zis.closeEntry();
                }
            }

            assertThat(entries.keySet()).containsExactly(
                "groo-expense-" + RANGE_PART + ".csv",
                "groo-todo-" + RANGE_PART + ".csv");
            assertThat(entries.get("groo-expense-" + RANGE_PART + ".csv"))
                .isEqualTo("\uFEFF\"금액\"\r\n\"1000\"\r\n");
            assertThat(entries.get("groo-todo-" + RANGE_PART + ".csv"))
                .isEqualTo("\uFEFF\"제목\"\r\n\"장보기\"\r\n");
        }

        @Test
        @DisplayName("다종 EXCEL — ZIP 아닌 한 워크북, 종류별 시트(시트명=표시명, 선언 순서)")
        void multiExcelSingleWorkbookSheets() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.EXPENSE), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.EXPENSE, List.of("날짜", "금액"),
                    List.of(List.of("2026-06-01", "1000"))));
            given(dataService.buildTable(eq(ExportType.TODO), eq(USER_ID), eq(START), eq(END), eq(false)))
                .willReturn(table(ExportType.TODO, List.of("제목"), List.of(List.of("장보기"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.EXCEL, false, ExportType.TODO, ExportType.EXPENSE), USER_ID);

            try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))) {
                assertThat(wb.getNumberOfSheets()).isEqualTo(2);

                Sheet expenseSheet = wb.getSheetAt(0);
                assertThat(expenseSheet.getSheetName()).isEqualTo("거래 내역");
                Row eh = expenseSheet.getRow(0);
                assertThat(eh.getCell(0).getStringCellValue()).isEqualTo("날짜");
                assertThat(eh.getCell(1).getStringCellValue()).isEqualTo("금액");
                Row er = expenseSheet.getRow(1);
                assertThat(er.getCell(0).getStringCellValue()).isEqualTo("2026-06-01");
                assertThat(er.getCell(1).getStringCellValue()).isEqualTo("1000");

                Sheet todoSheet = wb.getSheetAt(1);
                assertThat(todoSheet.getSheetName()).isEqualTo("할 일");
                assertThat(todoSheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("제목");
                assertThat(todoSheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("장보기");
            }
        }

        @Test
        @DisplayName("mask 옵션은 데이터 조회 계층으로 그대로 전달된다")
        void forwardsMaskFlag() throws Exception {
            givenResolvedRange();
            given(dataService.buildTable(eq(ExportType.ASSET), eq(USER_ID), eq(START), eq(END), eq(true)))
                .willReturn(table(ExportType.ASSET, List.of("잔액"), List.of(List.of("****"))));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sut.writeExport(out, exportReq(ExportFormat.CSV, true, ExportType.ASSET), USER_ID);

            verify(dataService).buildTable(eq(ExportType.ASSET), eq(USER_ID), eq(START), eq(END), eq(true));
        }
    }

    // ── orderedTypes 공통 가드(빈/누락 선택 방지) ────────────────────────────
    @Nested
    @DisplayName("타입 정렬·검증(orderedTypes)")
    class TypeValidation {

        @Test
        @DisplayName("빈 종류 목록은 거부(기간 해석·데이터 조회 이전에 실패)")
        void rejectsEmptyTypes() {
            assertThatThrownBy(() -> sut.counts(countReq(), USER_ID))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.EXPORT_TYPE_REQUIRED);
            verifyNoInteractions(periodResolver, dataService);
        }

        @Test
        @DisplayName("null 종류 목록도 거부")
        void rejectsNullTypes() {
            var req = new ExportApiDto.ExportRequest(
                ExportFormat.CSV, ExportPeriod.THIS_MONTH, null, null, null, false);
            assertThatThrownBy(() -> sut.describe(req, USER_ID))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.EXPORT_TYPE_REQUIRED);
            verifyNoInteractions(periodResolver, dataService);
        }
    }
}
