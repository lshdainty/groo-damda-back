package io.groo.damda.asset.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.stock.type.StockMarket;

/**
 * 보유 유형 × 종목(시장) 짝 규칙 — 자산 편집과 매매가 같은 판정을 쓰게 한 자리에 둔다.
 *
 * <h2>결정 D 를 금에 한해서만 푼다(2026-12-15)</h2>
 * <ul>
 *   <li><b>주식</b> — 연동 · 수동 모두 종목코드를 가질 수 있다(결정 D). 단 KRX 금시장 종목은 안 된다</li>
 *   <li><b>금</b> — <b>연동 줄만</b> 종목코드를 가진다. 그 종목은 KRX 금시장({@code KRX_GOLD}) 두 상품 중 하나여야
 *       한다 — 시세(g 당 원화) × 수량(g)으로 평가한다. 수동 금 줄은 예전처럼 코드 없이 평가액을 손으로 적는다</li>
 *   <li><b>코인</b> — 종목코드도 연동도 없다(그대로 막는다)</li>
 * </ul>
 * 어긋나면 400({@code INVALID_INPUT}). 금 종목이 실제로 마스터에 있는지는 호출부가 해석 결과로 본다 — 이 클래스는
 * 확정된 시장코드만 본다.
 */
public final class HoldingInstrumentRules {

    private HoldingInstrumentRules() {}

    /**
     * 요청 단계(해석 전) 판정 — 유형 · 연동 여부만으로 정할 수 있는 것.
     *
     * @param hasCode 종목코드나 시장코드가 실려 왔는가(해제 {@code ""} 는 코드가 아니다)
     */
    public static void requireCodeAllowed(HoldingType type, boolean linked, boolean hasCode) {
        if (type == HoldingType.CRYPTO && (linked || hasCode)) {
            throw new InvalidValueException(DeskErrorCode.INVALID_INPUT);
        }
        if (type == HoldingType.GOLD && hasCode && !linked) {
            throw new InvalidValueException(DeskErrorCode.INVALID_INPUT);
        }
    }

    /**
     * 해석 뒤 판정 — 확정된 시장코드가 유형과 맞는가. 금 연동 줄은 KRX 금시장이어야 하고, 주식 줄은 KRX 금시장이면 안 된다.
     *
     * @param marketCode 확정된 시장코드. 모르면 null — 금 연동 줄이면 거절, 주식이면 통과
     */
    public static void requireMarketMatches(HoldingType type, boolean linked, String marketCode) {
        boolean gold = StockMarket.isKrxGold(marketCode);
        if (type == HoldingType.GOLD && linked && !gold) {
            throw new InvalidValueException(DeskErrorCode.INVALID_INPUT);
        }
        if (type == HoldingType.STOCK && gold) {
            throw new InvalidValueException(DeskErrorCode.INVALID_INPUT);
        }
    }
}
