package io.groo.damda.securities.controller;

import io.groo.core.controller.ApiResponse;
import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.InvalidValueException;
import io.groo.core.security.LoginUser;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.security.principal.UserPrincipal;
import io.groo.damda.securities.service.SecuritiesMarketService;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.SecuritiesCandle;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.SecuritiesBroker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/**
 * 증권사 무관 시세 — 공개 API 3경로({@code ApiTokenAuthenticationFilter} 허용 목록)다.
 *
 * <p><b>응답 모양을 바꾸지 않는다 — 칸을 더하기만 한다.</b> API 토큰으로 외부 프로그램이 부르는 계약이라 옛 칸의
 * 이름 · 타입이 같아야 한다({@code SecuritiesPublicShapeTest} 가 고정한다).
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

    private final SecuritiesMarketService marketService;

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
