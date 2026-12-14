package io.groo.damda.securities.service;

import io.groo.core.exception.EntityNotFoundException;
import io.groo.core.type.YNType;
import io.groo.damda.common.crypto.AesGcmCipher;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.securities.client.BrokerTokenManagers;
import io.groo.damda.securities.domain.UserSecuritiesCredential;
import io.groo.damda.securities.repository.UserSecuritiesCredentialRepository;
import io.groo.damda.securities.service.cache.SecuritiesAccountCache;
import io.groo.damda.securities.service.dto.SecuritiesCredentialServiceDto.BrokerConnection;
import io.groo.damda.securities.type.SecuritiesBroker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SecuritiesCredentialServiceImpl implements SecuritiesCredentialService {

    private final UserSecuritiesCredentialRepository credentialRepository;
    private final AesGcmCipher cipher;
    private final BrokerTokenManagers tokenManagers;
    private final SecuritiesAccountCache accountCache;

    @Override
    @Transactional
    public void register(Long userRowId, SecuritiesBroker broker, String apiKey, String apiSecret) {
        // 1) 해당 증권사 토큰발급으로 즉시 검증 — 저장한 뒤에 틀린 키였다고 알면 늦다.
        //    검증에 쓴 토큰은 그대로 캐시에 들어간다(커밋 이후). 예전에는 버리고 아래에서
        //    캐시까지 비워 등록 1회당 발급이 2회 나갔다 = 나무 알림톡 2건.
        tokenManagers.of(broker).verifyAndCache(userRowId, apiKey, apiSecret);

        // 2) 암호화 저장(UPSERT)
        String keyEnc = cipher.encrypt(apiKey);
        String secretEnc = cipher.encrypt(apiSecret);
        LocalDateTime now = LocalDateTime.now();

        UserSecuritiesCredential cred = credentialRepository
            .findByUserRowIdAndBroker(userRowId, broker).orElse(null);
        if (cred == null) {
            cred = credentialRepository.save(
                UserSecuritiesCredential.verified(userRowId, broker, keyEnc, secretEnc, now));
        } else {
            cred.reRegister(keyEnc, secretEnc, now);
        }

        // 3) 첫 연결이면 기본 시세 소스로 — 선택의 여지가 없으므로 묻지 않는다.
        if (activeCredentials(userRowId).stream().noneMatch(UserSecuritiesCredential::isPrimarySource)) {
            cred.markPrimary(true);
        }

        // 4) 토큰 캐시 무효화는 없다 — 1) 이 커밋 후 새 토큰으로 덮어쓴다. 여기서 비우면
        //    방금 받은 토큰까지 날아가 다음 호출이 또 발급을 부른다.
        // 5) 계좌 목록은 비운다 — 재등록은 다른 계정의 키일 수 있어, 옛 키로 받은 목록이 남으면 남의 계좌를 기본값으로 고른다.
        evictAccountsAfterCommit(userRowId, broker);
        log.info("{} 크리덴셜 등록 완료 (userRowId={})", broker, userRowId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BrokerConnection> getConnections(Long userRowId) {
        Map<SecuritiesBroker, UserSecuritiesCredential> active = new EnumMap<>(SecuritiesBroker.class);
        for (UserSecuritiesCredential c : activeCredentials(userRowId)) {
            active.put(c.getBroker(), c);
        }
        // 미연결 증권사도 내려보낸다 — 화면이 "무엇을 연결할 수 있는지" 를 서버에서 받아 그린다.
        List<BrokerConnection> connections = new ArrayList<>();
        for (SecuritiesBroker broker : SecuritiesBroker.values()) {
            UserSecuritiesCredential cred = active.get(broker);
            connections.add(cred == null ? BrokerConnection.notConnected(broker) : BrokerConnection.of(cred));
        }
        return connections;
    }

    @Override
    @Transactional
    public void disconnect(Long userRowId, SecuritiesBroker broker) {
        credentialRepository.findByUserRowIdAndBroker(userRowId, broker)
            .ifPresent(cred -> {
                boolean wasPrimary = cred.isPrimarySource();
                cred.disconnect();
                // 기본 소스를 끊으면 자산 평가가 통째로 멈춘다. 남은 연결이 있으면 승계한다 —
                // 사용자가 아무것도 안 했는데 평가액이 사라지는 것보다 낫다.
                if (wasPrimary) {
                    activeCredentials(userRowId).stream()
                        .filter(c -> c.getBroker() != broker)
                        .findFirst()
                        .ifPresent(next -> {
                            next.markPrimary(true);
                            log.info("기본 시세 소스 승계: {} → {} (userRowId={})", broker, next.getBroker(), userRowId);
                        });
                }
            });
        tokenManagers.of(broker).invalidate(userRowId);
        // 끊은 뒤 다시 연결하면 그때 목록을 새로 받아야 한다 — 끊긴 동안의 목록을 TTL 까지 들고 있지 않는다.
        evictAccountsAfterCommit(userRowId, broker);
        log.info("{} 크리덴셜 해제 (userRowId={})", broker, userRowId);
    }

    /**
     * 계좌 목록 캐시를 비운다. 트랜잭션 안이면 <b>커밋 이후로</b> 미룬다 — 커밋 전에 비우면 그 사이 들어온 조회가 아직 남은
     * 옛 키 · 옛 토큰으로 목록을 다시 받아 담는다. 롤백이면 아무것도 바뀌지 않았으니 비울 이유가 없다.
     */
    private void evictAccountsAfterCommit(Long userRowId, SecuritiesBroker broker) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            accountCache.evict(userRowId, broker);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                accountCache.evict(userRowId, broker);
            }
        });
    }

    @Override
    @Transactional
    public void setPrimary(Long userRowId, SecuritiesBroker broker) {
        List<UserSecuritiesCredential> active = activeCredentials(userRowId);
        UserSecuritiesCredential target = active.stream()
            .filter(c -> c.getBroker() == broker)
            .findFirst()
            .orElseThrow(() -> new EntityNotFoundException(DeskErrorCode.SECURITIES_CREDENTIAL_REQUIRED));
        // 최대 1건 Y 는 DB 제약이 아니라 여기서 지킨다.
        active.forEach(c -> c.markPrimary(c == target));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SecuritiesBroker> getPrimaryBroker(Long userRowId) {
        List<UserSecuritiesCredential> active = activeCredentials(userRowId);
        return active.stream()
            .filter(UserSecuritiesCredential::isPrimarySource)
            .findFirst()
            // 지정이 없는데 연결은 있는 상태 — 마이그레이션 직후나 승계 실패에서 나올 수 있다.
            // 평가를 멈추는 대신 등록 순서가 빠른 것으로 본다.
            .or(() -> active.stream().findFirst())
            .map(UserSecuritiesCredential::getBroker);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isConnected(Long userRowId, SecuritiesBroker broker) {
        return credentialRepository
            .findByUserRowIdAndBrokerAndIsDeletedAndIsVerified(userRowId, broker, YNType.N, YNType.Y)
            .isPresent();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAnyConnection(Long userRowId) {
        return !activeCredentials(userRowId).isEmpty();
    }

    private List<UserSecuritiesCredential> activeCredentials(Long userRowId) {
        return credentialRepository.findAllByUserRowIdAndIsDeletedAndIsVerified(userRowId, YNType.N, YNType.Y);
    }
}
