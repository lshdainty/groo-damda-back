package io.groo.damda.stock.type;

import java.util.Arrays;
import java.util.Optional;

/**
 * 관리자 요청 종류({@code stock_master_admin_request.request_type}). 카드 수집기가 문자열로 넣으므로 엔티티는 문자열로 읽고
 * 여기서 가린다 — 모르는 값은 REJECTED 로 닫는다.
 */
public enum StockMasterAdminRequestType {
    /** 보류 승인 — 계획이 보류 때와 같으면 반영한다. */
    APPROVE,
    /** 보류 버리기 — 종목 마스터는 그대로. */
    DISCARD;

    /** DB 값 → 종류. 모르는 값이면 비어 있다. */
    public static Optional<StockMasterAdminRequestType> parse(String value) {
        return Arrays.stream(values()).filter(t -> t.name().equals(value)).findFirst();
    }
}
