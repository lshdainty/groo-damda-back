package io.groo.damda.stock.type;

/**
 * 관리자 요청 처리 상태({@code stock_master_admin_request.status}).
 *
 * <p>{@link #PENDING} · {@link #PROCESSING} 은 시장당 하나만 있을 수 있다 — DB 의 {@code pending_slot} 생성 칸 유니크 키가 막는다.
 */
public enum StockMasterAdminRequestStatus {
    /** 대기 — 수집기가 넣은 기본값. */
    PENDING,
    /** 백엔드가 집어 처리 중. */
    PROCESSING,
    /** 처리 완료(승인 반영 · 버림). */
    DONE,
    /** 검증 실패(허용 목록 · 보류 · 시장 · 메모 · 종류). */
    REJECTED,
    /** 보류 뒤 원천이 바뀌어 승인이 만료됐다. */
    EXPIRED,
    /** 처리 중 오류 · 처리 중 멈춤. */
    FAILED
}
