package io.groo.damda.securities.service.cache;

import io.groo.damda.securities.client.http.BrokerRateLimitException;
import io.groo.damda.securities.service.dto.Deadline;
import io.groo.damda.securities.service.dto.PriceBatch;
import io.groo.damda.securities.service.dto.PriceQuote;
import io.groo.damda.securities.service.dto.ResolvedInstrument;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * 종목마다 1콜씩 부르는 증권사(나무)의 시세 묶음을 도는 공통 규칙.
 *
 * <p>몇 번 부를지는 구현체가 정하지만, <b>언제 멈추는지</b>는 증권사와 무관하게 같아야 해서 여기 둔다.
 * <ul>
 *   <li><b>유량 제한이면 남은 종목은 부르지 않는다</b> — 예전엔 429 를 받고도 남은 종목을 계속 쳐서 종목마다 429 를
 *       또 맞았다(보유 12종목이면 6번째쯤부터 끝까지 · 운영 ERROR 로그의 97%). 상류 429 든 우리 조절기가 자리를
 *       못 줬든 같다</li>
 *   <li><b>예산이 지나면 멈춘다</b> — 받은 건 캐시에 남아 다음 폴링이 나머지를 이어 받는다</li>
 *   <li><b>한 종목 실패는 그 종목만</b> 빼고 계속한다 — 전체를 접으면 자산 평가가 통째로 멈춘다</li>
 * </ul>
 */
@Slf4j
public final class PerInstrumentPrices {

    private PerInstrumentPrices() {
    }

    /**
     * @param fetch 종목 하나와 남은 예산을 받아 상류를 부른다. 못 구했으면 null(실패로 센다)
     */
    public static PriceBatch run(List<ResolvedInstrument> instruments, Deadline deadline, Clock clock,
                                 BiFunction<ResolvedInstrument, Duration, PriceQuote> fetch) {
        List<PriceQuote> quotes = new ArrayList<>();
        int failed = 0;
        for (ResolvedInstrument instrument : instruments) {
            if (deadline.passed(clock)) {
                return new PriceBatch(quotes, false, true, failed);
            }
            try {
                PriceQuote quote = fetch.apply(instrument, deadline.remaining(clock));
                if (quote == null) {
                    failed++;
                } else {
                    quotes.add(quote);
                }
            } catch (BrokerRateLimitException e) {
                // 클라이언트가 이미 WARN 을 남겼다. 여기선 묶음을 멈추기만 한다.
                return new PriceBatch(quotes, true, false, failed);
            } catch (RuntimeException e) {
                failed++;
                log.warn("증권 시세 조회 실패 - symbol={}: {}", instrument.symbol(), e.getMessage());
            }
        }
        return new PriceBatch(quotes, false, false, failed);
    }
}
