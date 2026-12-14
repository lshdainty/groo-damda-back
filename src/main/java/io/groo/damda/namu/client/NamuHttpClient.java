package io.groo.damda.namu.client;

import io.groo.core.exception.ExternalServiceException;
import io.groo.core.logging.UpstreamErrorLog;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.client.dto.NamuErrorBody;
import io.groo.damda.namu.client.dto.NamuResponse;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.http.AbstractBrokerHttpClient;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.securities.client.http.ContinuationPager;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 나무증권(NH PLUG) 봉투 담당 — 공통 일(설정 · 인증 · 유량 · 401 · 오류 변환 · 비밀값 가림)은
 * {@link AbstractBrokerHttpClient} 가 하고 여기서는 나무만의 것만 한다.
 *
 * <p><b>토스와 다른 것이 넷 있다.</b>
 *
 * <ol>
 *   <li><b>전부 POST + JSON</b> — 조회도 GET 이 아니다. 요청 본문은 {@code {"Input_0": {...}}} 봉투.</li>
 *   <li><b>HTTP 200 으로도 실패한다</b> — 성공 여부는 응답 본문으로만 안다
 *       ({@link NamuResponse#isSuccess()} — 2026-10-15 문서 개정에 맞춰 ① 기대한 블록에 값이 있는지
 *       ② {@code rsp_msg} 가 완료를 뜻하는지 ③ {@code rsp_cd} 는 로그 · 문의용 순서로 본다).
 *       상태코드만 보면 조용히 빈 화면이 된다({@link #verifyBody}).</li>
 *   <li><b>연속조회 표가 헤더로 온다</b> — {@code cts} · {@code cts_flag}({@link #callPage}).</li>
 *   <li><b>토큰 무효가 401 이 아니라 400 으로 온다</b> — {@link #tokenRejection}.</li>
 * </ol>
 *
 * <p>업스트림 에러 본문({@code rsp_msg})은 <b>로그에만</b> 남긴다. 사용자에게는 i18n 메시지만 나간다.
 * 그 로그도 {@link UpstreamErrorLog} 를 지나야 한다 — 나무 응답에는 {@code cust_no}·{@code acct_no} 가
 * 섞이고, 이 자리는 {@code RequestResponseLoggingFilter} 의 마스킹을 안 거친다.
 *
 * <h2>유량 — 모든 조회가 조절기를 지난다</h2>
 * 나무 한도는 AppKey(= 우리 사용자 한 명) 기준 <b>모든 API 합산 초당 5건</b>이다. 그래서 그룹이 없다(null) —
 * 시세 · 계좌 · 잔고 · 캔들 · 연속조회가 전부 같은 키로 {@link SlidingWindowRateLimiter} 의 자리를 얻는다.
 * <ul>
 *   <li>자리를 대기 예산 안에 못 얻으면 <b>부르지 않고</b> {@link BrokerRateLimitException} 을 낸다 —
 *       호출부는 429 와 같은 길로 처리한다.</li>
 *   <li>상류가 429 를 주면 그 사용자를 {@code app.namu.rate-limit-backoff-ms} 동안 막는다(공식 안내: 즉시
 *       재시도 금지). 토큰은 건드리지 않는다(공식 안내: 429 에 재발급 금지).</li>
 * </ul>
 *
 * <p><b>토큰 발급은 조절기를 지나지 않는다.</b> 별도 템플릿({@code namuAuthRestTemplate})으로 나가고, 토큰은
 * 24시간 캐시돼 하루 한 번꼴이며, 발급 경로가 막히면 모든 조회가 401 로 죽는다 — 시세 몇 건 때문에 발급을
 * 미루는 편이 더 위험하다. 발급 1건이 한도 칸을 하나 먹을 수는 있는데, 그땐 조절기의 여유 한 칸(5 중 4)이 받는다.
 */
@Component
public class NamuHttpClient extends AbstractBrokerHttpClient {

    /** 연속조회 헤더 — 응답 · 요청 모두 이 이름이다. */
    static final String HEADER_CTS = "cts";
    static final String HEADER_CTS_FLAG = "cts_flag";

    /**
     * 토큰이 거절됐다는 게이트웨이 코드 → 재발급 로그에 쓸 설명. 나무 오류코드표
     * (https://www.nhplug.com/testbed-howto, 2026-12-14 확인)에서 <b>토큰 자체</b>를 말하는 것만 골랐다.
     *
     * <ul>
     *   <li>{@code IGW40043} 유효하지 않은 token — 나무는 AppKey 하나에 유효 토큰을 하나만 둔다. 같은 키로 누가
     *       새로 받으면(담다 dev · 운영이 같은 사용자 키를 쓴다) 우리 캐시 토큰이 즉시 이 코드가 된다(2026-12 실측).
     *       공식 SDK({@code nhplug/client.py} {@code _is_invalid_token}) · MCP 도 401 과 함께 이 코드에 재발급한다.</li>
     *   <li>{@code IGW40044} 기간이 만료된 token — 캐시 만료 시각보다 먼저 끝난 경우.</li>
     *   <li>{@code IGW40051} credentials_type 이 유효하지 않음(Bearer) — 헤더 형식 오류. 우리는 늘 Bearer 로 실으니
     *       이 코드가 오면 캐시 토큰 값이 깨진 것이다.</li>
     * </ul>
     *
     * <p><b>넣지 않은 것</b> — 재발급해도 안 낫는 코드다. 넣으면 실패는 그대로인 채 알림톡만 쌓인다.
     * {@code IGW40031}·{@code IGW40032}(AppKey · AppSecret 무효)는 키 문제라 발급부터 실패하고,
     * {@code IGW40018}(토큰에 발급된 계좌정보 없음)은 계좌 등록 문제다. {@code IGW40035}·{@code IGW40037}·
     * {@code IGW40039}(scope · grant · grant_type)와 {@code IGW40054}(인증 로그인 처리 오류)는 발급 요청에만 온다.
     */
    static final Map<String, String> TOKEN_REJECTION_CODES = Map.of(
        "IGW40043", "토큰 무효(IGW40043) - 다른 곳에서 같은 키로 토큰을 받은 것으로 보임",
        "IGW40044", "토큰 만료(IGW40044) - 캐시 만료 시각보다 먼저 끝남",
        "IGW40051", "토큰 형식 오류(IGW40051) - 캐시 토큰 값이 깨진 것으로 보임");

    /** 오류 본문 읽기용 — 성공 응답용 {@link NamuJson} 너그러움은 필요 없다. */
    private static final JsonMapper ERROR_MAPPER = JsonMapper.builder().build();

    private final NamuProperties namuProperties;
    private final SlidingWindowRateLimiter rateLimiter;

    public NamuHttpClient(@Qualifier("namuRestTemplate") RestTemplate namuRestTemplate,
                          BrokerTokenManagers tokenManagers,
                          NamuProperties namuProperties,
                          @Qualifier("namuRateLimiter") SlidingWindowRateLimiter rateLimiter) {
        super(SecuritiesBroker.NAMU, namuRestTemplate, tokenManagers.of(SecuritiesBroker.NAMU));
        this.namuProperties = namuProperties;
        this.rateLimiter = rateLimiter;
    }

    /**
     * 조회 1건 — 봉투(원본 응답)를 통째로 돌려준다. L1 API({@code namu.api.Namu*Api})가 부른다.
     *
     * @param input {@code Input_0} 에 실을 값(L1 요청 레코드 · 빈 맵). {@code {"Input_0": input}} 으로 감싸 보낸다
     * @param type  L1 응답 봉투 타입
     */
    public <R extends NamuResponse> R call(Long userRowId, String path, Object input, Class<R> type) {
        return exchange(userRowId, request(path, input, null), ParameterizedTypeReference.<R>forType(type)).getBody();
    }

    /**
     * {@link #call(Long, String, Object, Class)} 인데 유량 자리를 기다릴 시간을 호출부가 정한다 — 시세 묶음처럼
     * <b>전체 시간 예산</b>이 있는 자리가 남은 예산만큼만 기다리게.
     *
     * @param maxWait 자리 대기 상한. 설정값({@code app.namu.rate-limit-max-wait-ms})보다 길게 줘도 그 값을 넘지 않는다
     */
    public <R extends NamuResponse> R call(Long userRowId, String path, Object input, Class<R> type,
                                           Duration maxWait) {
        BrokerRequest request = request(path, input, null).maxWait(maxWait == null ? Duration.ZERO : maxWait);
        return exchange(userRowId, request, ParameterizedTypeReference.<R>forType(type)).getBody();
    }

    /**
     * 연속조회 한 쪽 — 봉투와 함께 <b>응답 헤더</b>의 {@code cts} · {@code cts_flag} 를 돌려준다
     * (문서: 본문이 아니라 헤더로 온다). 다음 쪽은 직전 표({@link NamuPage#next()})를 그대로 넘겨 부른다.
     *
     * @param continuation 직전 쪽의 표. 첫 쪽은 null
     */
    public <R extends NamuResponse> NamuPage<R> callPage(Long userRowId, String path, Object input, Class<R> type,
                                                         Continuation continuation) {
        ResponseEntity<R> res = exchange(userRowId, request(path, input, continuation),
            ParameterizedTypeReference.<R>forType(type));
        HttpHeaders h = res.getHeaders();
        return new NamuPage<>(res.getBody(), h.getFirst(HEADER_CTS), h.getFirst(HEADER_CTS_FLAG));
    }

    /** 연속조회 한 쪽. {@code cts} · {@code ctsFlag} 는 응답 헤더 값(없으면 null). */
    public record NamuPage<R extends NamuResponse>(R body, String cts, String ctsFlag) {

        /**
         * 다음 쪽 표 — {@code cts_flag=Y} 이고 {@code cts} 가 있을 때만. 없으면 null(마지막 쪽).
         */
        public Continuation next() {
            boolean more = "Y".equalsIgnoreCase(ctsFlag) && cts != null && !cts.isBlank();
            return more ? new Continuation(cts, ctsFlag) : null;
        }

        /**
         * L0 반복기({@link ContinuationPager})에 넘길 한 쪽 — 이 쪽의 줄 · 다음 표 · 응답코드. 헤더 없이 응답코드로만
         * "다음 쪽이 있다" 고 알리는 API 의 판정은 반복기가 한다({@link ContinuationPager#namuPage}).
         */
        public <T> ContinuationPager.Page<T, Continuation> toPage(List<T> items) {
            return ContinuationPager.namuPage(items, next(), body == null ? null : body.effectiveCode());
        }
    }

    /** 나무 연속조회 표 — 다음 요청 헤더에 그대로 싣는다. */
    public record Continuation(String cts, String ctsFlag) {
    }

    private static BrokerRequest request(String path, Object input, Continuation continuation) {
        BrokerRequest request = BrokerRequest.post(path).body(Map.of("Input_0", input == null ? Map.of() : input));
        if (continuation != null) {
            request.header(HEADER_CTS, continuation.cts()).header(HEADER_CTS_FLAG, continuation.ctsFlag());
        }
        return request;
    }

    @Override
    protected String brokerLabel() {
        return "나무증권";
    }

    @Override
    protected boolean isConfigured() {
        return namuProperties.isConfigured();
    }

    @Override
    protected String configKey() {
        return "app.namu.base-url";
    }

    /** 나무는 전 API 합산 한도라 그룹 없이 조절기 하나다. */
    @Override
    protected SlidingWindowRateLimiter rateLimiter(String group) {
        return rateLimiter;
    }

    @Override
    protected Duration defaultMaxWait() {
        return Duration.ofMillis(Math.max(0, namuProperties.getRateLimitMaxWaitMs()));
    }

    /** 나무 429 에는 다시 칠 시각이 없다 — 설정값(창 두 개, 2초)만큼 막는다. */
    @Override
    protected Duration backoffAfterRateLimited(HttpStatusCodeException e) {
        return Duration.ofMillis(Math.max(0, namuProperties.getRateLimitBackoffMs()));
    }

    /**
     * 토큰 무효는 <b>400</b> + 본문 {@code rsp_cd}({@link #TOKEN_REJECTION_CODES})로 온다. 401 은 기본 규칙대로 본다.
     *
     * <p>이걸 놓치면 401 이 영영 오지 않으니 캐시 토큰이 만료될 때까지(최대 24시간) 그 사용자의 나무 호출이 전부
     * 실패한다 — 2026-12 운영 16시 스냅샷이 같은 키로 토큰을 받자 dev 가 정확히 그렇게 됐다.
     */
    @Override
    protected String tokenRejection(HttpStatusCodeException e) {
        if (e.getStatusCode().value() != HttpStatus.BAD_REQUEST.value()) {
            return super.tokenRejection(e);
        }
        NamuErrorBody body = errorBody(e);
        return body == null || body.code() == null ? null : TOKEN_REJECTION_CODES.get(body.code());
    }

    /**
     * 오류 본문의 코드 · 메시지 한 줄. 메시지는 L0 이 {@code UpstreamErrorLog.safe} 로 가린다. 본문의 다른 칸
     * (계좌번호 등)은 {@link NamuErrorBody} 가 받지 않아 여기로 오지 않는다.
     */
    @Override
    protected String describeError(HttpStatusCodeException e) {
        NamuErrorBody body = errorBody(e);
        if (body == null || (body.code() == null && body.message() == null)) {
            return null;
        }
        return "rsp_cd=" + body.code() + ", rsp_msg=" + body.message();
    }

    /** 본문이 비었거나 JSON 이 아니면 null. gzip 은 RestTemplate 인터셉터가 이미 풀어 둔다. */
    private static NamuErrorBody errorBody(HttpStatusCodeException e) {
        byte[] raw = e.getResponseBodyAsByteArray();
        if (raw.length == 0) {
            return null;
        }
        try {
            return ERROR_MAPPER.readValue(raw, NamuErrorBody.class);
        } catch (RuntimeException notJson) {
            return null;
        }
    }

    /**
     * 200 이어도 본문을 봐야 한다(블록 유무 → 메시지 → 코드). 이 검사가 빠지면 실패가 '결과 없음' 으로 둔갑한다.
     *
     * <p>토큰 무효 코드는 여기로 오지 않는다 — 문서(llms.txt "성공 판정")가 "HTTP 200 아님 = 게이트웨이 오류(IGW*)"
     * 라고 못 박고, 토큰 코드는 전부 게이트웨이 코드(IGW)다. 그래서 이 자리는 토큰을 건드리지 않는다.
     */
    @Override
    protected void verifyBody(BrokerRequest request, ResponseEntity<?> response) {
        Object raw = response.getBody();
        if (raw == null) {
            log.error("나무증권 응답 본문 없음: path={}", request.pathTemplate());
            throw new ExternalServiceException(DeskErrorCode.SECURITIES_API_ERROR);
        }
        if (raw instanceof NamuResponse body && !body.isSuccess()) {
            // rsp_msg 는 나무가 만든 자유 문장이라 계좌번호가 섞여 온다. rsp_cd 는 코드라 그대로 둔다.
            log.error("나무증권 API 오류: path={}, rsp_cd={}, rsp_msg={}",
                request.pathTemplate(), body.effectiveCode(), UpstreamErrorLog.safe(body.effectiveMessage()));
            throw new ExternalServiceException(DeskErrorCode.SECURITIES_API_ERROR);
        }
    }
}
