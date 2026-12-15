package io.groo.damda.stock.type;

/**
 * 원천 레코드({@code stock_master_source})가 지금의 종목 마스터 행과 어떻게 맞았는가 — 새 대사 규칙의 그림자 계산 결과.
 *
 * <p>이 값은 <b>종목 마스터를 바꾸지 않는다.</b> 규칙을 실제 데이터로 먼저 돌려 보고 숫자를 보는 자리다.
 */
public enum SourceMatchStatus {
    /** 종목 마스터 행 하나에 맞았다. {@code stock_master_row_id} 가 그 행이다. */
    MATCHED,
    /** 맞는 행이 없다. 활성 원천이면 새 규칙에서 행을 만들 후보다. */
    UNMATCHED,
    /** 후보가 둘 이상이라 하나로 정할 수 없다(미국: BTQ 아닌 활성 행이 둘 이상). */
    AMBIGUOUS,
    /** 대사 대상이 아니다 — 원천 시장 코드를 모른다(NH 의 처음 보는 거래소 · 국내 시장구분). */
    IGNORED
}
