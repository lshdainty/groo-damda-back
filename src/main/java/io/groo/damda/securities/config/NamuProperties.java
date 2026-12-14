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
     * 시세 묶음은 이 값과 남은 시간 예산({@code app.securities.cache.price-batch-budget-ms}) 중 짧은 쪽만 기다린다.
     */
    private long rateLimitMaxWaitMs = 1200;

    /**
     * 상류가 429 를 준 뒤 그 사용자의 호출을 막는 시간 (ms).
     *
     * <p>나무 한도 창은 1초라 1초가 지나면 풀리지만, 공식 안내가 "즉시 재시도 말고 간격을 늘려라" 다.
     * 창 두 개(2초)를 쉬어 상류 쪽 창이 우리와 어긋나 있어도 확실히 비게 한다. 길게 둘 이유는 없다 —
     * 일 누적 한도가 없어 2초 뒤엔 정상으로 돌아온다. 그 사이 시세는 지난 값({@code app.securities.cache.quote-stale-max-seconds})으로 버틴다.
     */
    private long rateLimitBackoffMs = 2000;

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
     * {@code SecuritiesGateways})와 같은 자리다.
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
