package io.groo.damda.toss.support;

import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.cache.SecuritiesAccountCache;
import io.groo.damda.toss.service.TossSecuritiesGateway;

import io.groo.damda.securities.client.BrokerTokenManager;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.ratelimit.ManualClock;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.toss.api.TossAccountApi;
import io.groo.damda.toss.api.TossHistoryApi;
import io.groo.damda.toss.api.TossIndicatorApi;
import io.groo.damda.toss.api.TossMarketApi;
import io.groo.damda.toss.api.TossMarketInfoApi;
import io.groo.damda.toss.api.TossRankingApi;
import io.groo.damda.toss.api.TossSectorApi;
import io.groo.damda.toss.api.TossStockApi;
import io.groo.damda.toss.api.TossTradingTrendApi;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimiters;
import io.groo.damda.toss.config.TossHttpClientConfig;
import io.groo.damda.toss.config.TossProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/**
 * 토스 <b>가짜 상류</b> — 실제 키로 부르지 않는다. 운영과 같은 RestTemplate({@link TossHttpClientConfig})에
 * {@link MockRestServiceServer} 를 붙이고 진짜 {@link TossHttpClient} · L1 API 를 쓴다. 그래서 실제 JSON 이
 * Jackson 을 지난다.
 *
 * <p>유량 조절기는 <b>운영과 같은 그룹 한도</b>로 만들되 손으로 미는 시계({@link ManualClock})를 쓴다 — 한 그룹을
 * 여러 번 불러도 진짜로 자지 않는다. 조절기 묶음은 spy 라 어느 그룹을 지났는지 볼 수 있다.
 */
public final class TossUpstreamFixture {

    public static final String BASE = "https://openapi.toss.test";
    public static final long USER = 1L;

    public final TossProperties props = new TossProperties();
    public final RestTemplate restTemplate;
    public final MockRestServiceServer server;
    public final BrokerTokenManager tokenManager = mock(BrokerTokenManager.class);
    public final ManualClock clock = new ManualClock(1_000_000L);
    public final TossRateLimiters rateLimiters = spy(new TossRateLimiters(clock, clock));
    public final TossHttpClient client;

    public final TossMarketApi marketApi;
    public final TossStockApi stockApi;
    public final TossTradingTrendApi tradingTrendApi;
    public final TossMarketInfoApi marketInfoApi;
    public final TossRankingApi rankingApi;
    public final TossIndicatorApi indicatorApi;
    public final TossSectorApi sectorApi;
    public final TossAccountApi accountApi;
    public final TossHistoryApi historyApi;

    public TossUpstreamFixture() {
        BrokerTokenManagers managers = mock(BrokerTokenManagers.class);
        given(managers.of(SecuritiesBroker.TOSS)).willReturn(tokenManager);
        HttpHeaders auth = new HttpHeaders();
        auth.setBearerAuth("tok");
        given(tokenManager.authHeaders(USER)).willReturn(auth);

        props.setBaseUrl(BASE);
        restTemplate = new TossHttpClientConfig().tossRestTemplate(props);
        server = MockRestServiceServer.bindTo(restTemplate).ignoreExpectOrder(false).build();
        client = new TossHttpClient(restTemplate, managers, props, rateLimiters);

        marketApi = new TossMarketApi(client);
        stockApi = new TossStockApi(client);
        tradingTrendApi = new TossTradingTrendApi(client);
        marketInfoApi = new TossMarketInfoApi(client);
        rankingApi = new TossRankingApi(client);
        indicatorApi = new TossIndicatorApi(client);
        sectorApi = new TossSectorApi(client);
        accountApi = new TossAccountApi(client);
        historyApi = new TossHistoryApi(client);
    }

    /** 이 가짜 상류 위의 진짜 토스 게이트웨이. {@code clock} 은 게이트웨이가 보는 "지금"(유량 조절기 시계와 따로). */
    public TossSecuritiesGateway gateway(java.time.Clock gatewayClock) {
        return new TossSecuritiesGateway(marketApi, marketInfoApi, stockApi, tradingTrendApi, accountApi, historyApi,
            new SecuritiesCacheProperties(),
            new SecuritiesAccountCache(new SecuritiesCacheProperties(), gatewayClock),
            gatewayClock);
    }

    /** {@code src/test/resources/toss/l1/<operationId>.json} — 문서(openapi.json)의 200 응답 예시 묶음. */
    public static String fixture(String operationId) {
        String path = "/toss/l1/" + operationId + ".json";
        try (InputStream in = TossUpstreamFixture.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("고정 응답 없음: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
