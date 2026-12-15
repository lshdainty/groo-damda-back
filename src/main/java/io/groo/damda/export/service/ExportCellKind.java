package io.groo.damda.export.service;

/**
 * 내보내기 표 한 열의 셀 종류.
 *
 * <p>표의 행은 <b>안정 키</b>로 담는다 — 예/아니오 열은 {@code true}/{@code false}, enum 열은 enum 이름.
 * 화면(웹 · 앱)은 {@link #wire()} 를 보고 그 키를 자기 언어로 번역한다. 내려받는 파일은 {@link #toFile}
 * 로 종전 글(예 · 아니오 · Y · N · enum 이름)을 그대로 쓴다 — 담다 백업 가져오기와 사용자 스프레드시트를 지킨다.
 */
public enum ExportCellKind {
    /** 사용자 글 · 숫자 · 날짜 — 번역하지 않는다. */
    TEXT("text", null, null),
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

    ExportCellKind(String wire, String fileTrue, String fileFalse) {
        this.wire = wire;
        this.fileTrue = fileTrue;
        this.fileFalse = fileFalse;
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
