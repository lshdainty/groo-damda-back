package io.groo.damda.securities.config;

import io.groo.damda.securities.type.NamuEnvironment;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 나무증권(NH PLUG) Open API 연동 설정. {@code app.namu.*} 를 바인딩한다.
 *
 * <p>인증정보는 서버 공용 키가 아니라 사용자가 등록한 본인 키(암호화 저장)를 쓰므로
 * 여기엔 환경·URL·타임아웃만 둔다.
 *
 * <p><b>URL 이 둘인 이유.</b> 예전 주석은 "모의투자 도메인은 두지 않았다 — 토큰 발급이 운영
 * 전용이고 조회만 하니 모의로 갈 이유가 없다" 였는데, 뒤 절반이 틀렸다. <b>잔고 조회는 계좌를
 * 타고, 계좌는 구분({@code acct_type})에 맞는 도메인에서만 유효하다</b> — 개발에서 실계좌
 * 잔고를 긁지 않으려면 모의투자 도메인이 필요하다. 반면 {@code /oauth2/token} 은 스펙상
 * 모의투자 미제공이라 <b>환경과 무관하게 항상 운영</b>에서 받는다(받은 토큰은 양쪽 공용).
 * 그래서 조회용({@link #getBaseUrl()})과 토큰용({@link #getAuthBaseUrl()})을 나눠 둔다.
 * 하나로 합치면 환경을 모의로 돌리는 순간 인증부터 죽는다.
 *
 * @see NamuEnvironment
 * @see <a href="https://www.nhplug.com/llms.txt">NH PLUG OpenAPI 요약</a>
 */
@Slf4j
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.namu")
public class NamuProperties {

    /**
     * 연동 환경. <b>도메인과 계좌구분을 함께 결정하는 단일 출처다</b> — 계좌구분을 따로
     * 설정하지 않는 이유는 {@link NamuEnvironment} 참고.
     */
    private NamuEnvironment environment = NamuEnvironment.LIVE;

    /**
     * 조회 base URL 오버라이드. 비우면 {@link #environment} 의 기본 도메인을 쓴다 —
     * 평소엔 비워 두고 환경만 바꾼다. 스텁·프록시를 물릴 때만 채운다.
     */
    private String baseUrl;

    /**
     * 토큰 발급 base URL. <b>항상 운영이다</b> — 모의투자는 발급을 제공하지 않는다.
     * 환경변수로 뚫지 않는 이유: 누군가 환경을 모의로 맞추면서 이것까지 같이 바꿔 인증을 깬다.
     */
    private String authBaseUrl = NamuEnvironment.LIVE.getDefaultBaseUrl();

    /** 연결 타임아웃 (ms) */
    private int connectTimeout = 5000;

    /** 응답 타임아웃 (ms) */
    private int readTimeout = 10000;

    /**
     * 시세 캐시 유지 시간 (초).
     *
     * <p>나무엔 종목 다건 시세 API 가 없어 <b>종목마다 1콜</b>이 나간다. 자산 화면은 10초마다
     * 폴링하고 목록·상세가 각각 조회하므로, 캐시가 없으면 보유 30종목인 사용자 한 명이
     * 초당 3콜을 지속적으로 낸다 — 나무 유량 제한(429)에 걸린다.
     */
    private int quoteCacheTtlSeconds = 20;

    /**
     * 캔들 캐시 유지 시간 (초).
     *
     * <p>차트의 기간 탭(1주·1개월·3개월·1년)은 <b>전부 같은 일봉 첫 페이지</b>를 부른다.
     * 탭을 빠르게 누르면 같은 요청이 연달아 나가고, 화면의 실시간 폴링(분봉 15초 ·
     * 일봉 60초)이 거기 겹친다. 나무는 캔들도 종목당 1콜이라 그대로 두면 429 에 닿는다.
     *
     * <p>시세와 같은 20초인 이유 — 폴링 주기(15초)보다 길어야 한 주기에 한 번만 상류로
     * 나간다. 0 이하로 두면 캐시를 끈다(로컬 디버깅용).
     */
    private int candleCacheTtlSeconds = 20;

    /**
     * 국내 EPS 캐시 유지 시간 (초) — 사용자 × 종목, 기본 6시간.
     *
     * <p>EPS 는 {@code currentPrice} 에 없고 기간별 시세 머리에만 있다. 하루에 한 번 바뀌는 값이라
     * 상세를 열 때마다 부르지 않고 6시간에 한 번만 부른다(종목마다 6시간에 1콜).
     */
    private int epsCacheTtlSeconds = 21600;

    /**
     * 연속조회(실현손익 · 권리) 최대 쪽 수. 나무는 긴 기간을 한 번에 다 주지 않고 응답 헤더 {@code cts} 로
     * 다음 쪽을 알린다 — 첫 쪽만 읽으면 합계가 조용히 덜 센다. 무한히 따라가지 않도록 상한을 둔다
     * (넘으면 로그를 남기고 응답에 잘림 표시).
     */
    private int maxContinuationPages = 10;

    /**
     * 사용자(AppKey) 한 명이 1초 슬라이딩 창 안에 낼 수 있는 REST 호출 수 — 모든 API 합산.
     *
     * <p>나무 한도는 AppKey 기준 <b>모든 API 합산 초당 5건</b>이고 올려 주지 않는다. 4인 이유는 공식 SDK 와
     * 같다 — 5 에 딱 맞추면 우리 창과 상류 창의 시각이 조금만 어긋나도 5번째가 429 를 맞는다. 한 칸을 여유로
     * 남긴다. 5 를 넘게 주면 기동 시 5 로 깎는다(넘기면 429 를 부를 뿐이라).
     */
    private int rateLimitPerSecond = 4;

    /**
     * 자리 하나를 기다릴 수 있는 최대 시간 (ms). 못 얻으면 <b>부르지 않고</b> 유량 제한(429)과 같은 예외를 낸다.
     *
     * <p>1200 인 근거 — 벌점이 없으면 창 하나(1초)가 지나면 자리는 반드시 난다. 거기에 같은 사용자의 다른
     * 요청과 자리를 다툴 여유로 공식 권고 간격(0.2초)을 더했다. 더 길게 두면 429 백오프 중에 톰캣 스레드를
     * 붙잡고, 더 짧게 두면 보유 12종목 시세 묶음(초당 4건이면 약 3초)이 한 자리 다툼에도 끊긴다.
     * 시세 묶음은 이 값과 남은 시간 예산({@link #priceBatchBudgetMs}) 중 짧은 쪽만 기다린다.
     */
    private long rateLimitMaxWaitMs = 1200;

    /**
     * 상류가 429 를 준 뒤 그 사용자의 호출을 막는 시간 (ms).
     *
     * <p>나무 한도 창은 1초라 1초가 지나면 풀리지만, 공식 안내가 "즉시 재시도 말고 간격을 늘려라" 다.
     * 창 두 개(2초)를 쉬어 상류 쪽 창이 우리와 어긋나 있어도 확실히 비게 한다. 길게 둘 이유는 없다 —
     * 일 누적 한도가 없어 2초 뒤엔 정상으로 돌아온다. 그 사이 시세는 지난 값({@link #quoteStaleMaxSeconds})으로 버틴다.
     */
    private long rateLimitBackoffMs = 2000;

    /**
     * 시세를 새로 못 받았을 때 대신 내줄 수 있는 <b>지난 값</b>의 최대 나이 (초).
     *
     * <p>유량 제한 · 일시 실패로 상류를 못 부른 종목을 화면에서 지우면 자산 합계가 출렁인다. 마지막으로 성공한
     * 값이 이 안이면 그 값을 그대로 낸다. 10분인 근거 — 폴링(10초)이 몇 바퀴 실패해도 화면이 안 흔들리고,
     * 장중 가격이 의미 있게 어긋나기 전에 버린다(환율 캐시 10분과 같은 선). 넘으면 지금처럼 결과에서 뺀다.
     * <b>16시 스냅샷은 지난 값을 쓰지 않는다</b>(종가 기록이라 신선한 값만).
     */
    private int quoteStaleMaxSeconds = 600;

    /**
     * 환율 폴백에 쓸 <b>미국 상장 종목코드</b>.
     *
     * <p>나무 환율의 1순위는 해외 잔고의 당일매매기준환율인데, 그건 <b>계좌와 USD 보유 종목이
     * 둘 다 있어야</b> 나온다. 그래서 해외 계좌가 없는 사용자는 환율을 아예 못 구했고, 화면은
     * 외화 평가를 통째로 접었다.
     *
     * <p>해외 현재가({@code /gbstock/quote/v1/current})는 {@code currency_prc}(원화 환산 환율)를
     * 함께 주고 <b>요청에 종목코드 하나만</b> 필요하다 — 계좌도 보유도 필요 없다. 그 폴백이
     * 물어볼 종목을 여기서 정한다.
     *
     * <p>기본값이 애플인 이유는 나무 공식 스펙이 {@code iem_cd} 예시로 쓰는 종목이기 때문이다
     * ("예시&gt; 미국주식 APPLE인 경우, AAPL"). 상장폐지·티커 변경 같은 일이 생기면 배포 없이
     * 이 값만 바꿔 끼우면 된다. 비우면 폴백을 끈다.
     */
    private String fxProbeSymbol = "AAPL";

    /**
     * 환율 캐시 유지 시간 (초).
     *
     * <p><b>왜 시세(20초)보다 훨씬 긴가</b> — 여기서 받아 오는 값이 <b>하루짜리 고정값</b>이기
     * 때문이다. 1순위는 해외 잔고의 <b>당일</b>매매기준환율({@code tdt_sby_bse_xcg_rt}),
     * 2순위는 해외 현재가가 실어 주는 원화 환산 기준환율({@code currency_prc})이다. 둘 다
     * 장중에 초 단위로 움직이는 값이 아니라 그날의 기준환율이라, 20초로 잡아 봐야 같은 숫자를
     * 다시 받아 오는 데 상류 호출만 쓴다. 시세는 종목 가격이라 사정이 반대다.
     *
     * <p><b>왜 하필 10분인가</b> — 상한은 "틀린 값이 얼마나 오래 화면에 남아도 되나" 가 정한다.
     * 기준환율이 날짜가 바뀌거나 장중에 갱신되면 캐시가 만료될 때까지 옛 값이 나가는데,
     * 10분이면 원화 환산 오차가 보이기 전에 따라잡는다. 하한은 "한 번 물어보는 데 몇 콜이
     * 나가나" 가 정한다 — 환율 1회 조회는 계좌목록 + 잔고(+ 폴백 시 현재가)로
     * <b>최대 3콜</b>이고 그게 100ms 안에 몰려 나간다. 10분이면 사용자당 시간당 최대 18콜이다.
     *
     * <p>0 이하로 두면 캐시를 끈다(로컬 디버깅용).
     */
    private int fxCacheTtlSeconds = 600;

    /**
     * 환율을 <b>못 구했을 때</b>의 캐시 유지 시간 (초) — negative caching.
     *
     * <p>실패를 캐시하지 않으면 캐시가 아무 일도 안 한다. 환율이 안 나오는 사용자(해외 계좌도
     * 없고 폴백 종목도 막힌 경우)는 <b>매 요청마다</b> 3콜을 다시 내는데, 그게 정확히 지금
     * 429 를 부르는 모양이다. 그래서 "못 구했다" 는 사실 자체를 짧게 기억한다.
     *
     * <p>성공 캐시보다 훨씬 짧은 이유 — 실패는 대개 일시적이라(업스트림 5xx·타임아웃) 오래
     * 붙들면 복구가 늦어진다. 1분이면 상류 부담은 60배 줄면서 복구는 사람이 못 느낀다.
     */
    private int fxFailureCacheTtlSeconds = 60;

    /**
     * 429(유량 초과)를 맞은 뒤 환율을 다시 물어보기까지의 백오프 (초).
     *
     * <p><b>일반 실패와 나눠 두는 이유</b> — 429 는 "이번 호출이 실패했다" 가 아니라
     * "<b>지금 너무 많이 부르고 있다</b>" 는 신호다. 같은 1분 뒤에 다시 치면 원인을 그대로
     * 재현한다. 그래서 일반 실패({@link #fxFailureCacheTtlSeconds})보다 길게 쉰다.
     *
     * <p>5분인 근거는 dev 실측이다 — 429 짝이 <b>2~3분 간격</b>으로 반복됐으므로(2026-08-28)
     * 그 주기보다 길어야 반복이 끊긴다. 반대로 성공 캐시(10분)보다는 짧게 둬서 상류가 풀리면
     * 곧 따라잡게 한다.
     */
    private int fxRateLimitBackoffSeconds = 300;

    /**
     * 시세 다건 조회의 전체 시간 예산 (ms).
     *
     * <p>직렬 호출이라 종목이 많고 업스트림이 느리면 요청 하나가 분 단위로 늘어져 톰캣
     * 스레드를 물고 있는다. 예산을 넘기면 <b>거기까지 받은 것만</b> 돌려준다 — 받은 것은
     * 캐시에 남으므로 다음 폴링이 나머지를 이어 받아 몇 번 안에 다 찬다.
     *
     * <p>유량 조절기의 자리 대기도 이 예산 안에서만 한다. 초당 4건이면 4초 예산에 약 16종목이 들어간다.
     */
    private long priceBatchBudgetMs = 4000;

    /**
     * 조회에 실제로 쓸 base URL. 오버라이드가 비면 환경 기본값.
     *
     * <p>환경까지 비면 null 이다 — {@code NAMU_ENVIRONMENT=} 를 빈 값으로 주면 enum 이 null 로
     * 바인딩되므로 실제로 생길 수 있는 상태다. 기동 검사가 먼저 막지만, 그걸 안 거친 객체
     * (단위 테스트 등)를 위해 여기서도 터지지 않게 둔다.
     */
    public String getBaseUrl() {
        if (baseUrl != null && !baseUrl.isBlank()) {
            return baseUrl;
        }
        return environment == null ? null : environment.getDefaultBaseUrl();
    }

    /** 연동에 필요한 필수 설정이 주입되었는지. 미설정 시 호출 전에 명확히 거절하기 위한 가드. */
    public boolean isConfigured() {
        String url = getBaseUrl();
        return url != null && !url.isBlank();
    }

    /**
     * 환경과 도메인이 어긋나면 기동을 막는다.
     *
     * <p>어긋난 조합({@code LIVE} + moapi, {@code MOCK} + api)은 <b>기동에서는 아무 티가 안 나고</b>
     * 잔고 조회에서만 계좌번호 오류로 터진다. 그 사고를 한 번 겪어서 여기서 잡는다 —
     * 이 레포에 이미 있는 기동 완결성 검사({@code SchemaConsistencyCheck} ·
     * {@code SecuritiesPriceProviders})와 같은 자리다.
     *
     * <p>나무 호스트가 아니면(로컬 스텁·프록시) 판정할 근거가 없으므로 경고만 남기고 통과시킨다.
     */
    @PostConstruct
    void verifyEnvironmentMatchesBaseUrl() {
        if (environment == null) {
            throw new IllegalStateException(
                "나무증권 연동 환경(app.namu.environment)이 비었다 - LIVE 또는 MOCK 을 지정해야 한다. "
                    + "빈 값으로 두면 도메인도 유효 계좌구분도 정할 수 없다.");
        }
        String url = getBaseUrl();
        NamuEnvironment fromUrl = NamuEnvironment.ofBaseUrl(url);
        if (fromUrl == null) {
            log.warn("나무증권 base-url 이 나무 도메인이 아니다 - 환경 정합성을 확인할 수 없다: environment={}, baseUrl={}",
                environment, url);
        } else if (fromUrl != environment) {
            throw new IllegalStateException(
                "나무증권 환경과 base-url 이 어긋났다 - environment=" + environment
                    + " 인데 base-url 은 " + fromUrl + " 도메인(" + NamuEnvironment.host(url) + ")이다. "
                    + "잔고 조회가 계좌번호 오류로 실패한다. app.namu.base-url 을 비우고 "
                    + "app.namu.environment 만 지정하는 것을 권한다.");
        }

        if (NamuEnvironment.ofBaseUrl(authBaseUrl) != NamuEnvironment.LIVE) {
            log.warn("나무증권 토큰 발급 URL 이 운영 도메인이 아니다 - 모의투자는 발급을 제공하지 않는다: authBaseUrl={}",
                authBaseUrl);
        }

        log.info("나무증권 연동 환경 {} - 조회 {}, 토큰 {}, 계좌구분 {}",
            environment, NamuEnvironment.host(url), NamuEnvironment.host(authBaseUrl),
            environment.getAccountTypes());
    }
}
