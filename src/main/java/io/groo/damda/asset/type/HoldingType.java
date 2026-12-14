package io.groo.damda.asset.type;

/**
 * 투자 보유 항목의 유형. 유형마다 수량 단위와 입력 양식이 다르다 — 주식 주 / 금 g / 코인 개.
 *
 * <p>시세 연동({@code linked=Y})은 {@link #STOCK} 과 {@link #GOLD} 만 가능하다. 금은 KRX 금시장 두 상품
 * (종목 마스터 시장 {@code KRX_GOLD})만 연동되고 시세는 나무 금현물(g 당 원화)로 받는다 — 토스는 금을 안 준다.
 * 코인은 연동하지 않는다. 짝 규칙은 {@code HoldingInstrumentRules} 한 곳에 있다.
 */
public enum HoldingType {
    STOCK,
    GOLD,
    CRYPTO,
    /**
     * 외화 예수금 — 증권계좌(원화 투자 자산)에 들어 있는 달러 같은 외화 현금(2-C).
     *
     * <p>종목이 아니라 돈이다. 한 자산에 <b>통화당 한 줄</b>이고 내용은 통화 + 금액 + 환율뿐이다.
     * 수량 칸({@code quantity})에 외화 금액을 담고(음수 허용 — 잔액 부족으로 막지 않는다),
     * 원화 평가({@code holding_value})는 서버가 {@code round(금액 × 환율)} 로 채워 HOLDING 앵커에 넣는다.
     * 원가 · 실현손익은 없다(늘 0).
     *
     * <p>API 의 {@code holdings} 목록에는 <b>나오지도 들어오지도 않는다</b> — 따로 {@code fxCash} 키로 오간다.
     * 옛 앱은 모르는 유형을 STOCK 으로 읽고 이름이 빈 줄을 버리며, 서버는 목록에 없는 줄을 지운다.
     * 한 목록에 섞으면 옛 앱이 저장만 해도 외화 예수금이 사라진다.
     */
    CASH_FX;

    /** 매매 · 종목 목록 대상인 보유인가 — 외화 예수금 줄이 아니다. */
    public boolean isTradable() {
        return this != CASH_FX;
    }
}
