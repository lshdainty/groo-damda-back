package io.groo.damda.namu.service;

import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * {@code /api/v1/namu/**} 응답 모양이 L1 이전과 <b>같다</b>는 근거.
 *
 * <p>예전 구현은 나무 JSON 을 서비스마다 손으로 고른 몇 칸짜리 레코드({@code Map} · {@code *Raw} · {@code *Row})로 읽었다.
 * 지금은 L1 원본 DTO(문서의 모든 칸)를 거쳐 옮긴다. 그래서 같은 고정 응답을 두고 <b>예전 서비스가 낸 결과 JSON</b>을
 * 떠 두었다 — {@code src/test/resources/namu/shape/<서비스.메서드>.json} 의 {@code result} 는 이 PR 직전 main(f3492f5)의
 * 서비스를, 같은 파일의 {@code responses}(L1 고정 응답 · 일부 칸을 바꾼 것 · 연속조회 헤더)를 차례로 돌려주는 가짜 상류에
 * 붙여 부른 값이다. 지금 서비스를 같은 응답으로 불러 <b>null 칸까지 그대로</b> 같아야 한다. 상류 호출 순서도 같아야 한다
 * (경로까지 본다).
 *
 * <p><b>이 시험이 못 잡는 것</b> — 가짜 상류는 요청 본문과 무관하게 녹음한 응답을 돌려준다. 그래서 두 가지는 여기서 보이지 않는다
 * (#468 이 dev 실계좌에서 낸 회귀 두 건이 정확히 이 자리였다).
 * <ul>
 *   <li><b>요청 값에 따라 상류가 다른 값을 주는 경우</b> — 국내 기간별시세에 {@code view_main_yn=Y} 를 실어도 같은 봉이 돌아와
 *       종가가 KRX 공식 종가에서 벗어나는 것을 못 본다. 요청 본문은 {@code NamuCandleQueryTest} 가 본다.</li>
 *   <li><b>다른 API 로 옮긴 경우</b> — 한때 실현손익을 통합 API 로 옮기면서 예전 응답 값을 "문서가 같은 뜻으로 적은" 통합 API 칸에
 *       옮겨 실어 돌려줬다. 그 대응이 가정이었다 — 실제 통합 API 는 합계 칸의 뜻 · 줄 순서 · 숫자 소수 자리가 달랐는데, 가정을
 *       고정 응답에 넣었으니 결과가 같을 수밖에 없었다. 실현손익은 예전 API 로 되돌렸고, 실계좌 모양의 고정 응답으로
 *       {@code NamuAccountDetailQueryServiceImplTest} 가 따로 본다.</li>
 * </ul>
 *
 * <p>컨트롤러는 이 값을 {@code ApiResponse.success(...)} 로 감싸기만 하므로 컨트롤러 테스트({@code NamuApiControllerTest})와
 * 합치면 응답 본문이 예전과 같다.
 */
@DisplayName("나무 조회 응답 모양 — L1 이전과 같다")
class NamuQueryResponseShapeTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    /** golden 을 뜰 때와 같은 시계 — 호가 · 체결 시각의 "오늘" 이 같아야 한다. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-23T05:00:00Z"), ZoneOffset.UTC);
    private static final long USER = 1L;

    private record Services(NamuQueryServiceImpl q, NamuMarketQueryServiceImpl m, NamuAccountDetailQueryServiceImpl a) {
    }

    private static List<InstrumentRef> refs() {
        return List.of(new InstrumentRef(null, "005930"), new InstrumentRef(null, "AAPL"));
    }

    /** golden 파일 이름 → 지금 서비스를 부르는 법(golden 을 뜰 때와 같은 인자). */
    private static Map<String, Function<Services, Object>> calls() {
        Map<String, Function<Services, Object>> c = new LinkedHashMap<>();
        c.put("q.krPrice", s -> s.q().getKrPrice(USER, "005930", "KRX"));
        c.put("q.gbPrice", s -> s.q().getGbPrice(USER, "AAPL"));
        c.put("q.listQuotes", s -> s.q().getListQuotes(USER, refs()));
        c.put("q.prices", s -> s.q().getPrices(USER, refs()));
        c.put("q.freshPrices", s -> s.q().getFreshPrices(USER, refs()));
        c.put("q.candles.kr.day", s -> s.q().getCandles(USER, new CandleQuery("005930", CandleInterval.DAY_1, 2, null, null)));
        c.put("q.candles.kr.minute",
            s -> s.q().getCandles(USER, new CandleQuery("005930", CandleInterval.MINUTE_1, 2, null, null)));
        c.put("q.candles.gb.week",
            s -> s.q().getCandles(USER, new CandleQuery("AAPL", CandleInterval.WEEK_1, 2, "20261120", null)));
        c.put("q.accounts", s -> s.q().getAccounts(USER));
        c.put("q.resolveAccountNo", s -> s.q().resolveAccountNo(USER, null));
        c.put("q.holdings.krw", s -> s.q().getHoldings(USER, null, "KRW"));
        c.put("q.holdings.usd", s -> s.q().getHoldings(USER, null, "USD"));
        c.put("q.holdings.krw.empty", s -> s.q().getHoldings(USER, null, "KRW"));
        c.put("q.fx.balance", s -> s.q().getFxRate(USER, "USD"));
        c.put("q.fx.quoteFallback", s -> s.q().getFxRate(USER, "USD"));
        c.put("m.krQuote", s -> s.m().getKrQuote(USER, "005930"));
        c.put("m.krQuote.etf", s -> s.m().getKrQuote(USER, "069500"));
        c.put("m.gbQuote", s -> s.m().getGbQuote(USER, "AAPL"));
        c.put("m.gbQuote.extended", s -> s.m().getGbQuote(USER, "AAPL"));
        c.put("m.krExecutions", s -> s.m().getKrExecutions(USER, "005930", null));
        c.put("m.gbExecutions", s -> s.m().getGbExecutions(USER, "AAPL", 2));
        c.put("m.krInvestors", s -> s.m().getKrInvestors(USER, "005930", 5));
        c.put("m.etfComponents", s -> s.m().getEtfComponents(USER, "069500"));
        c.put("m.afterHours", s -> s.m().getKrAfterHours(USER, "005930"));
        c.put("m.margin", s -> s.m().getMargin(USER));
        c.put("a.assetStatus", s -> s.a().getAssetStatus(USER));
        c.put("a.realizedPnl", s -> s.a().getRealizedPnl(USER, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)));
        c.put("a.rights.scheduled", s -> s.a().getRights(USER, "scheduled", null));
        c.put("a.rights.scheduled.codeOnly", s -> s.a().getRights(USER, "scheduled", null));
        c.put("a.rights.held", s -> s.a().getRights(USER, "held", null));
        c.put("a.rights.held.twoPages", s -> s.a().getRights(USER, "held", LocalDate.of(2026, 1, 1)));
        return c;
    }

    @Test
    @DisplayName("바뀐 나무 서비스 메서드를 모두 다룬다 — 시세 · 계좌(NamuQueryService) · 상세(NamuMarketQueryService) · 계좌 자세히")
    void coversEveryChangedMethod() {
        assertThat(calls()).hasSize(31);
        assertThat(calls().keySet().stream().map(k -> k.split("\\.")[0] + "." + k.split("\\.")[1]).distinct())
            .containsExactlyInAnyOrder("q.krPrice", "q.gbPrice", "q.listQuotes", "q.prices", "q.freshPrices",
                "q.candles", "q.accounts", "q.resolveAccountNo", "q.holdings", "q.fx",
                "m.krQuote", "m.gbQuote", "m.krExecutions", "m.gbExecutions", "m.krInvestors", "m.etfComponents",
                "m.afterHours", "m.margin",
                "a.assetStatus", "a.realizedPnl", "a.rights");
    }

    @TestFactory
    @DisplayName("서비스 메서드 × golden — 예전 결과 JSON 과 같다(null 칸 포함) · 상류 호출 순서도 같다")
    Stream<DynamicTest> sameShapeAsBefore() {
        return calls().entrySet().stream().map(e -> DynamicTest.dynamicTest(e.getKey(), () -> {
            JsonNode golden = MAPPER.readTree(resource("/namu/shape/" + e.getKey() + ".json"));
            NamuUpstreamFixture up = new NamuUpstreamFixture(USER);
            up.givenMaster("005930", StockMarket.KOSPI, StockSecurityType.STOCK, "KRW");
            up.givenMaster("069500", StockMarket.KOSPI, StockSecurityType.ETF, "KRW");
            up.givenMaster("AAPL", StockMarket.NAS, StockSecurityType.STOCK, "USD");

            for (JsonNode recorded : golden.get("responses")) {
                String operationId = recorded.get("operationId").asString();
                JsonNode body = recorded.get("body");
                HttpHeaders headers = new HttpHeaders();
                recorded.get("headers").properties().forEach(h -> headers.set(h.getKey(), h.getValue().asString()));
                up.server.expect(requestTo(NamuUpstreamFixture.BASE + path(operationId)))
                    .andRespond(withSuccess(MAPPER.writeValueAsString(body), MediaType.APPLICATION_JSON).headers(headers));
            }

            NamuQueryServiceImpl q = up.queryService(CLOCK);
            Services services = new Services(q, up.marketService(q, CLOCK), up.accountDetailService(q, CLOCK));
            Object now = e.getValue().apply(services);
            up.server.verify();

            assertThat(MAPPER.readTree(MAPPER.writeValueAsString(now))).as(e.getKey())
                .isEqualTo(golden.get("result"));
        }));
    }

    /** 고정 응답 이름 → 경로. {@code <자산군><Inquiry|Quote><API>} — 계좌목록만 {@code /n2/acctinfo}. */
    private static String path(String operationId) {
        if ("commonAcctInfo".equals(operationId)) {
            return "/n2/acctinfo";
        }
        for (String asset : List.of("common", "krstock", "gbstock", "krgold")) {
            for (String kind : List.of("Inquiry", "Quote")) {
                String prefix = asset + kind;
                if (operationId.startsWith(prefix)) {
                    String op = operationId.substring(prefix.length());
                    return "/" + asset + "/" + kind.toLowerCase() + "/v1/" + Character.toLowerCase(op.charAt(0))
                        + op.substring(1);
                }
            }
        }
        throw new IllegalArgumentException(operationId);
    }

    private static String resource(String path) {
        try (InputStream in = NamuQueryResponseShapeTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("golden 없음: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
