package io.groo.damda.namu.api;

import io.groo.damda.namu.api.dto.NamuCommonApiDto;
import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuGbStockQuoteApiDto;
import io.groo.damda.namu.api.dto.NamuKrGoldApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockQuoteApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.namu.client.dto.NamuResponse;
import io.groo.damda.securities.client.BrokerTokenManager;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.client.ratelimit.RateLimitKey;
import io.groo.damda.securities.client.ratelimit.SlidingWindowRateLimiter;
import io.groo.damda.securities.client.ratelimit.TestRateLimiters;
import io.groo.damda.securities.config.NamuHttpClientConfig;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 나무 L1 — 조회 API 52개(공통 7 · 국내주식 25 · 해외주식 13 · 국내금현물 7)를 가짜 상류로 태운다(실제 키 아님).
 *
 * <p>API 마다 셋을 본다.
 * <ol>
 *   <li><b>요청</b> — {@code POST} · 경로 · 인증 헤더 · 본문이 정확히 {@code {"Input_0": {필수 칸}}} 인지
 *       (선택 칸은 null 로 두면 싣지 않는다).</li>
 *   <li><b>원본 DTO 파싱</b> — 받은 봉투를 다시 JSON 으로 쓴 것이 고정 응답과 같아야 한다(null 칸은 양쪽에서 걷고 비교).
 *       레코드가 문서 칸을 하나라도 빠뜨리거나 이름 · 블록(객체/배열)을 틀리면 여기서 깨진다.</li>
 *   <li><b>연속조회</b> — 연속조회 API 는 직전 표를 요청 헤더({@code cts} · {@code cts_flag})에 싣고, 응답 헤더의 표를
 *       {@link NamuHttpClient.NamuPage} 로 돌려주는지. 시세 API 는 헤더를 싣지 않는다.</li>
 * </ol>
 * 나무 문서(llms-full.txt)에는 응답 예시가 없다. 그래서 고정 응답 {@code src/test/resources/namu/l1/<operationId>.json} 은
 * 문서의 필드 목록(정본 스펙 openapi 와 1:1 대조)으로 만들었다 — 블록마다 모든 칸, 배열은 두 줄, 숫자 칸은 숫자.
 */
@DisplayName("나무 L1 API — 문서 필드로 만든 고정 응답")
class NamuL1ApiTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String BASE = "https://api.nhplug.com:8443";
    private static final long USER = 1L;

    /** 가짜 상류 — 운영과 같은 RestTemplate({@link NamuHttpClientConfig})에 MockRestServiceServer 를 붙인다. */
    private static final class Upstream {
        final MockRestServiceServer server;
        final SlidingWindowRateLimiter limiter = spy(TestRateLimiters.unlimited());
        final NamuCommonApi common;
        final NamuKrStockInquiryApi krInquiry;
        final NamuKrStockQuoteApi krQuote;
        final NamuGbStockInquiryApi gbInquiry;
        final NamuGbStockQuoteApi gbQuote;
        final NamuKrGoldApi gold;

        Upstream() {
            NamuProperties props = new NamuProperties();
            props.setBaseUrl(BASE);
            RestTemplate rt = new NamuHttpClientConfig().namuRestTemplate(props);
            server = MockRestServiceServer.bindTo(rt).ignoreExpectOrder(false).build();
            BrokerTokenManagers managers = mock(BrokerTokenManagers.class);
            BrokerTokenManager manager = mock(BrokerTokenManager.class);
            given(managers.of(SecuritiesBroker.NAMU)).willReturn(manager);
            HttpHeaders auth = new HttpHeaders();
            auth.setBearerAuth("tok");
            given(manager.authHeaders(USER)).willReturn(auth);
            NamuL1Apis apis = NamuL1Apis.of(new NamuHttpClient(rt, managers, props, limiter));
            common = apis.common();
            krInquiry = apis.krInquiry();
            krQuote = apis.krQuote();
            gbInquiry = apis.gbInquiry();
            gbQuote = apis.gbQuote();
            gold = apis.gold();
        }
    }

    /**
     * API 한 건 — 고정 응답 이름(operationId) · 경로 · 연속조회 여부 · 기대 {@code Input_0}(필수 칸) · 부르는 법.
     * 부르는 법의 둘째 인자는 연속조회 표(시세 API 는 쓰지 않는다).
     */
    private record Case(String operationId, String path, boolean continuation, String input,
                        BiFunction<Upstream, NamuHttpClient.Continuation, Object> call) {
    }

    private static List<Case> cases() {
        return List.of(
            // NamuCommonApi
            new Case("commonAcctInfo", "/n2/acctinfo", false, "{}",
                (api, c) -> api.common.acctInfo(USER)),
            new Case("commonInquiryTotalTransaction", "/common/inquiry/v1/totalTransaction", true, "{\"iqr_tp_cd\": \"2\", \"iqr_rge_cd\": \"2\", \"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\", \"iem_llf_cd\": \"2\", \"act_trd_dtl_cd\": \"2\"}",
                (api, c) -> api.common.totalTransaction(USER, new NamuCommonApiDto.TotalTransactionRequest("2", "2", "20212345678", "20261201", "20261201", "2", "2"), c)),
            new Case("commonInquiryDepositWithdrawal", "/common/inquiry/v1/depositWithdrawal", true, "{\"iqr_tp_cd\": \"2\", \"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\", \"act_trd_dtl_cd\": \"2\"}",
                (api, c) -> api.common.depositWithdrawal(USER, new NamuCommonApiDto.DepositWithdrawalRequest("2", "20212345678", "20261201", "20261201", "2"), c)),
            new Case("commonInquiryTradingPnl", "/common/inquiry/v1/tradingPnl", true, "{\"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\", \"bnc_tp_cd\": \"2\", \"dmt_ose_dit_cd\": \"2\", \"iqr_dit\": \"2\", \"fc_sec_trd_nat_cd\": \"2\"}",
                (api, c) -> api.common.tradingPnl(USER, new NamuCommonApiDto.TradingPnlRequest("20212345678", null, "20261201", "20261201", "2", "2", "2", "2", null), c)),
            new Case("commonInquiryDailyTradingPnl", "/common/inquiry/v1/dailyTradingPnl", true, "{\"act_no\": \"20212345678\", \"bnc_tp_cd\": \"2\", \"iqr_dit\": \"2\", \"fc_sec_trd_nat_cd\": \"2\", \"iem_cd\": \"005930\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\"}",
                (api, c) -> api.common.dailyTradingPnl(USER, new NamuCommonApiDto.DailyTradingPnlRequest("20212345678", "2", "2", "2", "005930", "20261201", "20261201"), c)),
            new Case("commonInquiryPeriodPnl", "/common/inquiry/v1/periodPnl", true, "{\"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\", \"bnc_tp_cd\": \"2\", \"dmt_ose_dit_cd\": \"2\", \"iqr_dit\": \"2\", \"fc_sec_trd_nat_cd\": \"2\"}",
                (api, c) -> api.common.periodPnl(USER, new NamuCommonApiDto.PeriodPnlRequest("20212345678", null, "20261201", "20261201", "2", "2", "2", "2", null), c)),
            new Case("commonInquiryPeriodPnlDetail", "/common/inquiry/v1/periodPnlDetail", true, "{\"act_no\": \"20212345678\", \"bnc_tp_cd\": \"2\", \"iqr_dit\": \"2\", \"orr_dt\": \"20261201\", \"fc_sec_trd_nat_cd\": \"2\", \"cur_cd\": \"USD\"}",
                (api, c) -> api.common.periodPnlDetail(USER, new NamuCommonApiDto.PeriodPnlDetailRequest("20212345678", "2", "2", "20261201", "2", "USD"), c)),
            // NamuKrStockInquiryApi
            new Case("krstockInquiryDailyOrderExecution", "/krstock/inquiry/v1/dailyOrderExecution", true, "{\"orr_dt\": \"20261201\", \"act_no\": \"20212345678\", \"orr_mkt_cd\": \"2\"}",
                (api, c) -> api.krInquiry.dailyOrderExecution(USER, new NamuKrStockInquiryApiDto.DailyOrderExecutionRequest("20261201", "20212345678", null, "2", null), c)),
            new Case("krstockInquiryBalance", "/krstock/inquiry/v1/balance", true, "{\"act_no\": \"20212345678\", \"bnc_bse_cd\": \"2\", \"ltg_aot_dit_cd\": \"2\", \"aet_bse\": \"자산기준\", \"qut_dit_cd\": \"2\", \"aly_qut_cd\": \"2\"}",
                (api, c) -> api.krInquiry.balance(USER, new NamuKrStockInquiryApiDto.BalanceRequest("20212345678", "2", "2", "자산기준", "2", "2"), c)),
            new Case("krstockInquiryBuyableQuantity", "/krstock/inquiry/v1/buyableQuantity", true, "{\"ost_dit_cd\": \"2\", \"act_no\": \"20212345678\", \"iem_cd\": \"005930\", \"nmn_pr_tp_cd\": \"2\"}",
                (api, c) -> api.krInquiry.buyableQuantity(USER, new NamuKrStockInquiryApiDto.BuyableQuantityRequest("2", "20212345678", "005930", "2", null, null, null), c)),
            new Case("krstockInquirySellableQuantity", "/krstock/inquiry/v1/sellableQuantity", true, "{\"act_no\": \"20212345678\", \"iem_cd\": \"005930\", \"cfd_lon_cd\": \"2\"}",
                (api, c) -> api.krInquiry.sellableQuantity(USER, new NamuKrStockInquiryApiDto.SellableQuantityRequest("20212345678", "005930", null, "2"), c)),
            new Case("krstockInquiryShortSellableQuantity", "/krstock/inquiry/v1/shortSellableQuantity", true, "{}",
                (api, c) -> api.krInquiry.shortSellableQuantity(USER, new NamuKrStockInquiryApiDto.ShortSellableQuantityRequest(null), c)),
            new Case("krstockInquiryReservedInquiry", "/krstock/inquiry/v1/reservedInquiry", true, "{\"act_no\": \"20212345678\", \"sby_dit_cd\": \"2\", \"bkg_orr_tp_cd\": \"2\"}",
                (api, c) -> api.krInquiry.reservedInquiry(USER, new NamuKrStockInquiryApiDto.ReservedInquiryRequest(null, "20212345678", null, "2", null, "2", null), c)),
            new Case("krstockInquiryRealizedPnl", "/krstock/inquiry/v1/realizedPnl", true, "{\"act_no\": \"20212345678\", \"iqr_dit_cd1\": \"조회구분코드1\", \"fee_dit_cd\": \"2\", \"qut_dit_cd\": \"2\", \"aly_qut_cd\": \"2\"}",
                (api, c) -> api.krInquiry.realizedPnl(USER, new NamuKrStockInquiryApiDto.RealizedPnlRequest("20212345678", "조회구분코드1", "2", "2", "2"), c)),
            new Case("krstockInquiryAssetStatus", "/krstock/inquiry/v1/assetStatus", true, "{\"act_no\": \"20212345678\", \"eal_aly_cd\": \"2\", \"aet_bse\": \"자산기준\", \"qut_dit_cd\": \"2\", \"aly_qut_cd\": \"2\"}",
                (api, c) -> api.krInquiry.assetStatus(USER, new NamuKrStockInquiryApiDto.AssetStatusRequest("20212345678", "2", "자산기준", "2", "2"), c)),
            new Case("krstockInquiryDailyPnl", "/krstock/inquiry/v1/dailyPnl", true, "{\"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\"}",
                (api, c) -> api.krInquiry.dailyPnl(USER, new NamuKrStockInquiryApiDto.DailyPnlRequest("20212345678", null, "20261201", "20261201"), c)),
            new Case("krstockInquiryTradingPnl", "/krstock/inquiry/v1/tradingPnl", true, "{\"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\"}",
                (api, c) -> api.krInquiry.tradingPnl(USER, new NamuKrStockInquiryApiDto.TradingPnlRequest("20212345678", "20261201", "20261201"), c)),
            new Case("krstockInquiryDailyTradingPnl", "/krstock/inquiry/v1/dailyTradingPnl", true, "{\"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\", \"iem_cd\": \"005930\"}",
                (api, c) -> api.krInquiry.dailyTradingPnl(USER, new NamuKrStockInquiryApiDto.DailyTradingPnlRequest("20212345678", "20261201", "20261201", "005930"), c)),
            new Case("krstockInquiryIntegratedMargin", "/krstock/inquiry/v1/integratedMargin", true, "{\"act_no\": \"20212345678\"}",
                (api, c) -> api.krInquiry.integratedMargin(USER, new NamuKrStockInquiryApiDto.IntegratedMarginRequest("20212345678"), c)),
            new Case("krstockInquiryRightsHeld", "/krstock/inquiry/v1/rightsHeld", true, "{\"act_no\": \"20212345678\"}",
                (api, c) -> api.krInquiry.rightsHeld(USER, new NamuKrStockInquiryApiDto.RightsHeldRequest(null, "20212345678", null), c)),
            new Case("krstockInquiryRightsScheduled", "/krstock/inquiry/v1/rightsScheduled", true, "{\"act_no\": \"20212345678\"}",
                (api, c) -> api.krInquiry.rightsScheduled(USER, new NamuKrStockInquiryApiDto.RightsScheduledRequest("20212345678"), c)),
            // NamuKrStockQuoteApi
            new Case("krstockQuoteCurrentPrice", "/krstock/quote/v1/currentPrice", false, "{\"market_cd\": \"2\", \"iem_cd\": \"005930\"}",
                (api, c) -> api.krQuote.currentPrice(USER, new NamuKrStockQuoteApiDto.CurrentPriceRequest("2", "005930"))),
            new Case("krstockQuoteCurrentExecution", "/krstock/quote/v1/currentExecution", false, "{\"market_cd\": \"2\", \"iem_cd\": \"005930\", \"view_main_yn\": \"Y\"}",
                (api, c) -> api.krQuote.currentExecution(USER, new NamuKrStockQuoteApiDto.CurrentExecutionRequest("2", "005930", null, "Y"))),
            new Case("krstockQuoteCurrentDaily", "/krstock/quote/v1/currentDaily", false, "{\"market_cd\": \"2\", \"iem_cd\": \"005930\", \"view_main_yn\": \"Y\"}",
                (api, c) -> api.krQuote.currentDaily(USER, new NamuKrStockQuoteApiDto.CurrentDailyRequest("2", "005930", null, "Y"))),
            new Case("krstockQuoteCurrentInvestor", "/krstock/quote/v1/currentInvestor", false, "{\"market_cd\": \"2\", \"iem_cd\": \"005930\", \"array_cnt\": \"요청건수\"}",
                (api, c) -> api.krQuote.currentInvestor(USER, new NamuKrStockQuoteApiDto.CurrentInvestorRequest("2", "005930", "요청건수"))),
            new Case("krstockQuotePeriod", "/krstock/quote/v1/period", false, "{\"market_cd\": \"2\", \"iem_cd\": \"005930\", \"view_main_yn\": \"Y\"}",
                (api, c) -> api.krQuote.period(USER, new NamuKrStockQuoteApiDto.PeriodRequest("2", "005930", null, null, null, null, null, null, null, null, null, null, null, null, null, "Y"))),
            new Case("krstockQuoteAfterHoursCurrent", "/krstock/quote/v1/afterHoursCurrent", false, "{\"iem_cd\": \"005930\"}",
                (api, c) -> api.krQuote.afterHoursCurrent(USER, new NamuKrStockQuoteApiDto.AfterHoursCurrentRequest("005930"))),
            new Case("krstockQuoteCurrentAfterHoursDaily", "/krstock/quote/v1/currentAfterHoursDaily", false, "{\"iem_cd\": \"005930\", \"date\": \"20261201\", \"array_cnt\": \"읽을갯수\", \"maxavg\": \"최대이평\", \"gubun\": \"구분\"}",
                (api, c) -> api.krQuote.currentAfterHoursDaily(USER, new NamuKrStockQuoteApiDto.CurrentAfterHoursDailyRequest("005930", "20261201", "읽을갯수", "최대이평", "구분"))),
            new Case("krstockQuoteCurrentAfterHoursExecution", "/krstock/quote/v1/currentAfterHoursExecution", false, "{\"iem_cd\": \"005930\"}",
                (api, c) -> api.krQuote.currentAfterHoursExecution(USER, new NamuKrStockQuoteApiDto.CurrentAfterHoursExecutionRequest("005930"))),
            new Case("krstockQuoteAfterHoursExpected", "/krstock/quote/v1/afterHoursExpected", false, "{\"iem_cd\": \"005930\"}",
                (api, c) -> api.krQuote.afterHoursExpected(USER, new NamuKrStockQuoteApiDto.AfterHoursExpectedRequest("005930"))),
            new Case("krstockQuoteEtfCurrent", "/krstock/quote/v1/etfCurrent", false, "{\"iem_cd\": \"005930\"}",
                (api, c) -> api.krQuote.etfCurrent(USER, new NamuKrStockQuoteApiDto.EtfCurrentRequest("005930"))),
            new Case("krstockQuoteEtfComponents", "/krstock/quote/v1/etfComponents", false, "{\"iem_cd\": \"005930\"}",
                (api, c) -> api.krQuote.etfComponents(USER, new NamuKrStockQuoteApiDto.EtfComponentsRequest("005930"))),
            // NamuGbStockInquiryApi
            new Case("gbstockInquiryBuyableAmount", "/gbstock/inquiry/v1/buyableAmount", true, "{\"act_no\": \"20212345678\", \"pcs_dit\": \"2\", \"fc_sec_trd_nat_cd\": \"2\", \"iem_cd\": \"AAPL\", \"wtm_cur_knd_cd\": \"2\", \"oss_orr_knd_cd\": \"2\", \"ahi_nmn_pr_tp_cd\": \"2\"}",
                (api, c) -> api.gbInquiry.buyableAmount(USER, new NamuGbStockInquiryApiDto.BuyableAmountRequest("20212345678", "2", "2", "AAPL", null, "2", "2", "2", null, null), c)),
            new Case("gbstockInquiryUnexecuted", "/gbstock/inquiry/v1/unexecuted", true, "{\"orr_dt\": \"20261201\", \"act_no\": \"20212345678\", \"oss_sby_dit_cd\": \"2\", \"sot_dit\": \"2\", \"ost_cns_dit\": \"2\"}",
                (api, c) -> api.gbInquiry.unexecuted(USER, new NamuGbStockInquiryApiDto.UnexecutedRequest("20261201", "20212345678", null, "2", "2", null, "2", null), c)),
            new Case("gbstockInquiryBalance", "/gbstock/inquiry/v1/balance", true, "{\"act_no\": \"20212345678\", \"qut_iqr_dit_cd\": \"2\", \"fc_sec_trd_nat_cd\": \"2\", \"cur_cd\": \"USD\"}",
                (api, c) -> api.gbInquiry.balance(USER, new NamuGbStockInquiryApiDto.BalanceRequest("20212345678", "2", "2", "USD", null), c)),
            new Case("gbstockInquiryReservedInquiry", "/gbstock/inquiry/v1/reservedInquiry", true, "{\"fc_mkt_dit_cd\": \"2\", \"bkg_orr_dt\": \"20261201\", \"act_no\": \"20212345678\", \"sby_dit_cd\": \"2\", \"bkg_orr_can_yn\": \"Y\", \"oss_orr_knd_cd\": \"2\", \"bkg_orr_tp_cd\": \"2\", \"wtm_cur_knd_cd\": \"2\"}",
                (api, c) -> api.gbInquiry.reservedInquiry(USER, new NamuGbStockInquiryApiDto.ReservedInquiryRequest("2", "20261201", "20212345678", null, "2", "Y", "2", "2", "2"), c)),
            new Case("gbstockInquiryStopReservedInquiry", "/gbstock/inquiry/v1/stopReservedInquiry", true, "{\"bkg_orr_dt\": \"20261201\", \"act_no\": \"20212345678\", \"cns_dit_cd\": \"2\", \"bkg_orr_can_yn\": \"Y\", \"nmn_pr_tp_cd\": \"2\"}",
                (api, c) -> api.gbInquiry.stopReservedInquiry(USER, new NamuGbStockInquiryApiDto.StopReservedInquiryRequest("20261201", "20212345678", "2", "Y", "2"), c)),
            new Case("gbstockInquiryDailyTransaction", "/gbstock/inquiry/v1/dailyTransaction", true, "{\"act_no\": \"20212345678\", \"iqr_sta_dt\": \"20261201\", \"iqr_end_dt\": \"20261201\", \"act_trd_cfc_cd\": \"2\", \"iem_mlf_cd\": \"2\"}",
                (api, c) -> api.gbInquiry.dailyTransaction(USER, new NamuGbStockInquiryApiDto.DailyTransactionRequest("20212345678", "20261201", "20261201", "2", "2", null), c)),
            new Case("gbstockInquiryPeriodPnl", "/gbstock/inquiry/v1/periodPnl", true, "{\"act_no\": \"20212345678\", \"iqr_dit\": \"2\", \"sta_orr_dt\": \"20261201\", \"end_orr_dt\": \"20261201\"}",
                (api, c) -> api.gbInquiry.periodPnl(USER, new NamuGbStockInquiryApiDto.PeriodPnlRequest("20212345678", "2", "20261201", "20261201", null, null, null), c)),
            new Case("gbstockInquiryPeriodPnlDetail", "/gbstock/inquiry/v1/periodPnlDetail", true, "{\"act_no\": \"20212345678\", \"iqr_dit\": \"2\", \"orr_dt\": \"20261201\", \"fc_sec_trd_nat_cd\": \"2\", \"trd_cur_cd\": \"USD\"}",
                (api, c) -> api.gbInquiry.periodPnlDetail(USER, new NamuGbStockInquiryApiDto.PeriodPnlDetailRequest("20212345678", "2", null, "20261201", "2", "USD"), c)),
            new Case("gbstockInquiryMargin", "/gbstock/inquiry/v1/margin", true, "{\"act_no\": \"20212345678\"}",
                (api, c) -> api.gbInquiry.margin(USER, new NamuGbStockInquiryApiDto.MarginRequest("20212345678"), c)),
            // NamuGbStockQuoteApi
            new Case("gbstockQuoteCurrent", "/gbstock/quote/v1/current", false, "{\"iem_cd\": \"AAPL\"}",
                (api, c) -> api.gbQuote.current(USER, new NamuGbStockQuoteApiDto.CurrentRequest("AAPL"))),
            new Case("gbstockQuoteExecutionTrend", "/gbstock/quote/v1/executionTrend", false, "{\"period_type\": \"기간구분\", \"req_cnt\": 1, \"iem_cd\": \"AAPL\"}",
                (api, c) -> api.gbQuote.executionTrend(USER, new NamuGbStockQuoteApiDto.ExecutionTrendRequest("기간구분", new BigDecimal("1"), "AAPL"))),
            new Case("gbstockQuotePeriod", "/gbstock/quote/v1/period", false, "{\"iem_cd\": \"AAPL\", \"end_dt\": \"20261201\", \"count\": \"조회건수\", \"maxavg\": \"최대이평\", \"gubun\": \"조회구분\", \"xtick\": \"조회단위\", \"today_cls\": \"2\", \"market_cls\": \"2\"}",
                (api, c) -> api.gbQuote.period(USER, new NamuGbStockQuoteApiDto.PeriodRequest("AAPL", "20261201", "조회건수", "최대이평", "조회구분", "조회단위", "2", "2"))),
            new Case("gbstockQuoteSymbolIndexFxPeriod", "/gbstock/quote/v1/symbolIndexFxPeriod", false, "{\"iem_cd\": \"AAPL\", \"end_dt\": \"20261201\", \"array_cnt\": \"조회건수\", \"maxavg\": \"최대이평\", \"gubun\": \"조회구분\", \"today_cls\": \"2\"}",
                (api, c) -> api.gbQuote.symbolIndexFxPeriod(USER, new NamuGbStockQuoteApiDto.SymbolIndexFxPeriodRequest("AAPL", "20261201", "조회건수", "최대이평", "조회구분", null, "2", null))),
            // NamuKrGoldApi
            new Case("krgoldInquiryGoldOrderableQuantity", "/krgold/inquiry/v1/goldOrderableQuantity", true, "{\"act_no\": \"20212345678\", \"sby_dit_cd\": \"2\", \"iem_cd\": \"M04020000\"}",
                (api, c) -> api.gold.goldOrderableQuantity(USER, new NamuKrGoldApiDto.GoldOrderableQuantityRequest("20212345678", "2", null, "M04020000"), c)),
            new Case("krgoldInquiryGoldExecution", "/krgold/inquiry/v1/goldExecution", true, "{\"orr_dt\": \"20261201\", \"act_no\": \"20212345678\", \"ost_cns_dit\": \"2\"}",
                (api, c) -> api.gold.goldExecution(USER, new NamuKrGoldApiDto.GoldExecutionRequest("20261201", "20212345678", null, null, "2"), c)),
            new Case("krgoldInquiryGoldDepositAndBalance", "/krgold/inquiry/v1/goldDepositAndBalance", true, "{\"act_no\": \"20212345678\"}",
                (api, c) -> api.gold.goldDepositAndBalance(USER, new NamuKrGoldApiDto.GoldDepositAndBalanceRequest("20212345678"), c)),
            new Case("krgoldQuoteGoldCurrent", "/krgold/quote/v1/goldCurrent", false, "{\"iem_cd\": \"M04020000\"}",
                (api, c) -> api.gold.goldCurrent(USER, new NamuKrGoldApiDto.GoldCurrentRequest("M04020000"))),
            new Case("krgoldQuoteGoldDailyInvestorTrade", "/krgold/quote/v1/goldDailyInvestorTrade", false, "{\"iem_cd\": \"M04020000\", \"cnt\": \"읽을갯수\"}",
                (api, c) -> api.gold.goldDailyInvestorTrade(USER, new NamuKrGoldApiDto.GoldDailyInvestorTradeRequest("M04020000", "읽을갯수"))),
            new Case("krgoldQuoteGoldDailyTrend", "/krgold/quote/v1/goldDailyTrend", false, "{\"iem_cd\": \"M04020000\"}",
                (api, c) -> api.gold.goldDailyTrend(USER, new NamuKrGoldApiDto.GoldDailyTrendRequest("M04020000", null, null, null))),
            new Case("krgoldQuoteGoldVolatilityTrade", "/krgold/quote/v1/goldVolatilityTrade", false, "{\"iem_cd\": \"M04020000\", \"array_cnt\": \"조회개수\"}",
                (api, c) -> api.gold.goldVolatilityTrade(USER, new NamuKrGoldApiDto.GoldVolatilityTradeRequest("M04020000", "조회개수")))
        );
    }

    @Test
    @DisplayName("조회 API 52개를 모두 다룬다 — 공통 7 · 국내주식 25(조회 14 · 시세 11) · 해외주식 13(조회 9 · 시세 4) · 금현물 7")
    void coversEveryReadApi() {
        assertThat(cases()).hasSize(52);
        assertThat(cases().stream().map(Case::path).collect(Collectors.toSet())).hasSize(52);
        Map<String, Long> byAsset = cases().stream().collect(Collectors.groupingBy(
            c -> c.path().startsWith("/n2/") ? "common" : c.path().split("/")[1], Collectors.counting()));
        assertThat(byAsset).containsExactlyInAnyOrderEntriesOf(
            Map.of("common", 7L, "krstock", 25L, "gbstock", 13L, "krgold", 7L));
        // 주문 · 정정 · 취소 · 예약주문 접수/취소는 만들지 않는다(조회만).
        assertThat(cases()).noneMatch(c -> c.path().contains("/order/"));
        // 연속조회는 조회(inquiry)만 — 시세(quote) · 계좌목록은 아니다(문서).
        assertThat(cases()).allMatch(c -> c.continuation() == c.path().contains("/inquiry/"));
    }

    @TestFactory
    @DisplayName("API 마다 — 요청 본문 · 원본 DTO 파싱 · 연속조회 헤더")
    Stream<DynamicTest> everyApi() {
        return cases().stream().map(c -> DynamicTest.dynamicTest(c.operationId() + " " + c.path(), () -> run(c)));
    }

    private static void run(Case c) {
        Upstream up = new Upstream();
        JsonNode envelope = MAPPER.readTree(fixture(c.operationId()));
        NamuHttpClient.Continuation previous = c.continuation() ? new NamuHttpClient.Continuation("K1", "Y") : null;

        var expect = up.server.expect(requestTo(BASE + c.path()))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer tok"))
            .andExpect(request -> assertThat(MAPPER.readTree(((MockClientHttpRequest) request).getBodyAsString()))
                .as(c.operationId() + " 본문")
                .isEqualTo(MAPPER.readTree("{\"Input_0\":" + c.input() + "}")));
        expect = c.continuation()
            ? expect.andExpect(header("cts", "K1")).andExpect(header("cts_flag", "Y"))
            : expect.andExpect(headerDoesNotExist("cts"));
        HttpHeaders next = new HttpHeaders();
        if (c.continuation()) {
            next.set("cts", "K2");
            next.set("cts_flag", "Y");
        }
        expect.andRespond(withSuccess(MAPPER.writeValueAsString(envelope), MediaType.APPLICATION_JSON).headers(next));

        Object result = c.call().apply(up, previous);

        up.server.verify();
        Object body = result;
        if (c.continuation()) {
            assertThat(result).isInstanceOf(NamuHttpClient.NamuPage.class);
            NamuHttpClient.NamuPage<?> page = (NamuHttpClient.NamuPage<?>) result;
            assertThat(page.next()).as(c.operationId() + " 다음 쪽 표").isEqualTo(new NamuHttpClient.Continuation("K2", "Y"));
            body = page.body();
        }
        assertThat(body).isInstanceOf(NamuResponse.class);
        assertThat(((NamuResponse) body).isSuccess()).isTrue();
        assertThat(((NamuResponse) body).hasPayload()).isTrue();
        JsonNode actual = stripNulls(MAPPER.readTree(MAPPER.writeValueAsString(body)));
        assertThat(actual).as(c.operationId() + " 원본 DTO ↔ 고정 응답").isEqualTo(stripNulls(envelope));
        // 나무는 그룹 없이 전 API 합산 한도다 — 모든 호출이 같은 조절기 · 같은 사용자 키를 한 번 지난다.
        verify(up.limiter, times(1)).acquire(eq(RateLimitKey.of(SecuritiesBroker.NAMU, USER)), any(Duration.class));
    }

    /** null 칸을 걷는다 — 레코드는 없는 칸을 null 로 쓴다. */
    private static JsonNode stripNulls(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            ObjectNode out = MAPPER.createObjectNode();
            for (Map.Entry<String, JsonNode> e : obj.properties()) {
                if (!e.getValue().isNull()) {
                    out.set(e.getKey(), stripNulls(e.getValue()));
                }
            }
            return out;
        }
        if (node instanceof ArrayNode arr) {
            ArrayNode out = MAPPER.createArrayNode();
            arr.forEach(n -> out.add(stripNulls(n)));
            return out;
        }
        return node;
    }

    static String fixture(String operationId) {
        String path = "/namu/l1/" + operationId + ".json";
        try (InputStream in = NamuL1ApiTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("고정 응답 없음: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // === 나무 매퍼의 너그러움(NamuJson) — 문서와 실제가 조금 어긋나도 응답이 통째로 죽지 않는다 ===

    @Test
    @DisplayName("객체 블록에 원소 하나짜리 배열 · 빈 배열이 와도 읽는다 — 기간별시세 Output_0 이 #254 를 낸 자리")
    void objectBlockAcceptsSingleElementArray() {
        Upstream up = new Upstream();
        up.server.expect(requestTo(BASE + "/krstock/quote/v1/period")).andRespond(withSuccess("""
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":[{"iem_cd":"005930","eps":"5600"}],
             "Output_1":[{"bsop_date":"20261023","stck_prpr":"70000"}]}
            """, MediaType.APPLICATION_JSON));
        up.server.expect(requestTo(BASE + "/krstock/quote/v1/period")).andRespond(withSuccess("""
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":[],"Output_1":[{"bsop_date":"20261023"}]}
            """, MediaType.APPLICATION_JSON));
        var req = new NamuKrStockQuoteApiDto.PeriodRequest("KRX", "005930", null, null, null, null, null, null, null,
            null, null, null, null, null, null, "Y");

        assertThat(up.krQuote.period(USER, req).output0().eps()).isEqualTo("5600");
        assertThat(up.krQuote.period(USER, req).output0()).isNull();
    }

    @Test
    @DisplayName("배열 블록에 객체 하나가 와도 한 줄 목록으로 읽는다 — 해외 기간별시세 Output_0(문서는 배열)")
    void arrayBlockAcceptsSingleObject() {
        Upstream up = new Upstream();
        up.server.expect(requestTo(BASE + "/gbstock/quote/v1/period")).andRespond(withSuccess("""
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":{"iem_cd":"AAPL"},"Output_1":[{"trade_date":"20261023"}]}
            """, MediaType.APPLICATION_JSON));

        var res = up.gbQuote.period(USER, new NamuGbStockQuoteApiDto.PeriodRequest("AAPL", "20261023", "1", "020", "3",
            "0001", "0", "1"));

        assertThat(res.output0()).singleElement().extracting(NamuGbStockQuoteApiDto.PeriodOutput0::iem_cd)
            .isEqualTo("AAPL");
    }

    @Test
    @DisplayName("숫자 칸 — 문자열 숫자 · 공백은 읽고, 비었거나 숫자가 아니면 그 칸만 null(응답은 산다). 자릿수는 그대로")
    void numericFieldsAreLenient() {
        Upstream up = new Upstream();
        up.server.expect(requestTo(BASE + "/krstock/quote/v1/afterHoursCurrent")).andRespond(withSuccess("""
            {"rsp_cd":"00000","rsp_msg":"ok","Output_0":{"ovtm_untp_prpr":" 70100 ","ovtm_prdy_vrss":"",
             "ovtm_prdy_ctrt":"-","ovtm_untp_vol":12.50,"prdy_vrss_sign":"2"}}
            """, MediaType.APPLICATION_JSON));

        var o = up.krQuote.afterHoursCurrent(USER, new NamuKrStockQuoteApiDto.AfterHoursCurrentRequest("005930")).output0();

        assertThat(o.ovtm_untp_prpr()).isEqualTo(new BigDecimal("70100"));
        assertThat(o.ovtm_prdy_vrss()).isNull();
        assertThat(o.ovtm_prdy_ctrt()).isNull();
        assertThat(o.ovtm_untp_vol().toPlainString()).isEqualTo("12.50");
        assertThat(o.prdy_vrss_sign()).isEqualTo("2");
    }

    @Test
    @DisplayName("현재가 두 건은 유량 자리 대기 상한을 호출부가 정할 수 있다 — 시세 묶음의 시간 예산")
    void priceCallsAcceptMaxWait() {
        Upstream up = new Upstream();
        up.server.expect(requestTo(BASE + "/krstock/quote/v1/currentPrice")).andRespond(withSuccess(
            fixture("krstockQuoteCurrentPrice"), MediaType.APPLICATION_JSON));
        up.server.expect(requestTo(BASE + "/gbstock/quote/v1/current")).andRespond(withSuccess(
            fixture("gbstockQuoteCurrent"), MediaType.APPLICATION_JSON));

        assertThat(up.krQuote.currentPrice(USER, new NamuKrStockQuoteApiDto.CurrentPriceRequest("KRX", "005930"),
            Duration.ofMillis(300)).output0()).isNotNull();
        assertThat(up.gbQuote.current(USER, new NamuGbStockQuoteApiDto.CurrentRequest("AAPL"),
            Duration.ofMillis(300)).output0()).isNotNull();
        verify(up.limiter, times(2)).acquire(any(), eq(Duration.ofMillis(300)));
        up.server.verify();
    }

    @Test
    @DisplayName("첫 쪽(표 null)은 연속조회 헤더를 싣지 않고, 마지막 쪽(cts_flag=N · 헤더 없음)은 다음 표가 없다")
    void firstAndLastPage() {
        Upstream up = new Upstream();
        HttpHeaders last = new HttpHeaders();
        last.set("cts", "K9");
        last.set("cts_flag", "N");
        up.server.expect(requestTo(BASE + "/krgold/inquiry/v1/goldDepositAndBalance"))
            .andExpect(headerDoesNotExist("cts"))
            .andExpect(headerDoesNotExist("cts_flag"))
            .andRespond(withSuccess(fixture("krgoldInquiryGoldDepositAndBalance"), MediaType.APPLICATION_JSON)
                .headers(last));
        up.server.expect(requestTo(BASE + "/krgold/inquiry/v1/goldDepositAndBalance"))
            .andRespond(withSuccess(fixture("krgoldInquiryGoldDepositAndBalance"), MediaType.APPLICATION_JSON));

        var input = new NamuKrGoldApiDto.GoldDepositAndBalanceRequest("20212345678");
        NamuHttpClient.NamuPage<NamuKrGoldApiDto.GoldDepositAndBalanceResponse> page = up.gold.goldDepositAndBalance(
            USER, input, null);
        assertThat(page.cts()).isEqualTo("K9");
        assertThat(page.next()).isNull();
        assertThat(up.gold.goldDepositAndBalance(USER, input, null).next()).isNull();
        up.server.verify();
    }

    @Test
    @DisplayName("계좌목록은 블록(Output_0 배열) 밖의 cust_no 도 문서대로 읽는다")
    void acctInfoTopLevelField() {
        Upstream up = new Upstream();
        up.server.expect(requestTo(BASE + "/n2/acctinfo")).andRespond(withSuccess("""
            {"rsp_cd":"00000","rsp_msg":"ok","cust_no":"000123456",
             "Output_0":[{"acct_no":"20212345678","acct_type":"01"},{"acct_no":"20212345603","acct_type":"03"}]}
            """, MediaType.APPLICATION_JSON));

        NamuCommonApiDto.AcctInfoResponse res = up.common.acctInfo(USER);

        assertThat(res.cust_no()).isEqualTo("000123456");
        assertThat(res.output0()).extracting(NamuCommonApiDto.AcctInfoOutput0::acct_type).containsExactly("01", "03");
    }

    @Test
    @DisplayName("통합 손익 API 는 블록 순서가 예전 API 와 반대다 — Output_0 = 목록(배열) · Output_1 = 합계(객체)")
    void integratedPnlBlockOrder() {
        Upstream up = new Upstream();
        up.server.expect(requestTo(BASE + "/common/inquiry/v1/tradingPnl")).andRespond(withSuccess(
            fixture("commonInquiryTradingPnl"), MediaType.APPLICATION_JSON));
        up.server.expect(requestTo(BASE + "/krstock/inquiry/v1/tradingPnl")).andRespond(withSuccess(
            fixture("krstockInquiryTradingPnl"), MediaType.APPLICATION_JSON));

        var common = up.common.tradingPnl(USER, new NamuCommonApiDto.TradingPnlRequest("1", null, "20261101",
            "20261130", "0", "1", "1", "000", null), null).body();
        var kr = up.krInquiry.tradingPnl(USER, new NamuKrStockInquiryApiDto.TradingPnlRequest("1", "20261101",
            "20261130"), null).body();

        assertThat(common.output0()).hasSize(2);
        assertThat(common.output1().fc_rzt_pls_sum()).isNotNull();
        assertThat(kr.output0().pls_amt()).isNotNull();
        assertThat(kr.output1()).hasSize(2);
    }
}
