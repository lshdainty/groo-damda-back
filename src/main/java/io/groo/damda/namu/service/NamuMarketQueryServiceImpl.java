package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.api.NamuGbStockInquiryApi;
import io.groo.damda.namu.api.NamuKrStockQuoteApi;
import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockQuoteApiDto;
import io.groo.damda.namu.client.dto.NamuResponse;
import io.groo.damda.namu.dto.NamuQuoteDto;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.cache.ExpiringCache;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;

/**
 * {@link NamuMarketQueryService} 구현 — ETF 구성 · 시간외 단일가 · 해외 증거금.
 *
 * <p>상세 시세 · 체결 · 투자자별은 4b 에서 나무 게이트웨이 + 공통 파사드로 옮겼다(상세 캐시도 공통 층 하나다). 여기 남은
 * 셋은 토스에 대응 기능이 없는 나무 전용이라 공통 개념이 아니다. 시간외 캐시는 공통 {@link ExpiringCache} 를 쓴다 —
 * 예전 손으로 만든 맵은 지웠다.
 *
 * <p><b>모든 칸 null 허용</b> — 문서에만 있는 칸은 실제 응답에서 비어 올 수 있다. 숫자 칸을 못 읽어도 그 칸만 null 이다.
 */
@Slf4j
@Service
public class NamuMarketQueryServiceImpl implements NamuMarketQueryService {

    private static final String USD = "USD";

    /** 시간외 캐시 상한 — 키가 사용자 × 종목이라 유계지만, 종목을 훑으면 늘기만 하므로 상한을 둔다. */
    private static final int AFTER_HOURS_MAX_ENTRIES = 2_000;

    private final NamuKrStockQuoteApi krQuoteApi;
    private final NamuGbStockInquiryApi gbInquiryApi;
    private final NamuQueryService namuQueryService;
    private final SecuritiesCacheProperties cacheProperties;
    private final ExpiringCache<NamuQuoteDto.AfterHours> afterHoursCache;

    public NamuMarketQueryServiceImpl(NamuKrStockQuoteApi krQuoteApi, NamuGbStockInquiryApi gbInquiryApi,
                                      NamuQueryService namuQueryService, SecuritiesCacheProperties cacheProperties,
                                      Clock clock) {
        this.krQuoteApi = krQuoteApi;
        this.gbInquiryApi = gbInquiryApi;
        this.namuQueryService = namuQueryService;
        this.cacheProperties = cacheProperties;
        this.afterHoursCache = new ExpiringCache<>("나무 시간외", AFTER_HOURS_MAX_ENTRIES, clock);
    }

    // === ETF · 시간외 ===

    @Override
    public List<NamuQuoteDto.EtfComponent> getEtfComponents(Long userRowId, String rawSymbol) {
        String symbol = requireSymbol(rawSymbol);
        // 비중(%)은 vol 칸이다 — 이름이 거래량 같지만 이 API 의 문서 한글명이 "비중" 이다.
        return NamuResponse.rows(krQuoteApi.etfComponents(userRowId,
                new NamuKrStockQuoteApiDto.EtfComponentsRequest(symbol)).output0()).stream()
            .sorted(Comparator.comparing(NamuKrStockQuoteApiDto.EtfComponentsOutput0::vol,
                Comparator.nullsLast(Comparator.reverseOrder())))
            .map(r -> new NamuQuoteDto.EtfComponent(NamuMarketCodes.blankToNull(r.iem_cd()),
                NamuMarketCodes.blankToNull(r.iem_nm()), NamuMarketCodes.text(r.vol()),
                NamuMarketCodes.nonZero(r.stck_prpr()), NamuMarketCodes.text(r.prdy_ctrt()),
                NamuMarketCodes.blankToNull(r.prdy_vrss_sign())))
            .toList();
    }

    /** 시간외 단일가 — 상세와 같은 신선 기간(20초)만 기억한다. 상세 화면이 상세와 같이 폴링한다. */
    @Override
    public NamuQuoteDto.AfterHours getKrAfterHours(Long userRowId, String rawSymbol) {
        String symbol = requireSymbol(rawSymbol);
        String key = userRowId + ":" + symbol;
        NamuQuoteDto.AfterHours hit = afterHoursCache.get(key);
        if (hit != null) {
            return hit;
        }
        NamuKrStockQuoteApiDto.AfterHoursCurrentOutput0 row = krQuoteApi.afterHoursCurrent(userRowId,
            new NamuKrStockQuoteApiDto.AfterHoursCurrentRequest(symbol)).output0();
        String price = row == null ? null : NamuMarketCodes.nonZero(row.ovtm_untp_prpr());
        NamuQuoteDto.AfterHours value = price == null ? NamuQuoteDto.AfterHours.empty()
            : new NamuQuoteDto.AfterHours(price, NamuMarketCodes.text(row.ovtm_prdy_vrss()),
                NamuMarketCodes.text(row.ovtm_prdy_ctrt()), NamuMarketCodes.blankToNull(row.prdy_vrss_sign()),
                NamuMarketCodes.blankToNull(row.ovtm_cntg_hour()));
        afterHoursCache.put(key, value, cacheProperties.getQuoteDetailFreshSeconds() * 1000L);
        return value;
    }

    // === 증거금 ===

    @Override
    public NamuQuoteDto.Margin getMargin(Long userRowId) {
        String account = namuQueryService.resolveAccountNo(userRowId, null);
        if (account == null) {
            return NamuQuoteDto.Margin.empty();
        }
        // 통화별 배열이라 한 쪽이면 충분하다(연속조회 API 지만 통화 수만큼만 온다) — 예전과 같이 첫 쪽만 읽는다.
        var res = gbInquiryApi.margin(userRowId, new NamuGbStockInquiryApiDto.MarginRequest(account), null).body();
        return NamuResponse.rows(res.output0()).stream()
            .filter(r -> USD.equalsIgnoreCase(r.cur_cd()))
            .findFirst()
            .map(r -> new NamuQuoteDto.Margin(USD, NamuMarketCodes.text(r.fc_dca()),
                NamuMarketCodes.text(r.fc_drn_pbl_amt()),
                NamuMarketCodes.nonZero(r.sby_bse_xcg_rt())))
            .orElseGet(NamuQuoteDto.Margin::empty);
    }

    /** 빈 종목은 상류에 보내지 않고 400 으로 거절한다(상류의 "입력하세요" 가 502 로 둔갑하지 않게). */
    private static String requireSymbol(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidValueException(DeskErrorCode.SECURITIES_SYMBOL_INVALID);
        }
        return raw.trim();
    }
}
