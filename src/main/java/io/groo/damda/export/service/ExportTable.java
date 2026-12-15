package io.groo.damda.export.service;

import io.groo.damda.export.type.ExportType;

import java.util.List;

/**
 * 한 데이터 종류의 내보내기 표 — 열(키 + 머리 글) + 행(셀 문자열 리스트).
 * CSV/Excel/JSON writer 는 {@link #headers()} 를, 미리보기는 {@link #columnKeys()} 를 쓴다.
 */
public record ExportTable(
    ExportType type,
    List<ExportColumn> columns,
    List<List<String>> rows
) {

    /** 파일 머리 글 — 열 순서 그대로. */
    public List<String> headers() {
        return columns.stream().map(ExportColumn::label).toList();
    }

    /** 화면이 번역할 열 키 — 열 순서 그대로. */
    public List<String> columnKeys() {
        return columns.stream().map(ExportColumn::key).toList();
    }
}
