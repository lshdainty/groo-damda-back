package io.groo.damda.export.service;

/**
 * 내보내기 표의 한 열 — 안정된 키 + 파일 머리 글 + 셀 종류.
 *
 * <p>{@code key} · {@code kind} 는 화면이 읽는 값이라 바꾸지 않는다 — 웹은 {@code export:section.column.<key>} 로
 * 표 머리를, {@code kind} 로 셀 값을 번역하고, 앱은 셀 값을 번역하고 {@code amount} 열을 줄 뒤 금액으로 쓴다.
 * {@code label} 은 내려받는 파일(CSV · Excel · JSON)의 머리 글이다 — 담다 백업 가져오기({@code ImportColumnMapper}
 * POREST)가 이 한국어 머리로 열을 찾으므로 그대로 둔다.
 */
public record ExportColumn(String key, String label, ExportCellKind kind) {}
