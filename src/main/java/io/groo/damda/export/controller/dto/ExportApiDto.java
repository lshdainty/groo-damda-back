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

    /** 미리보기 요청 (선택 종 + 기간, 종별 상위 N행). */
    public record PreviewRequest(
        ExportPeriod period,
        LocalDate startDate,
        LocalDate endDate,
        List<ExportType> types
    ) {}

    public record TypeCount(
        String type,        // ExportType.slug() — 화면이 이 키로 종류 이름을 번역한다
        long count
    ) {}

    public record CountResponse(
        List<TypeCount> counts
    ) {}

    /**
     * 종별 미리보기 표. 화면은 {@code type}(slug) 으로 탭 이름을, {@code columns}(열 키) 로 표 머리를
     * 번역해 그린다 — 서버는 화면 글을 내려주지 않는다.
     */
    public record PreviewTable(
        String type,          // ExportType.slug()
        List<String> columns, // 열 키 — 행 셀과 같은 순서
        List<List<String>> rows,
        long totalCount
    ) {}

    public record PreviewResponse(
        List<PreviewTable> tables
    ) {}
}
