package io.groo.damda.securities.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.InstrumentInfo;
import io.groo.damda.securities.service.dto.InvestorTradingDay;
import io.groo.damda.securities.service.dto.MarketStatus;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.Orderbook;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.QuoteBundle;
import io.groo.damda.securities.service.dto.RealizedPnl;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.SecuritiesTrade;
import io.groo.damda.securities.service.dto.SecuritiesTransaction;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.InstrumentKind;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * 증권사 하나의 <b>공통 개념</b> 조회(L2). 증권사 L1 API(문서와 1:1)를 불러 공통 DTO 로 옮긴다.
 *
 * <h2>왜 합집합 인터페이스인가</h2>
 * 예전엔 "합집합 인터페이스는 절반이 미지원이 돼 거짓말" 이라며 기능마다 인터페이스를 나눴다(시세 제공자 ·
 * 캔들 제공자). 그 결과 시세 · 캔들만 공통이 되고 나머지는 증권사별 경로로 흩어져 같은 데이터가 여러 모양으로
 * 나갔다. 이제 미지원은 <b>{@link AbstractSecuritiesGateway} 의 기본 구현이 던지는 409</b>
 * ({@code SECURITIES_FEATURE_UNSUPPORTED})로 표현하고, 누가 무엇을 주는지는 {@link #capabilities()} 가
 * "덮어썼는가" 로 기동 시 계산한다 — 손으로 적는 플래그가 없어 구현과 어긋날 수 없다.
 *
 * <h2>캐시는 여기 없다</h2>
 * 구현체는 상류를 부르고 옮기기만 한다. 신선 · 지난 값 · 예산 · 사용자 분리는 증권사 무관하게
 * {@code SecuritiesMarketService} 와 {@code cache} 패키지가 한 곳에서 한다. 예외는 종목마다 몇 번 부를지
 * (나무는 종목당 1콜 · 토스는 다건 1콜)로, 그건 구현체가 정하고 결과를 {@link PriceBatch} 깃발로 알린다. 또 하나는
 * <b>계좌 목록</b>이다 — 기본 계좌 고르기가 구현체 안에 있어, 구현체가 목록을 받는 자리에서 공통
 * {@code SecuritiesAccountCache}(증권사 × 사용자)를 지난다. 그래야 {@link #getAccounts} 와 기본 계좌 고르기가 한 캐시를 쓴다.
 *
 * <h2>계좌 식별자</h2>
 * 계좌 계열 메서드의 {@code accountId} 는 토스면 {@code accountSeq} 문자열, 나무면 계좌번호다. <b>null 이면 첫 사용
 * 가능 계좌</b>를 쓴다(나무는 운영 · 모의투자 환경에 맞는 첫 계좌). 계좌가 하나도 없으면 오류가 아니라 빈 결과다 —
 * 연동은 됐는데 계좌가 없는 상태는 정상이다.
 *
 * <p>주문은 <b>조회만</b> 있다. 주문을 내는 메서드는 만들지 않는다 — 나무는 실제 체결이 나가는 운영 도메인 하나뿐이라
 * 잘못 부르면 되돌릴 수 없다.
 */
public interface SecuritiesGateway {

    SecuritiesBroker broker();

    /** 이 구현체가 덮어쓴 기능. 기동 시 한 번 계산한다. */
    Set<SecuritiesCapability> capabilities();

    /** 이 증권사가 그릴 수 있는 캔들 주기. 캔들을 안 주면 빈 집합. */
    Set<CandleInterval> candleIntervals();

    /**
     * 이 증권사가 <b>시세({@link #getPrices})</b>를 줄 수 있는 종목 종류. 기본은 주식만이다
     * ({@link AbstractSecuritiesGateway}). 파사드가 시세 묶음을 종류로 나눠 이걸로 증권사를 고른다 — 상세 · 캔들 같은
     * 한 종목 조회는 금현물을 아직 받지 않는다(파사드가 409 로 끊는다).
     */
    Set<InstrumentKind> instrumentKinds();

    // === 4a ===

    /**
     * 종목 다건 현재가. 캐시를 거치지 않고 상류를 부른다 — 캐시에 없던 종목만 넘어온다.
     *
     * <p>못 받은 종목은 결과에서 빠지고 이유는 깃발로 알린다. 유량 제한에 걸리면 남은 종목은 부르지 않는다
     * (429 는 "지금 너무 많이 부른다" 라 계속 치면 원인을 키운다). 예산이 지나면 거기서 멈춘다.
     * 돌려주는 {@code PriceQuote.symbol · marketCode} 는 받은 {@link ResolvedInstrument} 그대로여야 한다 —
     * 캐시 키가 그 둘로 정해진다.
     */
    PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline);

    /** 캔들 한 페이지. 빈 페이지는 오류가 아니다. */
    CandlePage getCandles(Long userRowId, ResolvedInstrument instrument, CandleQuery query);

    /** 환율. 못 구했는지 · 유량 제한인지를 나눠 돌려준다 — 캐시가 기억할 시간이 다르다. */
    FxResult getExchangeRate(Long userRowId, String base, String quote);

    /** 지금 장 상태. */
    MarketStatus getMarketStatus(Long userRowId, MarketRegion region);

    // === 4b — 종목 ===

    /**
     * 종목 상세 시세(+ 같은 응답에 오면 호가 · 종목 정보). 상류가 시세를 비워 보내면 가격 칸이 빈 상세를 낸다(예외 아님).
     */
    QuoteBundle getQuote(Long userRowId, ResolvedInstrument instrument);

    /** 호가. 상류가 비워 보내면 null. */
    Orderbook getOrderbook(Long userRowId, ResolvedInstrument instrument);

    /** 최근 체결, 최신이 먼저. {@code count} 가 0 이하면 증권사 기본 건수, 넘치면 증권사 상한으로 자른다. */
    List<SecuritiesTrade> getTrades(Long userRowId, ResolvedInstrument instrument, int count);

    /** 투자자별 매매동향, 최신이 먼저. 국내 종목만 — 해외 종목이면 상류를 부르지 않고 빈 목록. */
    List<InvestorTradingDay> getInvestorTrading(Long userRowId, ResolvedInstrument instrument, int count);

    /** 종목 기본 정보. 못 받은 종목은 빠진다. */
    List<InstrumentInfo> getInstrumentInfo(Long userRowId, List<ResolvedInstrument> instruments);

    // === 4b — 계좌 ===

    List<SecuritiesAccount> getAccounts(Long userRowId);

    /** 보유 전체. {@code totalKrw} 는 비워서 낸다 — 환율을 붙여 합치는 일은 파사드가 한다. */
    HoldingsOverview getHoldings(Long userRowId, String accountId);

    CashBalance getCash(Long userRowId, String accountId, String currency);

    CursorResponse<SecuritiesTransaction> getTransactions(Long userRowId, TransactionQuery query);

    /** 주문 목록 한 페이지. */
    CursorResponse<SecuritiesOrder> getOrders(Long userRowId, String accountId, OrderQuery query);

    /** 주문 하나. 없으면 404({@code SECURITIES_ORDER_NOT_FOUND}). */
    SecuritiesOrder getOrder(Long userRowId, String accountId, String orderId);

    RealizedPnl getRealizedPnl(Long userRowId, String accountId, LocalDate from, LocalDate to);
}
