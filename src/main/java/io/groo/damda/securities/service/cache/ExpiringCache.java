package io.groo.damda.securities.service.cache;

import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 만료 시각이 있는 인스턴스별 메모리 캐시. 읽기 전용 시세라 인스턴스마다 따로 들고 있어도 정확성에 영향이 없다
 * (못 찾으면 상류에서 다시 받는다).
 *
 * <p><b>상한을 둔다.</b> 키에 커서 · 날짜가 들어가는 캐시는 쓰기만 해도 는다. 넘치면 만료분부터 걷고, 그래도 넘치면
 * 통째로 비운다 — 비워도 다음 요청이 다시 받아 오므로 틀리지 않는다.
 *
 * @param <V> 값. null 은 담지 않는다 — "못 구했다" 를 기억하려면 그 뜻을 담은 값을 넣는다
 */
@Slf4j
public final class ExpiringCache<V> {

    private record Entry<V>(V value, long expiresAtMillis) {
    }

    private final String name;
    private final int maxEntries;
    private final Clock clock;
    private final Map<String, Entry<V>> entries = new ConcurrentHashMap<>();

    public ExpiringCache(String name, int maxEntries, Clock clock) {
        this.name = name;
        this.maxEntries = maxEntries;
        this.clock = clock;
    }

    /** 아직 살아 있는 값. 없거나 만료면 null. */
    public V get(String key) {
        Entry<V> hit = entries.get(key);
        return hit != null && clock.millis() < hit.expiresAtMillis() ? hit.value() : null;
    }

    /** {@code ttlMillis} 동안 기억한다. 0 이하면 담지 않는다(캐시를 끈 것). */
    public void put(String key, V value, long ttlMillis) {
        if (ttlMillis <= 0 || value == null) {
            return;
        }
        long now = clock.millis();
        if (entries.size() >= maxEntries) {
            entries.entrySet().removeIf(e -> now >= e.getValue().expiresAtMillis());
            if (entries.size() >= maxEntries) {
                log.warn("증권 {} 캐시 상한 초과 - 비운다: {}건", name, entries.size());
                entries.clear();
            }
        }
        entries.put(key, new Entry<>(value, now + ttlMillis));
    }

    /** 지운다 — 값이 바뀐 걸 안 쪽(연결 해제 · 재등록)이 만료를 기다리지 않게 한다. */
    public void remove(String key) {
        entries.remove(key);
    }

    int size() {
        return entries.size();
    }
}
