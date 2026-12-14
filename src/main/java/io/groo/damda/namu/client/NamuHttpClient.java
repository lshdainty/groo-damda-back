package io.groo.damda.namu.client;

import io.groo.core.exception.ExternalServiceException;
import io.groo.core.logging.UpstreamErrorLog;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.client.dto.NamuEnvelope;
import io.groo.damda.namu.client.dto.NamuListEnvelope;
import io.groo.damda.namu.client.dto.NamuResponse;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.http.AbstractBrokerHttpClient;
import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 나무증권(NH PLUG) 봉투 담당 — 공통 일(설정 · 인증 · 유량 · 401 · 오류 변환 · 비밀값 가림)은
 * {@link AbstractBrokerHttpClient} 가 하고 여기서는 나무만의 것만 한다.
 *
 * <p><b>토스와 다른 것이 셋 있다.</b>
 *
 * <ol>
 *   <li><b>전부 POST + JSON</b> — 조회도 GET 이 아니다. 요청 본문은 {@code {"Input_0": {...}}} 봉투.</li>
 *   <li><b>HTTP 200 으로도 실패한다</b> — 성공 여부는 응답 본문으로만 안다
 *       ({@link NamuResponse#isSuccess()} — 2026-10-15 문서 개정에 맞춰 ① 기대한 블록에 값이 있는지
 *       ② {@code rsp_msg} 가 완료를 뜻하는지 ③ {@code rsp_cd} 는 로그 · 문의용 순서로 본다).
 *       상태코드만 보면 조용히 빈 화면이 된다({@link #verifyBody}).</li>
 *   <li><b>연속조회 표가 헤더로 온다</b> — {@code cts} · {@code cts_flag}({@link #exchangePage}).</li>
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
     * {@code Output_0} 이 <b>객체</b>인 조회. 시세 계열이 이쪽이다.
     *
     * @param typeRef {@code NamuEnvelope<페이로드>} 의 타입 참조
     */
    public <T> T postObject(Long userRowId, String path, Map<String, ?> input,
                            ParameterizedTypeReference<NamuEnvelope<T>> typeRef) {
        return exchange(userRowId, path, input, typeRef).output0();
    }

    /**
     * {@link #postObject(Long, String, Map, ParameterizedTypeReference)} 인데 유량 자리를 기다릴 시간을
     * 호출부가 정한다 — 시세 묶음처럼 <b>전체 시간 예산</b>이 있는 자리가 남은 예산만큼만 기다리게.
     *
     * @param maxWait 자리 대기 상한. 설정값({@code app.namu.rate-limit-max-wait-ms})보다 길게 줘도 그 값을 넘지 않는다
     */
    public <T> T postObject(Long userRowId, String path, Map<String, ?> input,
                            ParameterizedTypeReference<NamuEnvelope<T>> typeRef, Duration maxWait) {
        BrokerRequest request = request(path, input, null, null).maxWait(maxWait == null ? Duration.ZERO : maxWait);
        return exchange(userRowId, request, typeRef).getBody().output0();
    }

    /**
     * {@code Output_0} 이 <b>배열</b>인 조회. 우리가 쓰는 것 중에는 계좌목록 하나뿐이다.
     *
     * @param typeRef {@code NamuListEnvelope<페이로드>} 의 타입 참조
     */
    public <T> List<T> postList(Long userRowId, String path, Map<String, ?> input,
                                ParameterizedTypeReference<NamuListEnvelope<T>> typeRef) {
        return exchange(userRowId, path, input, typeRef).resultOrEmpty();
    }

    /**
     * 조회 1건 — 봉투를 통째로 돌려준다. 요약({@code Output_0}) + 목록({@code Output_1})이
     * 함께 오는 잔고 계열에 쓴다.
     */
    public <R extends NamuResponse> R exchange(Long userRowId, String path, Map<String, ?> input,
                                               ParameterizedTypeReference<R> typeRef) {
        return exchange(userRowId, request(path, input, null, null), typeRef).getBody();
    }

    /**
     * 연속조회 한 쪽 — 봉투와 함께 <b>응답 헤더</b>의 {@code cts} · {@code cts_flag} 를 돌려준다
     * (문서: 본문이 아니라 헤더로 온다). 다음 쪽은 직전 {@code cts} · {@code cts_flag} 를 요청 헤더에
     * 그대로 실어 부른다. 첫 쪽은 둘 다 null.
     */
    public <R extends NamuResponse> NamuPage<R> exchangePage(Long userRowId, String path, Map<String, ?> input,
                                                             ParameterizedTypeReference<R> typeRef,
                                                             String cts, String ctsFlag) {
        ResponseEntity<R> res = exchange(userRowId, request(path, input, cts, ctsFlag), typeRef);
        HttpHeaders h = res.getHeaders();
        return new NamuPage<>(res.getBody(), h.getFirst(HEADER_CTS), h.getFirst(HEADER_CTS_FLAG));
    }

    /** 연속조회 한 쪽. {@code cts} · {@code ctsFlag} 는 응답 헤더 값(없으면 null). */
    public record NamuPage<R>(R body, String cts, String ctsFlag) {

        /**
         * 다음 쪽 표 — {@code cts_flag=Y} 이고 {@code cts} 가 있을 때만. L0 반복기
         * ({@code ContinuationPager})에 그대로 넘긴다.
         */
        public Continuation next() {
            boolean more = "Y".equalsIgnoreCase(ctsFlag) && cts != null && !cts.isBlank();
            return more ? new Continuation(cts, ctsFlag) : null;
        }
    }

    /** 나무 연속조회 표 — 다음 요청 헤더에 그대로 싣는다. */
    public record Continuation(String cts, String ctsFlag) {
    }

    private static BrokerRequest request(String path, Map<String, ?> input, String cts, String ctsFlag) {
        BrokerRequest request = BrokerRequest.post(path).body(Map.of("Input_0", input));
        if (cts != null) {
            request.header(HEADER_CTS, cts).header(HEADER_CTS_FLAG, ctsFlag);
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
     * 200 이어도 본문을 봐야 한다(블록 유무 → 메시지 → 코드). 이 검사가 빠지면 실패가 '결과 없음' 으로 둔갑한다.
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
