package io.groo.damda.stock.runner;

import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.service.StockMasterSyncService;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 기동 백필 — 종목 마스터나 원천 중 하나라도 비면 한 번 채운다. */
@ExtendWith(MockitoExtension.class)
class StockMasterBackfillRunnerTest {

    @Mock private StockMasterRepository stockMasterRepository;
    @Mock private StockMasterSourceRepository stockMasterSourceRepository;
    @Mock private StockMasterSyncService stockMasterSyncService;
    @InjectMocks private StockMasterBackfillRunner runner;

    @Test
    @DisplayName("둘 다 차 있으면 동기화하지 않는다")
    void skipsWhenBothFilled() {
        given(stockMasterRepository.countFileSourced()).willReturn(30_000L);
        given(stockMasterSourceRepository.countAll()).willReturn(60_000L);

        runner.run(null);

        verify(stockMasterSyncService, never()).syncAll();
    }

    @Test
    @DisplayName("원천만 비어 있어도 돈다 — 원천 테이블이 새로 생긴 첫 배포")
    void runsWhenSourceEmpty() {
        given(stockMasterRepository.countFileSourced()).willReturn(30_000L);
        given(stockMasterSourceRepository.countAll()).willReturn(0L);
        given(stockMasterSyncService.syncAll()).willReturn(List.of(StockMasterSyncResult.failed(MasterFile.KIS_NAS)));

        runner.run(null);

        verify(stockMasterSyncService).syncAll();
    }

    @Test
    @DisplayName("종목 마스터가 비어 있으면 돈다")
    void runsWhenMasterEmpty() {
        given(stockMasterRepository.countFileSourced()).willReturn(0L);
        given(stockMasterSourceRepository.countAll()).willReturn(60_000L);
        given(stockMasterSyncService.syncAll()).willReturn(List.of());

        runner.run(null);

        verify(stockMasterSyncService).syncAll();
    }
}
