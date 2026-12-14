package io.groo.damda.securities.service;

import io.groo.core.exception.ExternalServiceException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.FxResult;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.support.TestConnections;
import io.groo.damda.securities.type.CandleInterval;
import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 게이트웨이 선택기와 지원 기능 계산.
 *
 * <p>선택기 규칙 — 지정하면 그 증권사만(연결 없으면 403 · 기능 없으면 409), 지정 안 하면 기본 → 그 기능을 주는 다른 연결.
 * 403 과 409 는 뜻이 다르다(연결하세요 / 이 증권사로는 못 봐요). 지원 기능은 손으로 적지 않고 <b>덮어썼는가</b>로 센다.
 */
class SecuritiesGatewaysTest {

    private static final long USER = 1L;

    /** 시세 · 환율 · 캔들(1m · 1d) — 토스 모양. */
    static class FullGateway extends AbstractSecuritiesGateway {
        private final SecuritiesBroker broker;

        FullGateway(SecuritiesBroker broker) {
            this.broker = broker;
        }

        @Override
        public SecuritiesBroker broker() {
            return broker;
        }

        @Override
        public Set<CandleInterval> candleIntervals() {
            return Set.of(CandleInterval.MINUTE_1, CandleInterval.DAY_1);
        }

        @Override
        public PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline) {
            return PriceBatch.of(List.of());
        }

        @Override
        public FxResult getExchangeRate(Long userRowId, String base, String quote) {
            return FxResult.MISSING;
        }

        @Override
        public CandlePage getCandles(Long userRowId, ResolvedInstrument instrument, CandleQuery query) {
            return CandlePage.empty();
        }
    }

    /** 시세만 — 캔들 · 환율을 안 주는 증권사. */
    static class PriceOnlyGateway extends AbstractSecuritiesGateway {
        private final SecuritiesBroker broker;

        PriceOnlyGateway(SecuritiesBroker broker) {
            this.broker = broker;
        }

        @Override
        public SecuritiesBroker broker() {
            return broker;
        }

        @Override
        public PriceBatch getPrices(Long userRowId, List<ResolvedInstrument> instruments, Deadline deadline) {
            return PriceBatch.of(List.of());
        }
    }

    private static SecuritiesGateways gateways(SecuritiesGateway toss, SecuritiesGateway namu,
                                               SecuritiesBroker primary, SecuritiesBroker... others) {
        return new SecuritiesGateways(List.of(toss, namu), TestConnections.service(primary, others));
    }

    @Nested
    @DisplayName("선택기")
    class Select {

        private final SecuritiesGateway toss = new PriceOnlyGateway(SecuritiesBroker.TOSS);
        private final SecuritiesGateway namu = new FullGateway(SecuritiesBroker.NAMU);

        @Test
        @DisplayName("지정 — 그 증권사만 쓴다(기본이 다른 곳이어도)")
        void specified() {
            SecuritiesGateways sut = gateways(toss, namu, SecuritiesBroker.TOSS, SecuritiesBroker.NAMU);

            assertThat(sut.select(USER, SecuritiesCapability.PRICES, SecuritiesBroker.NAMU)).isSameAs(namu);
        }

        @Test
        @DisplayName("지정 · 연결 없음 — 403 SEC_004(연결하세요)")
        void specifiedNotConnected() {
            SecuritiesGateways sut = gateways(toss, namu, SecuritiesBroker.TOSS);

            assertThatThrownBy(() -> sut.select(USER, SecuritiesCapability.PRICES, SecuritiesBroker.NAMU))
                .isInstanceOf(ExternalServiceException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED);
        }

        @Test
        @DisplayName("지정 · 기능 없음 — 409 SEC_013(연결은 했지만 그 증권사로는 못 본다). 다른 곳으로 넘어가지 않는다")
        void specifiedUnsupported() {
            SecuritiesGateways sut = gateways(toss, namu, SecuritiesBroker.NAMU, SecuritiesBroker.TOSS);

            assertThatThrownBy(() -> sut.select(USER, SecuritiesCapability.CANDLES, SecuritiesBroker.TOSS))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
        }

        @Test
        @DisplayName("미지정 — 기본 증권사가 그 기능을 주면 기본으로")
        void unspecifiedPrimary() {
            SecuritiesGateways sut = gateways(toss, namu, SecuritiesBroker.TOSS, SecuritiesBroker.NAMU);

            assertThat(sut.select(USER, SecuritiesCapability.PRICES, null)).isSameAs(toss);
        }

        @Test
        @DisplayName("미지정 · 폴백 — 기본이 못 주면 그 기능을 주는 다른 연결 증권사로(차트를 통째로 지우지 않는다)")
        void unspecifiedFallback() {
            SecuritiesGateways sut = gateways(toss, namu, SecuritiesBroker.TOSS, SecuritiesBroker.NAMU);

            assertThat(sut.select(USER, SecuritiesCapability.CANDLES, null)).isSameAs(namu);
        }

        @Test
        @DisplayName("미지정 · 연결 없음 — 403")
        void unspecifiedNoConnection() {
            SecuritiesGateways sut = gateways(toss, namu, null);

            assertThatThrownBy(() -> sut.select(USER, SecuritiesCapability.PRICES, null))
                .isInstanceOf(ExternalServiceException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED);
        }

        @Test
        @DisplayName("미지정 · 연결은 있는데 아무도 못 준다 — 409")
        void unspecifiedNobodySupports() {
            SecuritiesGateways sut = gateways(toss, namu, SecuritiesBroker.TOSS);

            assertThatThrownBy(() -> sut.select(USER, SecuritiesCapability.CANDLES, null))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
        }

        @Test
        @DisplayName("추가 조건(캔들 주기) — 맞는 곳으로 넘어가고, 아무도 안 맞으면 그 조건의 오류(SEC_014)")
        void alsoCondition() {
            SecuritiesGateway weekly = new FullGateway(SecuritiesBroker.NAMU) {
                @Override
                public Set<CandleInterval> candleIntervals() {
                    return Set.of(CandleInterval.WEEK_1);
                }
            };
            SecuritiesGateway daily = new FullGateway(SecuritiesBroker.TOSS);
            SecuritiesGateways sut = gateways(daily, weekly, SecuritiesBroker.TOSS, SecuritiesBroker.NAMU);

            assertThat(sut.select(USER, SecuritiesCapability.CANDLES, null,
                g -> g.candleIntervals().contains(CandleInterval.WEEK_1),
                DeskErrorCode.SECURITIES_INTERVAL_UNSUPPORTED)).isSameAs(weekly);
            assertThatThrownBy(() -> sut.select(USER, SecuritiesCapability.CANDLES, SecuritiesBroker.TOSS,
                g -> g.candleIntervals().contains(CandleInterval.WEEK_1),
                DeskErrorCode.SECURITIES_INTERVAL_UNSUPPORTED))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_INTERVAL_UNSUPPORTED);
        }

        @Test
        @DisplayName("기동 — 게이트웨이가 없는 증권사가 있으면 막는다")
        void startupRequiresEveryBroker() {
            SecuritiesGateways sut = new SecuritiesGateways(List.of(toss), TestConnections.service(SecuritiesBroker.TOSS));

            assertThatThrownBy(sut::verifyAndLogCapabilities).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NAMU");
            gateways(toss, namu, SecuritiesBroker.TOSS).verifyAndLogCapabilities();
        }
    }

    @Nested
    @DisplayName("지원 기능 계산 — 덮어썼는가")
    class Capabilities {

        @Test
        @DisplayName("덮어쓴 메서드만 지원으로 센다")
        void countsOverrides() {
            assertThat(new FullGateway(SecuritiesBroker.NAMU).capabilities()).containsExactlyInAnyOrder(
                SecuritiesCapability.PRICES, SecuritiesCapability.EXCHANGE_RATE, SecuritiesCapability.CANDLES);
            assertThat(new PriceOnlyGateway(SecuritiesBroker.TOSS).capabilities())
                .containsExactly(SecuritiesCapability.PRICES);
        }

        @Test
        @DisplayName("CGLIB 프록시여도 진짜 클래스로 센다 — 프록시는 모든 메서드를 다시 선언한다")
        void seesThroughProxy() {
            ProxyFactory factory = new ProxyFactory(new PriceOnlyGateway(SecuritiesBroker.TOSS));
            factory.setProxyTargetClass(true);
            SecuritiesGateway proxy = (SecuritiesGateway) factory.getProxy();

            assertThat(proxy.capabilities()).containsExactly(SecuritiesCapability.PRICES);
        }

        @Test
        @DisplayName("기본 구현은 409 SEC_013 — 미지원은 예외로, 연결 없음(403)과 다르다")
        void defaultsThrowFeatureUnsupported() {
            SecuritiesGateway g = new PriceOnlyGateway(SecuritiesBroker.TOSS);

            assertThatThrownBy(() -> g.getMarketStatus(USER, MarketRegion.KR))
                .isInstanceOf(InvalidValueException.class)
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
            assertThatThrownBy(() -> g.getAccounts(USER))
                .extracting("errorCode").isEqualTo(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
            assertThat(g.candleIntervals()).isEmpty();
        }

        @Test
        @DisplayName("실제 두 게이트웨이 — 나무는 전부, 토스는 기간 실현손익만 빼고 덮어썼다(토스 API 에 없다)")
        void realGateways() {
            Set<SecuritiesCapability> all = java.util.EnumSet.allOf(SecuritiesCapability.class);
            Set<SecuritiesCapability> tossOnly = java.util.EnumSet.complementOf(
                java.util.EnumSet.of(SecuritiesCapability.REALIZED_PNL));
            assertThat(AbstractSecuritiesGateway.capabilitiesOf(io.groo.damda.toss.service.TossSecuritiesGateway.class))
                .isEqualTo(tossOnly);
            assertThat(AbstractSecuritiesGateway.capabilitiesOf(io.groo.damda.namu.service.NamuSecuritiesGateway.class))
                .isEqualTo(all);
        }
    }
}
