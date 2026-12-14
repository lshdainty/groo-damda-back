package io.groo.damda.securities.service;

import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;

import java.util.List;

/**
 * 증권 공통 개념의 <b>유일한 입구</b>(L2 파사드). 화면 컨트롤러와 자산 평가는 이것만 부른다.
 *
 * <p>여기서 하는 일은 셋이다 — ① 종목 마스터 해석을 <b>한 번만</b> 하고, ② 선택기로 증권사를 고르고, ③ 공통 캐시를
 * 지난다. 옛 증권사별 경로({@code /toss/**} · {@code /namu/**})도 이리로 온다 — 캐시가 두 벌이면 같은 상류를 두 번
 * 쳐 429 가 다시 나기 때문이다.
 *
 * <p>{@code broker} 는 모두 선택이다. 지정하면 그 증권사만, null 이면 기본 증권사 → 그 기능을 주는 다른 연결 증권사
 * 순이다({@link SecuritiesGateways}).
 */
public interface SecuritiesMarketService {

    /**
     * 자산 평가에 쓸 증권사 — <b>한 사용자의 가격과 환율은 같은 증권사로 묶는다.</b> 시세는 토스, 환율은 나무처럼
     * 섞이면 같은 화면의 잔고 평가와 어긋난다. 그래서 평가 경로는 이걸 한 번 받아 아래 메서드에 그대로 넘긴다.
     */
    SecuritiesBroker valuationBroker(Long userRowId);

    /**
     * 종목 다건 현재가. 못 구한 종목은 빠진다(예외 아님) — 호출부가 빠진 종목을 보고 판단한다. 새로 못 받은 종목은
     * 10분 안의 지난 값({@code stale=true})으로 채운다.
     */
    List<PriceQuote> getPrices(Long userRowId, List<InstrumentRef> refs, SecuritiesBroker broker);

    /**
     * {@link #getPrices} 와 같되 <b>지난 값을 쓰지 않는다</b> — 신선 캐시와 이번에 새로 받은 값만. 16시 평가 스냅샷처럼
     * 기록으로 남는 자리가 쓴다: 10분 전 값이 종가로 박히면 추이 그래프가 영구히 틀린다.
     */
    List<PriceQuote> getFreshPrices(Long userRowId, List<InstrumentRef> refs, SecuritiesBroker broker);

    /** 환율. 못 구하면 {@code rate=null} — 외화 자산은 평가를 접는다(부분합으로 금액을 왜곡하지 않는다). */
    ExchangeRate getExchangeRate(Long userRowId, String base, String quote, SecuritiesBroker broker);

    /**
     * 캔들 한 페이지. 주기를 그 증권사가 못 그리면 {@code broker} 미지정일 때 그릴 수 있는 다른 연결 증권사로 넘어가고,
     * 아무도 못 그리면 400({@code SECURITIES_INTERVAL_UNSUPPORTED})이다.
     */
    CandlePage getCandles(Long userRowId, CandleQuery query, SecuritiesBroker broker);

    /** 지금 장 상태. */
    MarketStatus getMarketStatus(Long userRowId, MarketRegion region, SecuritiesBroker broker);
}
