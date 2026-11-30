package io.groo.damda.assistant.scheduler;

import io.groo.damda.assistant.service.AssistantHistoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 담다 챗봇 대화 이력의 90일 삭제(13-④-h, 사용자 결정 H6). 매일 새벽 4시 30분(서비스 시간대) 한 번, 마지막 턴이
 * 90일 전({@link AssistantHistoryService#KEEP})보다 앞인 대화를 행째 지운다. 기준 시각은 서비스 시계의 [UTC] 로
 * 자바가 만들어 넘긴다 — DB 의 {@code NOW()} 와 견주지 않는다.
 *
 * <p>레포의 예약 작업 선례(구독 만료 · 카드 결제 · 반복 거래 — {@code @Scheduled(cron, zone)} + 실패를 삼키고 로그)를
 * 따른다. 서버가 하나라 잠금은 없다(선례와 같다). 실패해도 다음 날 다시 돈다 — 지우는 일이라 겹쳐도 해가 없다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AssistantHistoryPurgeScheduler {

    private final AssistantHistoryService historyService;

    @Scheduled(cron = "${app.assistant.history-purge-cron:0 30 4 * * *}", zone = "${app.scheduler.zone:Asia/Seoul}")
    public void purge() {
        try {
            int removed = historyService.purgeIdleBefore(historyService.purgeCutoff());
            if (removed > 0) {
                log.info("챗봇 대화 이력 90일 삭제: {}개", removed);
            }
        } catch (Exception e) {
            log.error("챗봇 대화 이력 90일 삭제 실패: {}", e.getClass().getSimpleName());
        }
    }
}
