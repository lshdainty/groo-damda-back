package io.groo.damda.stock.scheduler;

import io.groo.damda.stock.service.StockMasterSyncRunRecorder;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMasterSyncFileStatus;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/** 매일 동기화 — 회차 기록을 SCHEDULE 로 거친다. 건너뛴 회차(다른 회차가 도는 중)는 조용히 끝난다. */
@ExtendWith(MockitoExtension.class)
class StockMasterSyncSchedulerTest {

    @Mock private StockMasterSyncRunRecorder syncRunRecorder;
    @InjectMocks private StockMasterSyncScheduler scheduler;

    @Test
    @DisplayName("SCHEDULE 회차로 돌리고 결과를 로그로 남긴다")
    void runsScheduleTrigger() {
        StockMasterSyncResult changed = new StockMasterSyncResult(MasterFile.KIS_NAS, StockMasterSyncFileStatus.OK,
            1, 0, 0, 5, 6, 0, 0, 100L, 10L, null);
        StockMasterSyncResult failed = StockMasterSyncResult.failed(MasterFile.KIS_NYS, StockMasterSyncFileStatus.FAILED,
            null, 1L, "다운로드 실패");
        given(syncRunRecorder.run(StockMasterSyncTrigger.SCHEDULE)).willReturn(Optional.of(
            new StockMasterSyncReport(List.of(changed, failed), StockMasterDeriveResult.ofSkipped(), null)));

        scheduler.sync();

        verify(syncRunRecorder).run(StockMasterSyncTrigger.SCHEDULE);
    }

    @Test
    @DisplayName("다른 회차가 도는 중이라 건너뛰면 아무것도 하지 않는다")
    void skipped() {
        given(syncRunRecorder.run(StockMasterSyncTrigger.SCHEDULE)).willReturn(Optional.empty());

        scheduler.sync();

        verify(syncRunRecorder).run(StockMasterSyncTrigger.SCHEDULE);
    }
}
