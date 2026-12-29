package io.groo.damda.stock.scheduler;

import io.groo.damda.stock.service.StockMasterAdminRequestProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 종목 마스터 관리자 요청(보류 승인 · 버리기)을 주기적으로 처리한다 — 카드 수집기가 표에 넣고 여기서 집어 간다.
 *
 * <p>처리가 끝난 뒤 다음 처리까지 쉬는 fixedDelay 라 처리가 길어져도 겹치지 않는다. 기본 30초.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.stock.admin.request", name = "enabled", havingValue = "true", matchIfMissing = true)
public class StockMasterAdminRequestScheduler {

    private final StockMasterAdminRequestProcessor processor;

    @Scheduled(fixedDelayString = "${app.stock.admin.request.poll-delay:30s}",
        initialDelayString = "${app.stock.admin.request.poll-delay:30s}")
    public void process() {
        try {
            processor.processPending();
        } catch (RuntimeException e) {
            log.error("종목 마스터 관리자 요청 처리 주기 실패", e);
        }
    }
}
