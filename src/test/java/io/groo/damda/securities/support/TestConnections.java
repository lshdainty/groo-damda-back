package io.groo.damda.securities.support;

import io.groo.damda.securities.service.SecuritiesCredentialService;
import io.groo.damda.securities.service.dto.SecuritiesCredentialServiceDto.BrokerConnection;
import io.groo.damda.securities.type.SecuritiesBroker;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 시험용 증권사 연결 상태 — 선택기가 읽는 목록을 만든다. */
public final class TestConnections {

    private TestConnections() {
    }

    public static BrokerConnection connected(SecuritiesBroker broker, boolean primary) {
        return new BrokerConnection(broker, broker.getDisplayName(), broker.getIssueUrl(), broker.getKeyLabel(),
            broker.getSecretLabel(), true, true, null, primary);
    }

    /** 미연결 증권사까지 포함한 전체 목록 — 실제 {@code getConnections} 처럼 enum 순서로. */
    public static List<BrokerConnection> of(SecuritiesBroker primary, SecuritiesBroker... others) {
        List<SecuritiesBroker> connected = new ArrayList<>(Arrays.asList(others));
        if (primary != null) {
            connected.add(primary);
        }
        return Arrays.stream(SecuritiesBroker.values())
            .map(b -> connected.contains(b) ? connected(b, b == primary) : BrokerConnection.notConnected(b))
            .toList();
    }

    /** 모든 사용자가 같은 연결 상태인 자격 서비스 목. */
    public static SecuritiesCredentialService service(SecuritiesBroker primary, SecuritiesBroker... others) {
        SecuritiesCredentialService service = mock(SecuritiesCredentialService.class);
        given(service.getConnections(anyLong())).willReturn(of(primary, others));
        return service;
    }
}
