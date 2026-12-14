package io.groo.damda.securities.service;

import io.groo.core.exception.ExternalServiceException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.service.dto.SecuritiesCredentialServiceDto.BrokerConnection;
import io.groo.damda.securities.type.SecuritiesBroker;
import io.groo.damda.securities.type.SecuritiesCapability;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * 이 사용자의 이 기능을 어느 증권사 게이트웨이로 부를지 정한다.
 *
 * <h2>규칙</h2>
 * <ul>
 *   <li><b>증권사를 지정하면 그 증권사만</b> 쓴다 — 증권 화면의 탭 하나는 그 증권사 한 벌이라 다른 곳 값으로
 *       채우면 안 된다. 연결이 없으면 403({@code SECURITIES_CREDENTIAL_REQUIRED}), 기능이 없으면 409
 *       ({@code SECURITIES_FEATURE_UNSUPPORTED})</li>
 *   <li><b>지정하지 않으면 기본 증권사 → 그 기능을 주는 다른 연결 증권사</b> 순이다. 캔들 하나 못 준다는 이유로
 *       기본 증권사를 고른 사용자의 차트를 통째로 지우지 않는다 — 시장 데이터는 어디서 받아도 같다</li>
 * </ul>
 *
 * <h2>거절 두 가지는 뜻이 다르다</h2>
 * 403 은 "증권사를 연결하세요", 409 는 "연결한 증권사에서는 볼 수 없어요" 다. 한 코드로 뭉치면 이미 연결한 사용자에게
 * 고칠 방법 없는 "연결하세요" 가 뜬다.
 *
 * <p>게이트웨이를 늘리는 법 — {@link AbstractSecuritiesGateway} 를 상속해 {@code @Component} 를 달면 자동 등록된다.
 * 기동 시 {@link SecuritiesBroker} 전 값에 구현이 있는지 확인하고 증권사마다 지원 기능을 로그로 남긴다.
 */
@Slf4j
@Component
public class SecuritiesGateways {

    private final Map<SecuritiesBroker, SecuritiesGateway> byBroker = new EnumMap<>(SecuritiesBroker.class);
    private final SecuritiesCredentialService credentialService;

    public SecuritiesGateways(List<SecuritiesGateway> gateways, SecuritiesCredentialService credentialService) {
        for (SecuritiesGateway gateway : gateways) {
            byBroker.put(gateway.broker(), gateway);
        }
        this.credentialService = credentialService;
    }

    /**
     * 전 증권사에 게이트웨이가 있는지 보고, 증권사마다 <b>덮어쓴 기능</b>을 로그로 남긴다 — "왜 이 증권사는 차트가
     * 안 뜨지" 를 로그 한 줄로 답하려는 것이다. 계산은 진짜 클래스 기준이다({@code AopUtils.getTargetClass}).
     */
    @PostConstruct
    void verifyAndLogCapabilities() {
        List<SecuritiesBroker> missing = Arrays.stream(SecuritiesBroker.values())
            .filter(b -> !byBroker.containsKey(b))
            .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("게이트웨이가 없는 증권사: " + missing);
        }
        byBroker.forEach((broker, gateway) -> log.info("증권사 게이트웨이 {} ({}) - 지원 {} · 캔들 주기 {} · 시세 종류 {}",
            broker, AopUtils.getTargetClass(gateway).getSimpleName(),
            AbstractSecuritiesGateway.capabilitiesOf(AopUtils.getTargetClass(gateway)), gateway.candleIntervals(),
            gateway.instrumentKinds()));
    }

    /** {@link #select(Long, SecuritiesCapability, SecuritiesBroker, Predicate, DeskErrorCode)} 의 추가 조건 없는 판. */
    public SecuritiesGateway select(Long userRowId, SecuritiesCapability capability, SecuritiesBroker broker) {
        return select(userRowId, capability, broker, g -> true, DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
    }

    /**
     * 게이트웨이를 고른다.
     *
     * @param broker          지정 증권사. null 이면 기본 → 다른 연결 순
     * @param also            기능 말고도 맞아야 하는 조건(예: 캔들 주기). 기능은 있는데 이 조건에서 다 걸러지면
     *                        {@code whenAlsoFails} 로 거절한다
     * @param whenAlsoFails   위 경우의 오류 — 캔들 주기면 {@code SECURITIES_INTERVAL_UNSUPPORTED}(400)
     * @throws ExternalServiceException 연결이 없을 때(403 {@code SECURITIES_CREDENTIAL_REQUIRED})
     * @throws InvalidValueException    연결은 있으나 기능을 주는 곳이 없을 때(409) 또는 추가 조건에서 걸렸을 때
     */
    public SecuritiesGateway select(Long userRowId, SecuritiesCapability capability, SecuritiesBroker broker,
                                    Predicate<SecuritiesGateway> also, DeskErrorCode whenAlsoFails) {
        // 한 번의 조회로 전 증권사 연결 · 기본 여부를 받는다 — 증권사마다 isConnected 를 부르면 질의가 같이 는다.
        List<BrokerConnection> connected = credentialService.getConnections(userRowId).stream()
            .filter(BrokerConnection::connected)
            .toList();

        if (broker != null) {
            if (connected.stream().noneMatch(c -> c.broker() == broker)) {
                throw new ExternalServiceException(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED);
            }
            SecuritiesGateway gateway = byBroker.get(broker);
            if (gateway == null || !gateway.capabilities().contains(capability)) {
                throw new InvalidValueException(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
            }
            if (!also.test(gateway)) {
                throw new InvalidValueException(whenAlsoFails);
            }
            return gateway;
        }

        if (connected.isEmpty()) {
            throw new ExternalServiceException(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED);
        }
        // 기본 증권사를 앞으로 — 나머지는 연결 목록 순서 그대로.
        List<SecuritiesGateway> capable = connected.stream()
            .sorted((a, b) -> Boolean.compare(b.primary(), a.primary()))
            .map(c -> byBroker.get(c.broker()))
            .filter(Objects::nonNull)
            .filter(g -> g.capabilities().contains(capability))
            .toList();
        if (capable.isEmpty()) {
            log.warn("증권사 선택 - 연결된 증권사가 {} 를 주지 않는다: userRowId={}, 연결={}",
                capability, userRowId, connected.stream().map(BrokerConnection::broker).toList());
            throw new InvalidValueException(DeskErrorCode.SECURITIES_FEATURE_UNSUPPORTED);
        }
        return capable.stream()
            .filter(also)
            .findFirst()
            .orElseThrow(() -> new InvalidValueException(whenAlsoFails));
    }
}
