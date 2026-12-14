package io.groo.damda.securities.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.RealizedPnl;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.SecuritiesTransaction;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.SecuritiesBroker;

import java.time.LocalDate;
import java.util.List;

/**
 * 증권 계좌 계열의 입구(L2 파사드) — 계좌 · 보유 · 예수금 · 거래내역 · 주문 조회 · 기간 실현손익.
 *
 * <h2>시세 파사드와 규칙이 둘 다르다</h2>
 * <ul>
 *   <li><b>증권사가 필수다.</b> 시세는 어느 증권사에서 받아도 같지만 계좌는 증권사마다 따로다 — "기본 증권사로 알아서" 를
 *       허용하면 토스 계좌 식별자로 나무를 부르게 된다. null 이면 400({@code SECURITIES_BROKER_REQUIRED})</li>
 *   <li><b>캐시하지 않는다 — 계좌 목록만 빼고.</b> 잔고 · 예수금 · 거래내역은 사용자가 방금 한 매매가 바로 보여야 한다.
 *       화면이 열 때 · 당겨서 새로 고칠 때만 부른다. 계좌 목록은 증권사 × 사용자로 잠깐 기억한다
 *       ({@code SecuritiesAccountCache}) — {@code accountId} 를 안 준 조회가 기본 계좌를 정하려고 목록을 동시에 불러 토스
 *       ACCOUNT 그룹(초당 1건)을 넘겼다. {@link #getAccounts} 와 기본 계좌 고르기가 같은 캐시를 쓴다</li>
 * </ul>
 *
 * <p>{@code accountId} 는 토스면 {@code accountSeq} 문자열, 나무면 계좌번호다. null 이면 첫 사용 가능 계좌다.
 */
public interface SecuritiesAccountService {

    List<SecuritiesAccount> getAccounts(Long userRowId, SecuritiesBroker broker);

    /** 보유 전체 + 통화별 요약 + 원화 환산 합계(같은 증권사 환율, 못 구하면 null). */
    HoldingsOverview getHoldings(Long userRowId, SecuritiesBroker broker, String accountId);

    /** 예수금. {@code currency} 는 {@code KRW} · {@code USD}. */
    CashBalance getCash(Long userRowId, SecuritiesBroker broker, String accountId, String currency);

    /** 거래내역 한 페이지. 기간({@code from} · {@code to})은 필수다. */
    CursorResponse<SecuritiesTransaction> getTransactions(Long userRowId, SecuritiesBroker broker, TransactionQuery query);

    /** 주문 목록 한 페이지(조회만). */
    CursorResponse<SecuritiesOrder> getOrders(Long userRowId, SecuritiesBroker broker, String accountId, OrderQuery query);

    /** 주문 하나. */
    SecuritiesOrder getOrder(Long userRowId, SecuritiesBroker broker, String accountId, String orderId);

    /** 기간 실현손익. */
    RealizedPnl getRealizedPnl(Long userRowId, SecuritiesBroker broker, String accountId, LocalDate from, LocalDate to);
}
