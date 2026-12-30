package io.groo.damda.export.service;

/**
 * 내보내기 표 한 열의 셀 종류.
 *
 * <p>표의 행은 <b>안정 키</b>로 담는다 — 예/아니오 열은 {@code true}/{@code false}, enum 열은 enum 이름.
 * 화면(웹 · 앱)은 {@link #wire()} 를 보고 그 키를 자기 언어로 번역한다. 내려받는 파일은 {@link #toFile}
 * 로 종전 글(예 · 아니오 · Y · N · enum 이름)을 그대로 쓴다 — 담다 백업 가져오기와 사용자 스프레드시트를 지킨다.
 *
 * <p>{@link #AMOUNT} · {@link #NUMBER} 는 엑셀에서만 숫자 칸이 된다({@link #excelFormat()}). 화면 쪽 종류 이름은
 * {@code text} 그대로라 웹 · 앱 미리보기와 CSV · JSON 은 바뀌지 않는다.
 */
public enum ExportCellKind {
    /** 사용자 글 · 숫자 · 날짜 — 번역하지 않는다. */
    TEXT("text", null, null),
    /** 금액 — 엑셀은 천 단위 쉼표 숫자 칸. 가린 칸(****)은 글 그대로. */
    AMOUNT("text", null, null, "#,##0"),
    /** 연도 · 월 · 순서 같은 셈 수 — 엑셀은 쉼표 없는 숫자 칸(2,026 이 되지 않게). */
    NUMBER("text", null, null, "0"),
    /** 예/아니오 — 파일은 예 · 아니오. */
    YES_NO("boolean", "예", "아니오"),
    /** 예/아니오 — 파일은 Y · N(환불 칸, 종전 형식). */
    Y_N("boolean", "Y", "N"),
    EXPENSE_TYPE("expenseType", null, null),
    ASSET_TYPE("assetType", null, null),
    PAYMENT_METHOD("paymentMethod", null, null),
    EVENT_TYPE("eventType", null, null),
    TODO_TYPE("todoType", null, null),
    TODO_STATUS("todoStatus", null, null),
    TODO_PRIORITY("todoPriority", null, null);

    private final String wire;
    private final String fileTrue;
    private final String fileFalse;
    private final String excelFormat;

    ExportCellKind(String wire, String fileTrue, String fileFalse) {
        this(wire, fileTrue, fileFalse, null);
    }

    ExportCellKind(String wire, String fileTrue, String fileFalse, String excelFormat) {
        this.wire = wire;
        this.fileTrue = fileTrue;
        this.fileFalse = fileFalse;
        this.excelFormat = excelFormat;
    }

    /** 엑셀 숫자 칸의 정수부 서식 — null 이면 글 칸. 소수 자릿수는 writer 가 값마다 붙인다. */
    public String excelFormat() {
        return excelFormat;
    }

    /** 화면이 받는 셀 종류 이름. */
    public String wire() {
        return wire;
    }

    /** 셀 키 → 파일 글. 예/아니오 열만 바뀌고 나머지는 키 그대로다(enum 이름은 종전에도 그대로 썼다). */
    public String toFile(String key) {
        if (fileTrue == null || key == null) return key;
        if ("true".equals(key)) return fileTrue;
        if ("false".equals(key)) return fileFalse;
        return key;
    }
}
