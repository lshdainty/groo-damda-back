package io.groo.damda.export.service;

import io.groo.damda.export.type.ExportType;

import java.util.AbstractList;
import java.util.List;

/**
 * 한 데이터 종류의 내보내기 표 — 열(키 + 머리 글 + 셀 종류) + 행.
 *
 * <p>{@link #rows()} 는 <b>셀 키</b>(예/아니오는 true · false, enum 은 이름)다 — 미리보기가 그대로 내려준다.
 * 파일 writer 는 {@link #headers()} 와 {@link #fileRows()}(셀 종류가 키를 종전 파일 글로 바꾼 것)를 쓴다.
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

    /** 파일에 쓸 행 — 셀 종류별로 키를 파일 글로 바꾼다. 행을 복사하지 않는 보기(view)다. */
    public List<List<String>> fileRows() {
        return new AbstractList<>() {
            @Override
            public List<String> get(int index) {
                List<String> row = rows.get(index);
                return new AbstractList<>() {
                    @Override
                    public String get(int c) {
                        String v = row.get(c);
                        return c < columns.size() ? columns.get(c).kind().toFile(v) : v;
                    }

                    @Override
                    public int size() {
                        return row.size();
                    }
                };
            }

            @Override
            public int size() {
                return rows.size();
            }
        };
    }
}
