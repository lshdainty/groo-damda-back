package io.groo.damda.stock.client.parser;

/**
 * 원천 payload({@code stock_master_source.payload}) 에서 새 동기화 경로가 꺼내 쓰는 필드 이름. 이름은 각 레이아웃
 * ({@link KisMasterLayouts} · {@link NhMasterLayouts})의 원문 그대로다 — 레이아웃에서 이름이 바뀌면 테스트가 잡는다.
 */
public final class MasterPayloadKeys {

    /** KIS 해외 — 가격 소수점 자릿수. */
    public static final String KIS_OVERSEAS_FLOAT_POSITION = "float position";

    /** NH 해외 — 가격 소수점 자릿수. */
    public static final String NH_OVERSEAS_DECIMAL_POINT = "sDecimalPoint";

    /** NH 국내 — NXT(넥스트레이드) 거래 가능 여부 Y/N. */
    public static final String NH_DOMESTIC_NXT = "nxt_yn";

    private MasterPayloadKeys() {}
}
