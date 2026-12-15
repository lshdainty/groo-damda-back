package io.groo.damda.stock.type;

/**
 * 원천 레코드({@code stock_master_source})가 종목 마스터 행과 어떻게 맞았는가.
 *
 * <p>옛 동기화 경로(옛 미국 시장코드 행이 남아 있는 동안)에서는 새 대사 규칙의 <b>그림자 계산</b>이라 종목 마스터를 바꾸지
 * 않는다. 새 경로(원천 → 대사 → 마스터)에서는 실제 결과다 — 원천 행이 만든 행이면 {@link #CREATED}, 이미 있던 행이면
 * {@link #MATCHED}.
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
    /** 후보가 둘 이상이라 하나로 정할 수 없다(미국: BTQ 아닌 활성 행이 둘 이상). */
    AMBIGUOUS,
    /**
     * 대사 대상이 아니다 — 원천 시장 코드를 모른다(NH 의 처음 보는 거래소 · 국내 시장구분). 새 경로에서는 이름 · 통화가
     * 없어 행을 만들 수 없는 묶음이나 운영자가 지운 행을 가리키는 묶음도 여기다.
     */
    IGNORED
}
