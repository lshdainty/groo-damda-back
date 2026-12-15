package io.groo.damda.stock.client.parser;

import java.util.regex.Pattern;

/**
 * 소스마다 다르게 적는 종목코드를 한 표기로 맞춘다. <b>KIS 표기가 기준</b>이다.
 *
 * <ul>
 *   <li>KIS 국내 ETN 은 단축코드에 {@code Q} 접두사가 붙는다({@code Q500061}). 실제 상장 코드는 6자리다.</li>
 *   <li>NH 미국 티커는 우선주 · 유닛 · 클래스를 KIS 와 다르게 쓴다 —
 *       {@code ABR_PD}(KIS {@code ABR/D}) · {@code AAC.U}({@code AAC/UN}) · {@code BRK.B}({@code BRK/B}).
 *       2026-12-15 파일로 대사하면 이 규칙 뒤 NH 미국 12,852 티커 · KIS 12,969 티커 모두 소스 안 중복이 0 이다.</li>
 * </ul>
 */
public final class MasterSymbols {

    private static final Pattern NH_PREFERRED = Pattern.compile("_P([A-Z]+)$");
    private static final Pattern NH_UNIT = Pattern.compile("\\.U$");
    private static final Pattern NH_WARRANT = Pattern.compile("\\.WS$");

    private MasterSymbols() {
    }

    /**
     * KIS 국내 단축코드의 1글자 접두사를 벗긴다({@code Q500061} → {@code 500061}).
     *
     * <p>7자리이면서 첫 글자가 문자일 때만이다 — 9자리 펀드코드({@code F70100034}) 같은 다른 체계는 건드리지 않는다.
     */
    public static String stripDomesticPrefix(String raw) {
        return raw.length() == 7 && Character.isLetter(raw.charAt(0)) ? raw.substring(1) : raw;
    }

    /**
     * NH 미국 티커 → KIS 표기.
     *
     * <p>순서가 의미를 갖는다 — 우선주({@code _P} 뒤 시리즈) · 유닛({@code .U} → {@code /UN}) · 워런트를 먼저 바꾸고,
     * 남은 구분자({@code .} · {@code _})는 전부 {@code /} 로 바꾼다({@code BRK.B} → {@code BRK/B}).
     */
    public static String normalizeNhUs(String raw) {
        String s = NH_PREFERRED.matcher(raw).replaceFirst("/$1");
        s = NH_UNIT.matcher(s).replaceFirst("/UN");
        s = NH_WARRANT.matcher(s).replaceFirst("/WS");
        return s.replace('.', '/').replace('_', '/');
    }
}
