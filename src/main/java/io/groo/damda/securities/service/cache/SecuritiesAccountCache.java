package io.groo.damda.securities.service.cache;

import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.type.SecuritiesBroker;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 증권사 무관 계좌 목록 캐시 — 키는 <b>증권사 × 사용자</b>. 계좌 계열에서 캐시하는 것은 계좌 목록뿐이다(보유 · 예수금 ·
 * 거래내역은 방금 한 매매가 바로 보여야 해서 캐시하지 않는다).
 *
 * <h2>왜 계좌 목록만 캐시하는가</h2>
 * 보유 · 예수금 · 주문 조회는 {@code accountId} 가 없으면 "첫 사용 가능 계좌" 를 정하려고 계좌 목록을 먼저 부른다. 웹 증권
 * 화면은 보유 · 원화 예수금 · 달러 예수금을 동시에 부르므로 목록 조회가 한 번에 셋 나간다. 토스 ACCOUNT 그룹은 초당
 * 1건이라 셋째가 자리를 못 얻어 502(SEC_003)가 났다(dev 실측) — 화면을 열 때마다 달러 예수금이 실패했다. 나무는 AppKey
 * 합산 초당 4건이라 목록 조회 하나하나가 시세 몫을 깎는다. 계좌 목록은 사용자가 증권사에서 계좌를 새로 트거나 닫을 때만
 * 바뀌므로 잠깐 기억해도 틀리지 않는다.
 *
 * <h2>같은 키는 상류를 한 번만 부른다(single-flight)</h2>
 * TTL 만으로는 위 사고를 못 막는다 — 세 요청이 <b>동시에</b> 캐시를 비어 있는 채로 보기 때문이다. 그래서 비어 있으면 먼저
 * 온 요청 하나만 상류를 부르고, 나머지는 그 결과(성공이든 예외든)를 같이 받는다. 실패는 담지 않는다 — 다음 요청이 다시
 * 부른다. 기다림은 상류 한 번의 시간(유량 대기 + HTTP 타임아웃)을 넘지 않는다.
 *
 * <h2>비우기</h2>
 * 증권사 연결 해제 · 재등록 때 그 사용자 · 증권사 항목을 비운다({@link #evict}). 재등록은 다른 계정의 키일 수 있어 옛 목록이
 * 남으면 남의 계좌를 기본값으로 고른다. 비우는 순간 상류를 부르고 있던 요청이 있으면 그 결과는 담지 않는다 — 옛 키로 받은
 * 목록이 비운 뒤에 들어앉지 않게.
 *
 * <p>인스턴스별 메모리다. 다른 인스턴스는 TTL 로 따라잡는다 — 계좌 목록은 그 사이 어긋나도 금액이 틀리지 않는다.
 */
@Component
public class SecuritiesAccountCache {

    /** 상류를 부르는 중인 요청 하나. 같은 스레드가 다시 들어오면 기다리지 않는다(자기 자신을 기다려 멈춘다). */
    private record Flight(Thread owner, CompletableFuture<List<SecuritiesAccount>> result) {
    }

    private final SecuritiesCacheProperties properties;
    private final ExpiringCache<List<SecuritiesAccount>> cache;
    private final Map<String, Flight> inFlight = new ConcurrentHashMap<>();

    public SecuritiesAccountCache(SecuritiesCacheProperties properties, Clock clock) {
        this.properties = properties;
        this.cache = new ExpiringCache<>("계좌 목록", properties.getAccountListMaxEntries(), clock);
    }

    /**
     * 신선한 목록이 있으면 그것을, 없으면 {@code upstream} 을 <b>키당 한 번만</b> 불러 담고 낸다. 돌려주는 목록은 고칠 수 없다.
     *
     * @param upstream 상류 계좌 목록 조회. 이 안에서 같은 키로 다시 {@code load} 하지 않는다(해도 멈추진 않고 상류로 간다)
     */
    public List<SecuritiesAccount> load(SecuritiesBroker broker, Long userRowId,
                                        Supplier<List<SecuritiesAccount>> upstream) {
        String key = key(broker, userRowId);
        List<SecuritiesAccount> hit = cache.get(key);
        if (hit != null) {
            return hit;
        }

        Flight mine = new Flight(Thread.currentThread(), new CompletableFuture<>());
        Flight running = inFlight.putIfAbsent(key, mine);
        if (running != null) {
            return running.owner() == Thread.currentThread() ? freeze(upstream.get()) : await(running.result());
        }

        try {
            // 자리를 얻기 직전에 앞선 요청이 끝나 값을 담았을 수 있다 — 그러면 상류를 또 부르지 않는다.
            List<SecuritiesAccount> accounts = cache.get(key);
            if (accounts == null) {
                accounts = freeze(upstream.get());
                List<SecuritiesAccount> fetched = accounts;
                // 담는 일과 비우기({@link #evict})가 같은 키 칸에서 차례로 일어나게 맵의 원자 연산 안에서 담는다.
                // 부르는 사이 비워졌으면 이 비행은 맵에 없다 — 옛 목록을 담지 않는다.
                inFlight.computeIfPresent(key, (k, current) -> {
                    if (current == mine) {
                        cache.put(k, fetched, properties.getAccountListTtlSeconds() * 1000L);
                    }
                    return current;
                });
            }
            mine.result().complete(accounts);
            return accounts;
        } catch (RuntimeException | Error e) {
            mine.result().completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(key, mine);
        }
    }

    /** 그 사용자 · 증권사의 목록을 비운다. 상류를 부르고 있던 요청의 결과도 담지 않게 한다. */
    public void evict(Long userRowId, SecuritiesBroker broker) {
        String key = key(broker, userRowId);
        inFlight.remove(key);
        cache.remove(key);
    }

    private static List<SecuritiesAccount> freeze(List<SecuritiesAccount> accounts) {
        return accounts == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(accounts));
    }

    /** 앞선 요청의 결과를 기다린다. 그 요청이 던진 예외는 감싸지 않고 그대로 던진다 — 오류 코드(SEC_003 등)가 같아야 한다. */
    private static List<SecuritiesAccount> await(CompletableFuture<List<SecuritiesAccount>> result) {
        try {
            return result.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            if (e.getCause() instanceof Error err) {
                throw err;
            }
            throw e;
        }
    }

    static String key(SecuritiesBroker broker, Long userRowId) {
        return broker + ":" + userRowId;
    }

    int size() {
        return cache.size();
    }
}
