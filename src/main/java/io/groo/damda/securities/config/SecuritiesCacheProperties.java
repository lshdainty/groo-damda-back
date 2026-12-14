package io.groo.damda.securities.config;

import io.groo.damda.securities.type.SecuritiesBroker;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 증권사 무관 시세 캐시(L2) 설정. {@code app.securities.cache.*} 를 바인딩한다.
 *
 * <p>예전엔 나무 서비스 안에 맵이 흩어져 있었고 설정도 {@code app.namu.*} 에 있었다. 토스에는 캐시가 아예 없어
 * 화면이 폴링할 때마다 상류로 나갔다. 이제 캐시는 증권사와 무관하게 한 층에 있고, 증권사마다 다른 것은
 * <b>신선 기간</b>뿐이다.
 *
 * <p><b>캐시 키는 늘 사용자를 포함한다.</b> 담다는 사용자마다 자기 키로 자기 데이터를 대신 조회한다 — 남의 키로 받은
 * 값을 다른 사용자에게 내주지 않는다(키가 깨진 사용자에게 남이 받아 둔 값이 나가면 연결 문제가 가려진다).
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.securities.cache")
public class SecuritiesCacheProperties {

    /**
     * 나무 시세 신선 기간 (초). 나무엔 다건 시세가 없어 종목마다 1콜이고 사용자당 초당 4건이 한도다. 자산 화면은
     * 10초마다 폴링하고 목록 · 상세가 각각 부르므로, 폴링 두 바퀴에 한 번만 상류로 나가게 20초로 둔다.
     */
    private int namuQuoteFreshSeconds = 20;

    /**
     * 토스 시세 신선 기간 (초). 토스는 다건 1콜이라 짧게 둔다 — 같은 화면의 목록 · 상세 · 자산이 몇 초 안에 겹쳐
     * 부르는 것만 묶는다. 길게 잡을 이유가 없다(실시간에 가까울수록 좋다).
     */
    private int tossQuoteFreshSeconds = 5;

    /**
     * 새로 못 받았을 때 대신 낼 수 있는 지난 값의 최대 나이 (초). 유량 제한 · 일시 실패로 못 받은 종목을 화면에서
     * 지우면 자산 합계가 출렁인다. 10분 — 폴링 몇 바퀴가 실패해도 화면이 안 흔들리고, 장중 가격이 의미 있게 어긋나기
     * 전에 버린다. <b>16시 스냅샷은 지난 값을 쓰지 않는다</b>(종가 기록이라 신선한 값만).
     */
    private int quoteStaleMaxSeconds = 600;

    /** 시세 캐시 항목 상한. 사용자가 종목을 훑으면 늘기만 하므로 상한을 둔다(넘치면 지난 값으로도 못 쓸 것부터 걷는다). */
    private int quoteMaxEntries = 5000;

    /**
     * 시세 묶음 전체 시간 예산 (ms). 나무는 직렬 호출이라 종목이 많고 상류가 느리면 요청 하나가 스레드를 분 단위로
     * 문다. 넘기면 받은 것만 낸다 — 받은 건 캐시에 남아 다음 폴링이 나머지를 이어 받는다. 초당 4건이면 약 16종목.
     */
    private long priceBatchBudgetMs = 4000;

    /**
     * 캔들 캐시 (초). 기간 탭(1주 · 1개월 · 3개월 · 1년)은 전부 같은 일봉 첫 페이지를 부르고 화면 폴링(분봉 15초)이
     * 겹친다. 폴링 주기보다 길어야 한 주기에 한 번만 상류로 나간다. 0 이하면 끈다(로컬 디버깅용).
     */
    private int candleTtlSeconds = 20;

    /** 캔들 캐시 항목 상한 — 키에 커서가 들어가 과거로 팬할수록 는다. 넘치면 만료분을 걷고, 그래도 넘치면 비운다. */
    private int candleMaxEntries = 500;

    /**
     * 환율 성공 캐시 (초). 나무가 주는 값은 그날의 기준환율이라 초 단위로 움직이지 않고, 한 번 물으면 최대 3콜이
     * 몰려 나간다. 10분이면 원화 환산 오차가 보이기 전에 따라잡는다. 토스는 응답의 {@code validUntil} 까지만
     * 기억한다(이 값과 짧은 쪽). 0 이하면 끈다.
     */
    private int fxTtlSeconds = 600;

    /**
     * 환율을 못 구했을 때의 캐시 (초) — negative caching. 실패를 안 담으면 환율이 안 나오는 사용자가 매 요청마다
     * 상류를 다시 친다. 실패는 대개 일시적이라 짧게 둔다.
     */
    private int fxFailureTtlSeconds = 60;

    /**
     * 429 를 맞은 뒤 환율을 다시 묻기까지 (초). 429 는 "지금 너무 많이 부른다" 라 일반 실패보다 오래 쉰다.
     * dev 에서 429 짝이 2~3분 간격으로 반복돼(2026-08-28) 그보다 길게, 성공 캐시보다는 짧게 잡았다.
     */
    private int fxRateLimitTtlSeconds = 300;

    /** 장 상태 캐시 (초). 장 상태는 분 단위로 바뀐다 — 시장 띠가 폴링해도 1분에 한 번만 상류로. */
    private int marketStatusTtlSeconds = 60;

    /**
     * 토스 전일 종가 캐시 항목 상한. 키가 사용자 × 시장 × 종목 × 시장 날짜라 날이 바뀌면 새 키가 생긴다 —
     * 넘치면 만료분(하루 지난 것)을 걷고, 그래도 넘치면 비운다(다음 조회가 일봉을 다시 받는다).
     */
    private int previousCloseMaxEntries = 5000;

    /**
     * 종목 상세(+ 호가) 신선 기간 (초). 상세 화면은 10초마다 폴링하고 나무는 상세 한 번이 1콜이다 — 폴링 두 바퀴에 한
     * 번만 상류로 나가게 20초. 예전 나무 서비스 안의 상세 캐시 맵과 같은 값이다.
     */
    private int quoteDetailFreshSeconds = 20;

    /**
     * 종목 상세 캐시 항목 상한. 지난 값({@link #quoteStaleMaxSeconds})까지 들고 있어 시세보다 오래 남는다 — 사용자가
     * 종목을 훑으면 늘기만 하므로 시세 캐시보다 작게 둔다(상세는 한 번에 한 종목만 본다).
     */
    private int quoteDetailMaxEntries = 2000;

    /**
     * 종목 기본 정보 캐시 (초). 업종 · 상장일 · 주식 수는 하루에 바뀌지 않는다 — 6시간. 경고(VI 등)는 장중에 바뀌지만
     * 나무는 상세를 받을 때마다 같은 응답의 경고로 이 캐시를 새로 채운다(상세 20초 주기).
     */
    private int instrumentInfoTtlSeconds = 21600;

    /** 종목 기본 정보 캐시 항목 상한. */
    private int instrumentInfoMaxEntries = 5000;

    /**
     * 계좌 목록 신선 기간 (초). 계좌 계열에서 캐시하는 것은 이것뿐이다(보유 · 예수금 · 거래내역은 캐시하지 않는다).
     *
     * <p>5분인 이유 — 계좌 목록은 사용자가 증권사에서 계좌를 트거나 닫을 때만 바뀌는 날 단위 값이고, 연결 해제 · 재등록은
     * 캐시를 바로 비운다. 그러니 길게 잡아도 금액이 틀리지 않는다. 한편 화면 하나를 열면 보유 · 원화 · 달러 예수금이
     * 기본 계좌를 정하려고 목록을 한꺼번에 부르고, 당겨서 새로 고침 · 탭 이동이 몇 분 안에 같은 일을 되풀이한다 — 5분이면
     * 한 번 보는 동안의 반복을 다 묶어 토스 ACCOUNT 그룹(초당 1건)과 나무 합산 한도(초당 4건)를 보유 · 예수금에 남긴다.
     * 더 길게(시간 단위) 잡으면 증권사에서 새로 튼 계좌가 재연결 없이는 한참 안 보이고, 닫은 계좌가 기본값으로 남아 상류
     * 오류가 이어진다. 0 이하면 끈다(로컬 디버깅용).
     */
    private int accountListTtlSeconds = 300;

    /** 계좌 목록 캐시 항목 상한 — 키가 증권사 × 사용자라 사용자 수 × 2 를 넘지 않는다. */
    private int accountListMaxEntries = 5000;

    /** 증권사별 시세 신선 기간 (ms). switch 라 증권사를 늘리면 여기서 컴파일이 깨져 값을 정하게 된다. */
    public long quoteFreshMillis(SecuritiesBroker broker) {
        int seconds = switch (broker) {
            case TOSS -> tossQuoteFreshSeconds;
            case NAMU -> namuQuoteFreshSeconds;
        };
        return seconds * 1000L;
    }
}
