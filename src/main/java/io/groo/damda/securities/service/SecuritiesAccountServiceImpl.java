package io.groo.damda.securities.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.service.dto.CashBalance;
import io.groo.damda.securities.service.dto.ExchangeRate;
import io.groo.damda.securities.service.dto.HoldingSummary;
import io.groo.damda.securities.service.dto.HoldingsOverview;
import io.groo.damda.securities.service.dto.OrderQuery;
import io.groo.damda.securities.service.dto.RealizedPnl;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.service.dto.SecuritiesTransaction;
import io.groo.damda.securities.service.dto.TransactionQuery;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link SecuritiesAccountService} 구현 — 증권사 확인 · 선택 · 원화 환산 합계. 여기엔 캐시가 없다 — 계좌 목록 캐시는
 * 게이트웨이의 목록 조회 자리(기본 계좌 고르기와 같은 자리)에 있어 {@link #getAccounts} 도 그걸 지난다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SecuritiesAccountServiceImpl implements SecuritiesAccountService {

    private static final String KRW = "KRW";

    private final SecuritiesGateways gateways;
    private final SecuritiesMarketService marketService;

    @Override
    public List<SecuritiesAccount> getAccounts(Long userRowId, SecuritiesBroker broker) {
        return gateway(userRowId, SecuritiesCapability.ACCOUNTS, broker).getAccounts(userRowId);
    }

    /**
     * 보유 전체. 게이트웨이가 통화별 요약까지 내면 여기서 <b>원화 환산 합계</b>를 붙인다 — 환율은 같은 증권사의 것을 쓴다
     * (잔고 화면 평가와 어긋나지 않게, 자산 평가가 가격과 환율을 같은 증권사로 묶는 것과 같은 이유). 원화 밖 통화의 환율을
     * 하나라도 못 구하면 합계는 null — 부분합으로 금액을 왜곡하지 않는다.
     */
    @Override
    public HoldingsOverview getHoldings(Long userRowId, SecuritiesBroker broker, String accountId) {
        SecuritiesBroker chosen = requireBroker(broker);
        HoldingsOverview o = gateway(userRowId, SecuritiesCapability.HOLDINGS, chosen).getHoldings(userRowId, accountId);
        return new HoldingsOverview(o.broker(), o.accountId(), o.items(), o.byCurrency(),
            totalKrw(userRowId, chosen, o.byCurrency()), o.asOf());
    }

    HoldingSummary totalKrw(Long userRowId, SecuritiesBroker broker, List<HoldingSummary> byCurrency) {
        if (byCurrency.isEmpty()) {
            return null;
        }
        Map<String, BigDecimal> rates = new HashMap<>();
        for (HoldingSummary s : byCurrency) {
            String currency = s.currency();
            if (currency == null) {
                return null;
            }
            if (KRW.equals(currency) || rates.containsKey(currency)) {
                rates.putIfAbsent(currency, BigDecimal.ONE);
                continue;
            }
            BigDecimal rate = rate(userRowId, broker, currency);
            if (rate == null) {
                return null;
            }
            rates.put(currency, rate);
        }
        BigDecimal purchase = SecuritiesNumbers.sumOrNull(byCurrency.stream(),
            s -> SecuritiesNumbers.times(SecuritiesNumbers.decimal(s.purchaseAmount()), rates.get(s.currency())));
        BigDecimal eval = SecuritiesNumbers.sumOrNull(byCurrency.stream(),
            s -> SecuritiesNumbers.times(SecuritiesNumbers.decimal(s.evalAmount()), rates.get(s.currency())));
        BigDecimal profit = SecuritiesNumbers.sumOrNull(byCurrency.stream(),
            s -> SecuritiesNumbers.times(SecuritiesNumbers.decimal(s.profitLoss()), rates.get(s.currency())));
        BigDecimal daily = SecuritiesNumbers.sumOrNull(byCurrency.stream(),
            s -> SecuritiesNumbers.times(SecuritiesNumbers.decimal(s.dailyProfitLoss()), rates.get(s.currency())));
        int count = byCurrency.stream().mapToInt(HoldingSummary::count).sum();
        return new HoldingSummary(KRW, SecuritiesNumbers.text(purchase), SecuritiesNumbers.text(eval),
            SecuritiesNumbers.text(profit), SecuritiesNumbers.percent(profit, purchase), SecuritiesNumbers.text(daily),
            SecuritiesNumbers.percent(daily, SecuritiesNumbers.minus(eval, daily)), count);
    }

    /** 원화 환산 환율 — 공통 환율 캐시를 지난다. 못 구하거나 증권사가 던지면 null(합계만 접고 보유는 그대로 낸다). */
    private BigDecimal rate(Long userRowId, SecuritiesBroker broker, String currency) {
        try {
            ExchangeRate rate = marketService.getExchangeRate(userRowId, currency, KRW, broker);
            return rate == null ? null : rate.rate();
        } catch (RuntimeException e) {
            log.warn("보유 원화 합계 - 환율을 못 구해 합계를 비운다: broker={}, currency={}: {}",
                broker, currency, e.getMessage());
            return null;
        }
    }

    @Override
    public CashBalance getCash(Long userRowId, SecuritiesBroker broker, String accountId, String currency) {
        return gateway(userRowId, SecuritiesCapability.CASH, broker).getCash(userRowId, accountId, currency);
    }

    @Override
    public CursorResponse<SecuritiesTransaction> getTransactions(Long userRowId, SecuritiesBroker broker,
                                                                 TransactionQuery query) {
        requirePeriod(query.from(), query.to());
        return gateway(userRowId, SecuritiesCapability.TRANSACTIONS, broker).getTransactions(userRowId, query);
    }

    @Override
    public CursorResponse<SecuritiesOrder> getOrders(Long userRowId, SecuritiesBroker broker, String accountId,
                                                     OrderQuery query) {
        if (query.from() != null && query.to() != null && query.from().isAfter(query.to())) {
            throw new InvalidValueException(DeskErrorCode.INVALID_DATE_VALUE);
        }
        return gateway(userRowId, SecuritiesCapability.ORDERS, broker).getOrders(userRowId, accountId, query);
    }

    @Override
    public SecuritiesOrder getOrder(Long userRowId, SecuritiesBroker broker, String accountId, String orderId) {
        return gateway(userRowId, SecuritiesCapability.ORDER, broker).getOrder(userRowId, accountId, orderId);
    }

    @Override
    public RealizedPnl getRealizedPnl(Long userRowId, SecuritiesBroker broker, String accountId, LocalDate from,
                                      LocalDate to) {
        requirePeriod(from, to);
        return gateway(userRowId, SecuritiesCapability.REALIZED_PNL, broker)
            .getRealizedPnl(userRowId, accountId, from, to);
    }

    /** 증권사를 확인하고 고른다 — 미연결 403, 미지원 409 는 선택기가 낸다. */
    private SecuritiesGateway gateway(Long userRowId, SecuritiesCapability capability, SecuritiesBroker broker) {
        return gateways.select(userRowId, capability, requireBroker(broker));
    }

    private static SecuritiesBroker requireBroker(SecuritiesBroker broker) {
        if (broker == null) {
            throw new InvalidValueException(DeskErrorCode.SECURITIES_BROKER_REQUIRED);
        }
        return broker;
    }

    private static void requirePeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new InvalidValueException(DeskErrorCode.INVALID_DATE_VALUE);
        }
    }
}
