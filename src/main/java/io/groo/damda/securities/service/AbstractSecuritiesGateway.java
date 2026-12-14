package io.groo.damda.securities.service;

import io.groo.core.controller.dto.CursorResponse;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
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
import io.groo.damda.securities.type.SecuritiesCapability;
import org.springframework.aop.support.AopUtils;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 모든 기능의 기본 구현 = "지원 안 함"(409 {@code SECURITIES_FEATURE_UNSUPPORTED}). 증권사 구현체는 가진 기능만
 * 덮어쓴다.
 *
 * <p>지원 여부는 {@link #capabilities()} 가 <b>덮어썼는가</b>로 계산한다. 메서드를 덮어쓰는 것과 지원 목록에
 * 적는 것이 따로면, 하나만 하고 잊는 날 선택기가 미지원 증권사로 보내거나 지원 증권사를 건너뛴다.
 */
public abstract class AbstractSecuritiesGateway implements SecuritiesGateway {

    private volatile Set<SecuritiesCapability> capabilities;

    @Override
    public Set<SecuritiesCapability> capabilities() {
        Set<SecuritiesCapability> computed = capabilities;
        if (computed == null) {
            computed = capabilitiesOf(AopUtils.getTargetClass(this));
            capabilities = computed;
        }
        return computed;
    }

    /**
     * 이 클래스가 덮어쓴 기능. <b>프록시가 아니라 진짜 클래스</b>로 본다({@link AopUtils#getTargetClass}) —
     * CGLIB 프록시는 모든 메서드를 다시 선언해 "전부 덮어썼다" 로 읽힌다.
     */
    public static Set<SecuritiesCapability> capabilitiesOf(Class<?> gatewayClass) {
        Set<SecuritiesCapability> supported = EnumSet.noneOf(SecuritiesCapability.class);
        for (SecuritiesCapability capability : SecuritiesCapability.values()) {
            Method declared = interfaceMethod(capability);
            try {
                Method resolved = gatewayClass.getMethod(declared.getName(), declared.getParameterTypes());
                if (resolved.getDeclaringClass() != AbstractSecuritiesGateway.class
                        && resolved.getDeclaringClass() != SecuritiesGateway.class) {
                    supported.add(capability);
                }
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException("게이트웨이에 기능 메서드가 없다: " + capability, e);
            }
        }
        return Collections.unmodifiableSet(supported);
    }

    private static Method interfaceMethod(SecuritiesCapability capability) {
        return Arrays.stream(SecuritiesGateway.class.getMethods())
            .filter(m -> m.getName().equals(capability.getMethodName()))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("기능에 맞는 게이트웨이 메서드가 없다: " + capability));
    }

    @Override
    public Set<CandleInterval> candleIntervals() {
        return Set.of();
    }

    /** 기본은 주식 시세만. 금현물을 주는 증권사(나무)가 덮어쓴다. */
    @Override
    public Set<InstrumentKind> instrumentKinds() {
        return Set.of(InstrumentKind.STOCK);
    }

    /** 미지원 — 연결은 돼 있으니 "연결하세요"(403)가 아니라 409 다. */
    protected static InvalidValueException unsupported() {
        return new InvalidValueException(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
    }

    @Override
    public PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline) {
        throw unsupported();
    }

    @Override
    public CandlePage getCandles(Long userRowId, ResolvedInstrument instrument, CandleQuery query) {
        throw unsupported();
    }

    @Override
    public FxResult getExchangeRate(Long userRowId, String base, String quote) {
        throw unsupported();
    }

    @Override
    public MarketStatus getMarketStatus(Long userRowId, MarketRegion region) {
        throw unsupported();
    }

    @Override
    public QuoteBundle getQuote(Long userRowId, ResolvedInstrument instrument) {
        throw unsupported();
    }

    @Override
    public Orderbook getOrderbook(Long userRowId, ResolvedInstrument instrument) {
        throw unsupported();
    }

    @Override
    public List<SecuritiesTrade> getTrades(Long userRowId, ResolvedInstrument instrument, int count) {
        throw unsupported();
    }

    @Override
    public List<InvestorTradingDay> getInvestorTrading(Long userRowId, ResolvedInstrument instrument, int count) {
        throw unsupported();
    }

    @Override
    public List<InstrumentInfo> getInstrumentInfo(Long userRowId, List<ResolvedInstrument> instruments) {
        throw unsupported();
    }

    @Override
    public List<SecuritiesAccount> getAccounts(Long userRowId) {
        throw unsupported();
    }

    @Override
    public HoldingsOverview getHoldings(Long userRowId, String accountId) {
        throw unsupported();
    }

    @Override
    public CashBalance getCash(Long userRowId, String accountId, String currency) {
        throw unsupported();
    }

    @Override
    public CursorResponse<SecuritiesTransaction> getTransactions(Long userRowId, TransactionQuery query) {
        throw unsupported();
    }

    @Override
    public CursorResponse<SecuritiesOrder> getOrders(Long userRowId, String accountId, OrderQuery query) {
        throw unsupported();
    }

    @Override
    public SecuritiesOrder getOrder(Long userRowId, String accountId, String orderId) {
        throw unsupported();
    }

    @Override
    public RealizedPnl getRealizedPnl(Long userRowId, String accountId, LocalDate from, LocalDate to) {
        throw unsupported();
    }
}
