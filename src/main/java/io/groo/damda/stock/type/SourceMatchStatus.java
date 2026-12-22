package io.groo.damda.stock.type;

/**
 * 원천 레코드({@code stock_master_source})가 종목 마스터 행과 어떻게 맞았는가.
 *
 * <p>파생({@code StockMasterDeriver})이 적는 실제 결과다 — 원천 행이 만든 행이면 {@link #CREATED}, 이미 있던 행이면
 * {@link #MATCHED}. 원천 동기화는 새 행을 {@link #UNMATCHED} 로 넣고 파생이 같은 동기화 안에서 고쳐 적는다.
 */
public enum SourceMatchStatus {
    /** 종목 마스터 행 하나에 맞았다. {@code stock_master_row_id} 가 그 행이다. */
    MATCHED,
    /**
     * 새 경로 — 이 원천 행이 든 묶음이 종목 마스터 행을 새로 만들었다. {@code stock_master_row_id} 가 그 행이다.
     * 같은 행을 가리키는 동안은 다음 동기화에도 이 값을 지킨다(언제 생긴 행인지 남기려고).
     */
    CREATED,
    /** 맞는 행이 없다. 활성 원천이면 새 규칙에서 행을 만들 후보다. */
    UNMATCHED,
    /**
     * 후보가 둘 이상이라 하나로 정할 수 없었다. <b>지금 코드는 이 값을 적지 않는다</b> — 2026-12-15 이전 그림자 대사가 적은 값이
     * 비활성 원천 행에 남아 있을 수 있어(파생은 활성 행만 고쳐 적는다) 읽기 위해서만 둔다. DB 에서 이 값이 0건인 것을 확인한 뒤 지운다.
     */
    AMBIGUOUS,
    /**
     * 대사 대상이 아니다 — 원천 시장 코드를 모른다(NH 의 처음 보는 거래소 · 국내 시장구분). 새 경로에서는 이름 · 통화가
     * 없어 행을 만들 수 없는 묶음이나 운영자가 지운 행을 가리키는 묶음도 여기다.
     */
    IGNORED
}
