package io.groo.damda.securities.type;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 증권사 게이트웨이가 줄 수 있는 기능 하나 = {@code SecuritiesGateway} 의 메서드 하나.
 *
 * <p><b>지원 여부를 손으로 적지 않는다.</b> 구현체가 그 메서드를 덮어썼는지로 기동 시 계산한다
 * ({@code AbstractSecuritiesGateway#capabilities}). 플래그를 따로 두면 플래그와 구현이 어긋나는 자리가 생긴다 —
 * 예전 캔들 제공자가 "인터페이스를 구현하지 않는 것" 으로 미지원을 표현한 것과 같은 생각을 메서드 단위로 옮긴
 * 것이다.
 */
@Getter
@RequiredArgsConstructor
public enum SecuritiesCapability {

    PRICES("getPrices"),
    CANDLES("getCandles"),
    EXCHANGE_RATE("getExchangeRate"),
    MARKET_STATUS("getMarketStatus"),
    QUOTE("getQuote"),
    ORDERBOOK("getOrderbook"),
    TRADES("getTrades"),
    INVESTOR_TRADING("getInvestorTrading"),
    INSTRUMENT_INFO("getInstrumentInfo"),
    ACCOUNTS("getAccounts"),
    HOLDINGS("getHoldings"),
    CASH("getCash"),
    TRANSACTIONS("getTransactions"),
    /** 주문 목록 — 조회만. 주문을 내는 기능은 없다. */
    ORDERS("getOrders"),
    /** 주문 하나. */
    ORDER("getOrder"),
    REALIZED_PNL("getRealizedPnl");

    /** 이 기능을 맡는 {@code SecuritiesGateway} 메서드 이름. 인터페이스 안에서 겹치지 않는다. */
    private final String methodName;
}
