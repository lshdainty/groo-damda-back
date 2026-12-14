package io.groo.damda.namu.service;

import io.groo.damda.namu.api.NamuL1Apis;
import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.securities.client.BrokerTokenManager;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import io.groo.damda.securities.client.ratelimit.TestRateLimiters;
import io.groo.damda.securities.config.NamuHttpClientConfig;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.cache.SecuritiesAccountCache;
import io.groo.damda.securities.support.StockMasterStubs;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestTemplate;

import java.time.Clock;
import java.util.List;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 13b-0 시험이 쓰는 <b>가짜 상류</b> — 실제 증권사 키로 부르지 않는다. 운영과 같은 RestTemplate 에
 * {@link MockRestServiceServer} 를 붙이고, 진짜 {@link NamuHttpClient} 와 {@link StockMasterResolver}
 * (저장소만 목)를 쓴다. 그래서 실제 JSON 이 Jackson 을 지난다.
 */
final class NamuUpstreamFixture {

    static final String BASE = "https://api.nhplug.com:8443";

    final MockRestServiceServer server;
    final NamuHttpClient client;
    final NamuProperties properties = new NamuProperties();
    final SecuritiesCacheProperties cacheProperties = new SecuritiesCacheProperties();
    final StockMasterRepository stockMasterRepository = mock(StockMasterRepository.class);
    final StockMasterResolver resolver = new StockMasterResolver(stockMasterRepository);
    private final StockMasterStubs masters = new StockMasterStubs(stockMasterRepository);

    NamuUpstreamFixture(long... users) {
        this(TestRateLimiters.unlimited(), users);
    }

    /**
     * 조절기를 직접 끼운다 — 유량을 시험하는 테스트용.
     *
     * <p>429 벌점은 기본으로 끈다({@code rate-limit-backoff-ms=0}). 벌점 자체는 {@code NamuHttpClientTest} 와
     * 조절기 테스트가 보고, 여기 쓰는 테스트는 "429 뒤 다른 경로가 어떻게 되나" 를 상류 응답만으로 본다.
     */
    NamuUpstreamFixture(SlidingWindowRateLimiter limiter, long... users) {
        properties.setRateLimitBackoffMs(0);
        BrokerTokenManagers tokenManagers = mock(BrokerTokenManagers.class);
        BrokerTokenManager tokenManager = mock(BrokerTokenManager.class);
        given(tokenManagers.of(SecuritiesBroker.NAMU)).willReturn(tokenManager);
        for (long user : users) {
            HttpHeaders auth = new HttpHeaders();
            auth.setBearerAuth("tok-" + user);
            given(tokenManager.authHeaders(user)).willReturn(auth);
        }
        properties.setBaseUrl(BASE);
        RestTemplate restTemplate = new NamuHttpClientConfig().namuRestTemplate(properties);
        server = MockRestServiceServer.createServer(restTemplate);
        client = new NamuHttpClient(restTemplate, tokenManagers, properties, limiter);
    }

    /** 진짜 L1 API 여섯 개 — {@link #client} 위에 선다. */
    NamuL1Apis apis() {
        return NamuL1Apis.of(client);
    }

    /** 이 가짜 상류에 붙은 계좌 서비스. */
    NamuQueryServiceImpl queryService() {
        return queryService(client, properties);
    }

    /** 다른 클라이언트(유량 · 토큰을 따로 꾸민 것) 위에 계좌 서비스를 세운다. */
    static NamuQueryServiceImpl queryService(NamuHttpClient client, NamuProperties properties) {
        NamuL1Apis a = NamuL1Apis.of(client);
        return new NamuQueryServiceImpl(a.common(), a.krInquiry(), a.gbInquiry(), properties,
            new SecuritiesAccountCache(new SecuritiesCacheProperties(), Clock.systemUTC()));
    }

    /** 이 가짜 상류에 붙은 나무 게이트웨이(4a 시세 · 캔들 · 환율 · 장 상태 + 4b 상세 · 계좌 계열). */
    NamuSecuritiesGateway gateway(Clock clock) {
        return gateway(client, properties, clock);
    }

    static NamuSecuritiesGateway gateway(NamuHttpClient client, NamuProperties properties, Clock clock) {
        NamuL1Apis a = NamuL1Apis.of(client);
        NamuQueryServiceImpl q = queryService(client, properties);
        return new NamuSecuritiesGateway(a.krQuote(), a.gbQuote(), a.gbInquiry(), a.krInquiry(), a.common(), a.gold(), q,
            new NamuAccountDetailQueryServiceImpl(a.krInquiry(), a.gbInquiry(), q, properties, clock), properties, clock);
    }

    NamuMarketQueryServiceImpl marketService(NamuQueryService namuQueryService, Clock clock) {
        NamuL1Apis a = apis();
        return new NamuMarketQueryServiceImpl(a.krQuote(), a.gbInquiry(), namuQueryService, cacheProperties, clock);
    }

    NamuAccountDetailQueryServiceImpl accountDetailService(NamuQueryService namuQueryService, Clock clock) {
        NamuL1Apis a = apis();
        return new NamuAccountDetailQueryServiceImpl(a.krInquiry(), a.gbInquiry(), namuQueryService, properties, clock);
    }

    ResponseActions expect(String path) {
        return server.expect(requestTo(BASE + path)).andExpect(method(HttpMethod.POST));
    }

    static void respond(ResponseActions actions, String json) {
        actions.andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    void givenMaster(String symbol, StockMarket market, StockSecurityType type, String currency) {
        masters.add(StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
            market, symbol, null, null, symbol, symbol, type, currency)));
    }
}
