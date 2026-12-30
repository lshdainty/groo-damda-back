package io.groo.damda.export.controller.dto;

import io.groo.damda.export.type.ExportFormat;
import io.groo.damda.export.type.ExportPeriod;
import io.groo.damda.export.type.ExportType;

import java.time.LocalDate;
import java.util.List;

/**
 * 데이터 내보내기 API 요청/응답 DTO.
 */
public class ExportApiDto {

    /** 파일 생성·다운로드 요청. */
    public record ExportRequest(
        ExportFormat format,
        ExportPeriod period,
        LocalDate startDate,
        LocalDate endDate,
        List<ExportType> types,
        boolean mask
    ) {}

    /** 건수 조회 요청 (선택 종 + 기간). */
    public record CountRequest(
        ExportPeriod period,
        LocalDate startDate,
        LocalDate endDate,
        List<ExportType> types
    ) {}

    /**
     * 미리보기 요청 (선택 종 + 기간, 종별 상위 N행) — {@code mask} 는 내보내기의 "민감 정보 가리기"와 같은 뜻이다. 켜면 미리보기도 파일과
     * 같은 칸(금액 · 잔액 · 수수료 · 받는 금액 · 기관 …)을 가린다. 안 보내는 옛 화면은 끔(false) —
     * 원시 boolean 이면 칸이 없는 바디를 400 으로 거절하므로 Boolean 으로 받아 null 을 끔으로 본다.
     */
    public record PreviewRequest(
        ExportPeriod period,
        LocalDate startDate,
        LocalDate endDate,
        List<ExportType> types,
        Boolean mask
    ) {
        public PreviewRequest {
            mask = Boolean.TRUE.equals(mask);
        }
    }

    public record TypeCount(
        String type,        // ExportType.slug() — 화면이 이 키로 종류 이름을 번역한다
        long count
    ) {}

    public record CountResponse(
        List<TypeCount> counts
    ) {}

    /**
     * 미리보기 표의 한 열. {@code key} 는 표 머리 번역 키, {@code kind} 는 셀 값 번역 종류
     * ({@code text} 는 그대로, {@code boolean} 은 true · false, 나머지는 enum 이름 — {@code ExportCellKind}).
     */
    public record PreviewColumn(
        String key,
        String kind
    ) {}

    /**
     * 종별 미리보기 표. 화면은 {@code type}(slug) 으로 탭 이름을, {@code columns} 로 표 머리 · 셀 값을
     * 번역해 그린다 — 서버는 화면 글을 내려주지 않는다. 행 셀은 키(true · false · enum 이름) 또는 사용자 글이다.
     */
    public record PreviewTable(
        String type,                  // ExportType.slug()
        List<PreviewColumn> columns,  // 행 셀과 같은 순서
        List<List<String>> rows,
        long totalCount
    ) {}

    public record PreviewResponse(
        List<PreviewTable> tables
    ) {}
}
