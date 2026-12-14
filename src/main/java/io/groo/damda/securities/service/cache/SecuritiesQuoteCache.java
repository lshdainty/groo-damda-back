package io.groo.damda.securities.service.cache;

import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.config.SecuritiesCacheProperties;
import io.groo.damda.securities.service.SecuritiesGateway;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import io.groo.damda.securities.type.SecuritiesBroker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 증권사 무관 시세 캐시 — 신선 · 지난 값 · 묶음 예산을 한 곳에서 한다.
 *
 * <p>예전엔 나무 서비스 안에만 있었고 토스는 캐시가 없었다. 그래서 같은 종목이 증권사에 따라 다르게 버텼고, 옛
 * 증권사별 경로와 공통 경로가 캐시를 따로 들면 같은 상류를 두 번 쳐 429 가 다시 났다. 이제 모든 시세 경로가 여기를
 * 지난다.
 *
 * <h2>한 항목이 두 몫을 한다</h2>
 * 받은 지 신선 기간(나무 20초 · 토스 5초) 안이면 <b>신선</b> — 상류를 안 부르고 그대로 낸다. 그보다 오래됐어도
 * 지난 값 상한(600초) 안이면 <b>지난 값</b> — 상류를 못 불렀거나(유량 제한 · 예산) 실패했을 때만 {@code stale=true}
 * 로 대신 낸다. 그래서 항목을 신선 기간이 아니라 지난 값 상한까지 들고 있다.
 *
 * <h2>키는 증권사 · 사용자 · 시장 · 종목</h2>
 * 사용자마다 자기 키로 받은 값이다 — 남에게 내주지 않는다. 증권사도 키에 넣는다: 탭마다 그 증권사 값을 보여야 해서
 * 토스로 받은 값을 나무 탭에 내면 안 된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecuritiesQuoteCache {

    private record Cached(PriceQuote quote, long fetchedAtMillis) {
        boolean youngerThan(long now, long ageMillis) {
            return now - fetchedAtMillis < ageMillis;
        }
    }

    private final SecuritiesCacheProperties properties;
    private final Clock clock;
    private final Map<String, Cached> entries = new ConcurrentHashMap<>();

    /**
     * 시세를 캐시에서 채우고 모자란 것만 게이트웨이로 받는다. 결과는 요청 순서다.
     *
     * <p>게이트웨이가 통째로 실패했는데(토스 다건 1콜이 5xx · 키 만료) 낼 것이 <b>하나도 없으면</b> 그 예외를 그대로
     * 던진다 — 빈 목록으로 삼키면 "키를 다시 연결하세요"(SEC_015) 같은 안내가 사라진다. 지난 값이라도 낼 수 있으면
     * 그걸 낸다.
     *
     * @param allowStale false 면 지난 값을 쓰지 않는다 — 16시 스냅샷(종가 기록)용. 신선 캐시와 새로 받은 값만
     */
    public PriceBatch load(SecuritiesGateway gateway, Long userRowId, List<ResolvedInstrument> instruments,
                           boolean allowStale) {
        SecuritiesBroker broker = gateway.broker();
        long freshMillis = properties.quoteFreshMillis(broker);
        long staleMillis = properties.getQuoteStaleMaxSeconds() * 1000L;

        Map<String, ResolvedInstrument> byKey = new LinkedHashMap<>();
        for (ResolvedInstrument instrument : instruments) {
            if (instrument.symbol() != null && !instrument.symbol().isBlank()) {
                byKey.putIfAbsent(key(broker, userRowId, instrument.marketCode(), instrument.symbol()), instrument);
            }
        }

        long now = clock.millis();
        Map<String, PriceQuote> found = new LinkedHashMap<>();
        List<ResolvedInstrument> misses = new ArrayList<>();
        int fresh = 0;
        for (Map.Entry<String, ResolvedInstrument> e : byKey.entrySet()) {
            Cached hit = entries.get(e.getKey());
            if (hit != null && hit.youngerThan(now, freshMillis)) {
                found.put(e.getKey(), hit.quote());
                fresh++;
            } else {
                misses.add(e.getValue());
            }
        }

        PriceBatch batch = PriceBatch.of(List.of());
        RuntimeException thrown = null;
        if (!misses.isEmpty()) {
            try {
                batch = gateway.getPrices(userRowId, misses,
                    Deadline.after(clock, properties.getPriceBatchBudgetMs()));
            } catch (BrokerRateLimitException e) {
                batch = new PriceBatch(List.of(), true, false, 0);
            } catch (RuntimeException e) {
                thrown = e;
                batch = new PriceBatch(List.of(), false, false, misses.size());
            }
        }

        int fetched = 0;
        for (PriceQuote quote : batch.quotes()) {
            String key = key(broker, userRowId, quote.marketCode(), quote.symbol());
            if (byKey.containsKey(key)) {
                store(key, quote, Math.max(freshMillis, staleMillis));
                found.put(key, quote);
                fetched++;
            }
        }

        int stale = 0;
        if (allowStale) {
            long at = clock.millis();
            for (ResolvedInstrument miss : misses) {
                String key = key(broker, userRowId, miss.marketCode(), miss.symbol());
                Cached hit = entries.get(key);
                if (!found.containsKey(key) && hit != null && hit.youngerThan(at, staleMillis)) {
                    found.put(key, hit.quote().asStale());
                    stale++;
                }
            }
        }

        if (thrown != null && found.isEmpty()) {
            throw thrown;
        }
        if (batch.troubled()) {
            log.warn("증권 시세 묶음 - 일부를 새로 못 받았다({}): broker={}, userRowId={}, 요청={}, 신선캐시={}, "
                    + "새로받음={}, 지난값={}, 빠짐={}",
                reason(batch), broker, userRowId, byKey.size(), fresh, fetched, stale, byKey.size() - found.size());
        }

        List<PriceQuote> ordered = new ArrayList<>();
        byKey.keySet().forEach(key -> {
            PriceQuote q = found.get(key);
            if (q != null) {
                ordered.add(q);
            }
        });
        return new PriceBatch(ordered, batch.rateLimited(), batch.overBudget(), batch.failed());
    }

    /** 상한을 넘으면 지난 값으로도 못 쓸 만큼 오래된 것을 걷고, 그래도 넘치면 비운다. */
    private void store(String key, PriceQuote quote, long keepMillis) {
        long now = clock.millis();
        if (entries.size() >= properties.getQuoteMaxEntries()) {
            entries.entrySet().removeIf(e -> !e.getValue().youngerThan(now, keepMillis));
            if (entries.size() >= properties.getQuoteMaxEntries()) {
                log.warn("증권 시세 캐시 상한 초과 - 비운다: {}건", entries.size());
                entries.clear();
            }
        }
        entries.put(key, new Cached(quote, now));
    }

    static String key(SecuritiesBroker broker, Long userRowId, String marketCode, String symbol) {
        return broker + ":" + userRowId + ":" + (marketCode == null ? "-" : marketCode) + ":"
            + symbol.trim().toUpperCase(Locale.ROOT);
    }

    private static String reason(PriceBatch batch) {
        List<String> r = new ArrayList<>();
        if (batch.rateLimited()) {
            r.add("유량제한");
        }
        if (batch.overBudget()) {
            r.add("시간예산");
        }
        if (batch.failed() > 0) {
            r.add("실패" + batch.failed());
        }
        return String.join(",", r);
    }

    int size() {
        return entries.size();
    }
}
