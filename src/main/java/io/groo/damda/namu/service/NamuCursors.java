package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.client.NamuHttpClient;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

/**
 * 나무 계좌 계열의 <b>불투명 커서</b>. 화면은 받은 커서를 그대로 돌려주기만 한다 — 뜻은 여기만 안다.
 *
 * <ul>
 *   <li>거래내역 — 나무 연속조회 표({@code cts} · {@code cts_flag}). 그대로 내보내면 화면이 나무 헤더 이름을 알게 되고, 두
 *       값을 하나로 실어야 해서 싼다</li>
 *   <li>주문 목록 — 다음에 볼 주문일({@code yyyyMMdd}). 나무 주문 조회는 날짜 하나만 받는다</li>
 * </ul>
 *
 * <p>머리말({@code t:} · {@code d:})을 붙여 커서 종류가 섞이면 알아본다. <b>알아볼 수 없는 커서는 400</b> 이다 — 첫 페이지로
 * 되돌리면 화면의 "더 보기" 가 같은 페이지를 끝없이 붙인다(캔들은 반대로 첫 페이지로 되돌린다 — 차트는 겹친 봉을
 * 시각으로 걸러 무해하다).
 */
final class NamuCursors {

    private static final String CONTINUATION = "t:";
    private static final String DAY = "d:";
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    private NamuCursors() {
    }

    static String encodeContinuation(NamuHttpClient.Continuation next) {
        if (next == null) {
            return null;
        }
        return encode(CONTINUATION + (next.ctsFlag() == null ? "" : next.ctsFlag()) + "\n" + next.cts());
    }

    /** 첫 페이지면 null. */
    static NamuHttpClient.Continuation decodeContinuation(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        String raw = decode(cursor, CONTINUATION);
        int split = raw.indexOf('\n');
        if (split < 0 || split == raw.length() - 1) {
            throw invalid();
        }
        String flag = raw.substring(0, split);
        return new NamuHttpClient.Continuation(raw.substring(split + 1), flag.isEmpty() ? null : flag);
    }

    static String encodeDay(LocalDate day) {
        return encode(DAY + YMD.format(day));
    }

    /** 첫 페이지면 null. */
    static LocalDate decodeDay(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(decode(cursor, DAY), YMD);
        } catch (DateTimeException e) {
            throw invalid();
        }
    }

    private static String encode(String raw) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String cursor, String prefix) {
        String raw;
        try {
            raw = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        if (!raw.startsWith(prefix)) {
            throw invalid();
        }
        return raw.substring(prefix.length());
    }

    private static InvalidValueException invalid() {
        return new InvalidValueException(DeskErrorCode.INVALID_PARAMETER_VALUE);
    }
}
