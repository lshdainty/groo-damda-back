package io.groo.damda.stock.type;

/**
 * 종목 마스터파일을 주는 곳. 둘 다 인증 없는 공개 다운로드다.
 *
 * <p>두 소스를 실제로 대사해 보면 같은 종목을 다르게 분류한다 — KIS {@code AMSMST.COD} 4,657건 중 NH 는
 * 2,700건을 NYY(NYSE), 1,599건을 BTQ 로 넣는다. 그래서 미국은 거래소와 상관없이 시장 하나({@code US})로 묶고,
 * 두 소스의 원천을 상장 하나로 대사한 뒤 칸마다 정본 소스를 고른다({@code ListingPlanner}).
 */
public enum MasterSource {

    /** 한국투자증권. 시장별 파일 15개, zip 압축. */
    KIS(true),

    /** NH투자증권(나무). 국내 1 + 해외 1, 비압축. 파일마다 {@code .h} 구조체 정의가 함께 배포된다. */
    NH(false);

    private final boolean zipped;

    MasterSource(boolean zipped) {
        this.zipped = zipped;
    }

    public boolean isZipped() {
        return zipped;
    }
}
