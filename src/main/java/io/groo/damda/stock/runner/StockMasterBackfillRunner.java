package io.groo.damda.stock.runner;

import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.service.StockMasterSyncRunRecorder;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 기동 시 종목 마스터가 비어 있으면 한 번에 채운다.
 *
 * <p>스케줄러만 있으면 첫 배포 후 다음 날 아침까지 검색이 빈 채로 돌게 된다. 공휴일 백필과 달리
 * 인증·호출 한도가 없는 공개 파일 15개 다운로드가 전부라 기본으로 켜 두고,
 * 이미 데이터가 있으면 count 2회만 하고 그대로 끝난다.
 *
 * <p>종목 원천({@code stock_master_source})이 비어 있어도 돈다 — 원천 테이블이 새로 생긴 배포에서는 종목 마스터는
 * 차 있고 원천만 비어 있다. 동기화는 diff 라 종목 마스터는 그대로 두고 원천만 채운다.
 *
 * <p>회차 기록({@link StockMasterSyncRunRecorder})을 거친다 — 다른 서버의 회차가 도는 중이면 SKIPPED 만 남기고 돌지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.stock.master.backfill", name = "enabled", havingValue = "true", matchIfMissing = true)
public class StockMasterBackfillRunner implements ApplicationRunner {

    private final StockMasterRepository stockMasterRepository;
    private final StockMasterSourceRepository stockMasterSourceRepository;
    private final StockMasterSyncRunRecorder syncRunRecorder;

    @Override
    public void run(ApplicationArguments args) {
        long count = stockMasterRepository.countFileSourced();
        long sourceCount = stockMasterSourceRepository.countAll();
        if (count > 0 && sourceCount > 0) {
            log.debug("종목 마스터 백필 생략 - 이미 적재됨: 종목={}건, 원천={}건", count, sourceCount);
            return;
        }

        log.info("종목 마스터 백필 시작 (비어 있음: 종목={}건, 원천={}건)", count, sourceCount);
        syncRunRecorder.run(StockMasterSyncTrigger.BACKFILL).ifPresent(report -> logResults(report.files()));
    }

    private static void logResults(List<StockMasterSyncResult> results) {
        int inserted = results.stream().mapToInt(StockMasterSyncResult::inserted).sum();
        long failed = results.stream().filter(StockMasterSyncResult::failed).count();
        log.info("종목 마스터 백필 완료: 적재={}건, 실패={}시장", inserted, failed);
    }
}
