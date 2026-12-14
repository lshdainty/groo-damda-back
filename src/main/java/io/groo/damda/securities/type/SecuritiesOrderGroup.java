package io.groo.damda.securities.type;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;

import java.util.Locale;

/**
 * 주문 목록을 물을 때의 묶음 — {@code OPEN}(체결 대기) · {@code CLOSED}(끝난 주문). 토스 {@code status} 질의값을 그대로
 * 쓴다. 주문 하나의 상태({@link SecuritiesOrderStatus})와 값 체계가 다르다.
 */
public enum SecuritiesOrderGroup {
    OPEN,
    CLOSED;

    /** 비면 null(둘 다), 모르는 값은 400 — 조용히 전체로 떨어뜨리면 "미체결만" 을 고른 화면에 체결 주문이 섞인다. */
    public static SecuritiesOrderGroup from(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidValueException(DeskErrorCode.INVALID_PARAMETER_VALUE, e);
        }
    }

    /** 이 상태가 이 묶음에 드는가. */
    public boolean contains(SecuritiesOrderStatus status) {
        return status != null && (this == OPEN) == status.isOpen();
    }
}
