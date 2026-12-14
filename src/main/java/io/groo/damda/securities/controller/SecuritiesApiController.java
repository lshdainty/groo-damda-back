package io.groo.damda.securities.controller;

import io.groo.core.controller.ApiResponse;
import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.InvalidValueException;
import io.groo.core.security.LoginUser;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.security.principal.UserPrincipal;
import io.groo.damda.securities.service.SecuritiesAccountService;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.Orderbook;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.QuoteBundle;
import io.groo.damda.securities.service.dto.RealizedPnl;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.service.dto.SecuritiesCandle;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.SecuritiesTrade;
import io.groo.damda.securities.service.dto.SecuritiesTransaction;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesOrderGroup;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 증권사 무관 조회 — 시세 · 캔들 · 환율(공개 API 3경로, {@code ApiTokenAuthenticationFilter} 허용 목록)과 4b 의 종목 상세 ·
 * 호가 · 체결 · 투자자 · 장 상태 · 종목 정보 · 계좌 계열.
 *
 * <p><b>공개 3경로의 응답 모양을 바꾸지 않는다 — 칸을 더하기만 한다.</b> API 토큰으로 외부 프로그램이 부르는 계약이라
 * 옛 칸의 이름 · 타입이 같아야 한다({@code SecuritiesEndpointShapeTest} 가 고정한다). 4b 경로는 API 토큰 허용 목록에
 * 넣지 않는다 — 로그인한 화면만 부른다.
 *
 * <p><b>계좌 계열({@code /accounts · /holdings · /cash · /transactions · /orders · /realized-pnl})은 {@code broker} 가
 * 필수다</b> — 없으면 400({@code SECURITIES_BROKER_REQUIRED}). 계좌는 증권사마다 따로라 기본 증권사로 고를 수 없다.
 * {@code accountId} 는 토스면 {@code accountSeq}, 나무면 계좌번호이고 생략하면 첫 사용 가능 계좌다.
 *
 * <p>증권사는 서버가 고른다 — 기본 증권사 → 그 기능을 주는 다른 연결 증권사. {@code broker} 를 주면 그 증권사만 쓴다.
 * 고르기 · 해석 · 캐시는 전부 {@link SecuritiesMarketService} 가 한다(옛 증권사별 경로도 같은 캐시를 지난다).
 *
 * <p>활성 구독(SECURITIES) 필요 — {@code FeatureGateInterceptor} 가 게이트한다.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/securities")
@RequiredArgsConstructor
public class SecuritiesApiController {

    /** 한 번에 물을 수 있는 종목 수. 나무는 종목마다 1콜이라 상한이 없으면 유량 제한에 걸린다. */
    static final int MAX_SYMBOLS = 50;

    /**
     * 캔들 한 페이지의 봉 수 상한. <b>토스 상한(200)과 같은 값으로 맞춘다</b> — 여기만 키우면 토스 경로에서 조용히
     * 잘려 페이지 크기가 증권사마다 달라지고, 화면의 커서 루프가 "더 있는데 안 온다" 로 헛돈다.
     */
    static final int MAX_CANDLE_SIZE = 200;

    /** 거래내역 · 주문 목록 한 페이지 기본 크기 · 상한 — 토스 기본 20 · 최대 100 과 같다. */
    static final int DEFAULT_HISTORY_SIZE = 20;
    static final int MAX_HISTORY_SIZE = 100;
    /** 체결 · 투자자 건수 상한. 증권사가 다시 자기 상한으로 자른다. */
    static final int MAX_TRADE_COUNT = 50;
    static final int MAX_INVESTOR_COUNT = 100;

    private final SecuritiesMarketService marketService;
    private final SecuritiesAccountService accountService;

    /**
     * 종목 다건 현재가. 못 구한 종목은 결과에서 빠진다 — 호출부가 빠진 것을 보고 판단한다.
     *
     * @param symbols 콤마 구분 종목코드(stock_master 기준). 시장은 서버가 정한다
     * @param broker  {@code TOSS} · {@code NAMU}. 생략하면 기본 증권사
     */
    @GetMapping("/prices")
    public ApiResponse<List<PriceQuote>> getPrices(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String symbols,
            @RequestParam(required = false) String broker) {
        List<InstrumentRef> instruments = SecuritiesRequests.symbols(symbols, MAX_SYMBOLS, loginUser.getRowId());
        return ApiResponse.success(
            marketService.getPrices(loginUser.getRowId(), instruments, SecuritiesRequests.broker(broker)));
    }

    /**
     * 환율. 못 구하면 {@code rate=null} — 호출부는 외화 환산을 접는다(부분합으로 금액을 왜곡하지 않는다).
     */
    @GetMapping("/exchange-rate")
    public ApiResponse<ExchangeRate> getExchangeRate(
            @LoginUser UserPrincipal loginUser,
            @RequestParam(defaultValue = "USD") String base,
            @RequestParam(defaultValue = "KRW") String quote,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(marketService.getExchangeRate(loginUser.getRowId(), base, quote,
            SecuritiesRequests.broker(broker)));
    }

    /**
     * 종목 캔들 한 페이지.
     *
     * @param interval {@code 1m}(분봉) · {@code 1d}(일봉) · {@code 1w}(주봉 — 나무만 그린다. 증권사를 안 주면 그릴 수
     *                 있는 연결 증권사로 간다)
     * @param size     이 페이지의 봉 수. 미지정이면 {@value #MAX_CANDLE_SIZE}, 초과하면 잘린다
     * @param cursor   직전 응답의 {@code meta.nextCursor}. <b>값의 뜻은 증권사가 정한다</b> — 받은 것을 그대로 돌려준다
     * @param adjusted 수정주가 여부. 토스만 받는다
     * @param broker   {@code TOSS} · {@code NAMU}. 생략하면 기본 증권사
     */
    @GetMapping("/candles")
    public ApiResponse<CursorResponse<SecuritiesCandle>> getCandles(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String symbol,
            @RequestParam String interval,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Boolean adjusted,
            @RequestParam(required = false) String broker) {
        int pageSize = SecuritiesRequests.pageSize(size, MAX_CANDLE_SIZE);
        CandleQuery query = new CandleQuery(SecuritiesRequests.symbol(symbol), CandleInterval.from(interval), pageSize,
            cursor == null || cursor.isBlank() ? null : cursor.trim(), adjusted);
        CandlePage page = marketService.getCandles(loginUser.getRowId(), query, SecuritiesRequests.broker(broker));
        return ApiResponse.success(CursorResponse.of(page.candles(), pageSize, page.hasNext(), page.nextCursor()));
    }

    // === 4b — 종목 ===

    /**
     * 종목 상세 시세 + 호가(같은 응답에 오는 증권사면). 20초 기억 · 못 받으면 10분 안의 지난 상세({@code quote.stale=true}).
     *
     * @param market stock_master 시장코드({@code KOSPI} · {@code NAS} …). 생략하면 서버가 마스터로 정한다
     */
    @GetMapping("/quote")
    public ApiResponse<QuoteBundle> getQuote(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String symbol,
            @RequestParam(required = false) String market,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(marketService.getQuote(loginUser.getRowId(), SecuritiesRequests.ref(market, symbol),
            SecuritiesRequests.broker(broker)));
    }

    /** 호가. 상류가 비워 보내면 {@code data=null}. */
    @GetMapping("/orderbook")
    public ApiResponse<Orderbook> getOrderbook(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String symbol,
            @RequestParam(required = false) String market,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(marketService.getOrderbook(loginUser.getRowId(),
            SecuritiesRequests.ref(market, symbol), SecuritiesRequests.broker(broker)));
    }

    /** 최근 체결, 최신이 먼저. {@code count} 생략 시 증권사 기본 건수, 최대 {@value #MAX_TRADE_COUNT}. */
    @GetMapping("/trades")
    public ApiResponse<List<SecuritiesTrade>> getTrades(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String symbol,
            @RequestParam(required = false) Integer count,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(marketService.getTrades(loginUser.getRowId(), SecuritiesRequests.ref(null, symbol),
            SecuritiesRequests.count(count, MAX_TRADE_COUNT), SecuritiesRequests.broker(broker)));
    }

    /** 투자자별 매매동향(순매수 주, 최신이 먼저). 국내 종목만 — 해외 종목이면 빈 목록. */
    @GetMapping("/investor-trading")
    public ApiResponse<List<InvestorTradingDay>> getInvestorTrading(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String symbol,
            @RequestParam(required = false) Integer count,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(marketService.getInvestorTrading(loginUser.getRowId(),
            SecuritiesRequests.ref(null, symbol), SecuritiesRequests.count(count, MAX_INVESTOR_COUNT),
            SecuritiesRequests.broker(broker)));
    }

    /** 지금 장 상태. {@code market} 은 {@code KR} · {@code US}. */
    @GetMapping("/market-status")
    public ApiResponse<MarketStatus> getMarketStatus(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String market,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(marketService.getMarketStatus(loginUser.getRowId(), SecuritiesRequests.region(market),
            SecuritiesRequests.broker(broker)));
    }

    /** 종목 기본 정보(업종 · 상장일 · 주식 수 · 시가총액 · 경고). 6시간 기억한다. 못 받은 종목은 빠진다. */
    @GetMapping("/instruments")
    public ApiResponse<List<InstrumentInfo>> getInstruments(
            @LoginUser UserPrincipal loginUser,
            @RequestParam String symbols,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(marketService.getInstruments(loginUser.getRowId(),
            SecuritiesRequests.symbols(symbols, MAX_SYMBOLS, loginUser.getRowId()), SecuritiesRequests.broker(broker)));
    }

    // === 4b — 계좌(broker 필수 · 캐시 없음) ===

    @GetMapping("/accounts")
    public ApiResponse<List<SecuritiesAccount>> getAccounts(
            @LoginUser UserPrincipal loginUser,
            @RequestParam(required = false) String broker) {
        return ApiResponse.success(accountService.getAccounts(loginUser.getRowId(),
            SecuritiesRequests.requiredBroker(broker)));
    }

    /** 보유 전체 + 통화별 요약 + 원화 환산 합계({@code totalKrw}, 환율을 못 구하면 null). */
    @GetMapping("/holdings")
    public ApiResponse<HoldingsOverview> getHoldings(
            @LoginUser UserPrincipal loginUser,
            @RequestParam(required = false) String broker,
            @RequestParam(required = false) String accountId) {
        return ApiResponse.success(accountService.getHoldings(loginUser.getRowId(),
            SecuritiesRequests.requiredBroker(broker), SecuritiesRequests.blankToNull(accountId)));
    }

    /** 예수금 — {@code currency} 는 {@code KRW} · {@code USD}. 증권사가 주지 않는 칸은 null. */
    @GetMapping("/cash")
    public ApiResponse<CashBalance> getCash(
            @LoginUser UserPrincipal loginUser,
            @RequestParam(required = false) String broker,
            @RequestParam(required = false) String accountId,
            @RequestParam String currency) {
        return ApiResponse.success(accountService.getCash(loginUser.getRowId(),
            SecuritiesRequests.requiredBroker(broker), SecuritiesRequests.blankToNull(accountId), currency));
    }

    /**
     * 거래내역 한 페이지. 기간({@code from} · {@code to}, {@code yyyy-MM-dd})은 필수다.
     *
     * @param cursor 직전 응답의 {@code meta.nextCursor} — 뜻은 증권사가 정한다. 받은 것을 그대로 돌려준다
     */
    @GetMapping("/transactions")
    public ApiResponse<CursorResponse<SecuritiesTransaction>> getTransactions(
            @LoginUser UserPrincipal loginUser,
            @RequestParam(required = false) String broker,
            @RequestParam(required = false) String accountId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer size) {
        SecuritiesBroker chosen = SecuritiesRequests.requiredBroker(broker);
        return ApiResponse.success(accountService.getTransactions(loginUser.getRowId(), chosen,
            new TransactionQuery(SecuritiesRequests.blankToNull(accountId), from, to,
                SecuritiesRequests.blankToNull(cursor), SecuritiesRequests.historySize(size))));
    }

    /**
     * 주문 목록 한 페이지(조회만 — 주문을 내는 경로는 없다).
     *
     * @param status {@code OPEN}(체결 대기) · {@code CLOSED}(끝난 주문). 생략하면 둘 다
     */
    @GetMapping("/orders")
    public ApiResponse<CursorResponse<SecuritiesOrder>> getOrders(
            @LoginUser UserPrincipal loginUser,
            @RequestParam(required = false) String broker,
            @RequestParam(required = false) String accountId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer size) {
        SecuritiesBroker chosen = SecuritiesRequests.requiredBroker(broker);
        return ApiResponse.success(accountService.getOrders(loginUser.getRowId(), chosen,
            SecuritiesRequests.blankToNull(accountId), new OrderQuery(SecuritiesOrderGroup.from(status), from, to,
                SecuritiesRequests.blankToNull(cursor), SecuritiesRequests.historySize(size))));
    }

    /** 주문 하나 — 목록이 준 {@code orderId} 그대로. */
    @GetMapping("/orders/{orderId}")
    public ApiResponse<SecuritiesOrder> getOrder(
            @LoginUser UserPrincipal loginUser,
            @PathVariable String orderId,
            @RequestParam(required = false) String broker,
            @RequestParam(required = false) String accountId) {
        return ApiResponse.success(accountService.getOrder(loginUser.getRowId(),
            SecuritiesRequests.requiredBroker(broker), SecuritiesRequests.blankToNull(accountId), orderId));
    }

    /** 기간 실현손익. 토스는 주지 않아 409({@code SECURITIES_FEATURE_UNSUPPORTED}). */
    @GetMapping("/realized-pnl")
    public ApiResponse<RealizedPnl> getRealizedPnl(
            @LoginUser UserPrincipal loginUser,
            @RequestParam(required = false) String broker,
            @RequestParam(required = false) String accountId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.success(accountService.getRealizedPnl(loginUser.getRowId(),
            SecuritiesRequests.requiredBroker(broker), SecuritiesRequests.blankToNull(accountId), from, to));
    }

    /**
     * 증권 경로들이 같이 쓰는 요청 정리 — 공개 경로와 옛 증권사별 경로({@code /toss/**} · {@code /namu/**})가 같은
     * 규칙으로 받아야 같은 캐시 키로 간다.
     */
    public static final class SecuritiesRequests {

        private SecuritiesRequests() {
        }

        /**
         * 콤마 구분 심볼 → 종목 목록. 공백 · 빈 칸 · 중복을 뺀다. 상한을 넘으면 <b>잘린 사실을 로그로 남긴다</b> — 조용히
         * limit 하면 클라이언트가 "시세 미확보" 로 읽어 그 자산을 평가에서 통째로 뺀다.
         */
        public static List<InstrumentRef> symbols(String symbols, int max, Long userRowId) {
            List<String> requested = Arrays.stream(symbols == null ? new String[0] : symbols.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
            if (requested.size() > max) {
                log.warn("시세 조회 상한 초과 - 뒤쪽 종목이 잘린다: userRowId={}, 요청={}, 조회={}, 버림={}",
                    userRowId, requested.size(), max, requested.subList(max, requested.size()));
                requested = requested.subList(0, max);
            }
            return requested.stream().map(InstrumentRef::of).toList();
        }

        /** 증권사 코드. 비면 null(기본 증권사), 모르는 코드는 400({@code SECURITIES_BROKER_UNSUPPORTED}). */
        public static SecuritiesBroker broker(String code) {
            return code == null || code.isBlank() ? null : SecuritiesBroker.from(code);
        }

        /** 계좌 계열 — 증권사가 없으면 400({@code SECURITIES_BROKER_REQUIRED}), 모르는 코드는 400. */
        public static SecuritiesBroker requiredBroker(String code) {
            SecuritiesBroker broker = broker(code);
            if (broker == null) {
                throw new InvalidValueException(DeskErrorCode.SECURITIES_BROKER_REQUIRED);
            }
            return broker;
        }

        /** 종목 하나 — 시장은 알면 넘기고(stock_master 코드), 모르면 null. */
        public static InstrumentRef ref(String market, String symbol) {
            return InstrumentRef.of(blankToNull(market), symbol(symbol));
        }

        /** 장 상태 시장 — {@code KR} · {@code US} 만. 모르는 값은 400({@code SECURITIES_MARKET_UNSUPPORTED}). */
        public static MarketRegion region(String market) {
            try {
                return MarketRegion.valueOf(market == null ? "" : market.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new InvalidValueException(DeskErrorCode.SECURITIES_MARKET_UNSUPPORTED, e);
            }
        }

        /** 건수 — 생략 · 0 이하면 0(증권사 기본), 넘치면 상한. */
        public static int count(Integer count, int max) {
            return count == null || count <= 0 ? 0 : Math.min(count, max);
        }

        public static int historySize(Integer size) {
            return size == null || size <= 0 ? DEFAULT_HISTORY_SIZE : Math.min(size, MAX_HISTORY_SIZE);
        }

        public static String blankToNull(String value) {
            return value == null || value.isBlank() ? null : value.trim();
        }

        public static String symbol(String symbol) {
            String requested = symbol == null ? "" : symbol.trim();
            if (requested.isEmpty()) {
                throw new InvalidValueException(DeskErrorCode.SECURITIES_SYMBOL_INVALID);
            }
            return requested;
        }

        public static int pageSize(Integer size, int max) {
            return size == null || size <= 0 ? max : Math.min(size, max);
        }
    }
}
