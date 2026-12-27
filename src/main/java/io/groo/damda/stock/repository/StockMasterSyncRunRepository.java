package io.groo.damda.stock.repository;

import io.groo.damda.stock.domain.StockMasterSyncFileResult;
import io.groo.damda.stock.domain.StockMasterSyncMarketResult;
import io.groo.damda.stock.domain.StockMasterSyncRun;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** 종목 마스터 동기화 회차와 그 파일 · 시장 결과. 쓰는 곳은 회차 기록({@code StockMasterSyncRunRecorder}) 하나다. */
public interface StockMasterSyncRunRepository {

    /**
     * 회차 행을 넣고 바로 flush 한다 — RUNNING 이면 {@code running_slot} 유니크 키가 이 자리에서 걸려야
     * 자리 잡기 실패를 호출한 쪽이 곧바로 안다({@code DataIntegrityViolationException}).
     */
    StockMasterSyncRun insert(StockMasterSyncRun run);

    Optional<StockMasterSyncRun> findById(Long rowId);

    /** RUNNING 인 채로 {@code cutoff} [UTC] 보다 먼저 시작한 회차 — 프로세스가 도중에 죽어 남은 행이다. */
    List<StockMasterSyncRun> findRunningStartedBefore(LocalDateTime cutoff);

    void saveFileResults(Collection<StockMasterSyncFileResult> rows);

    void saveMarketResults(Collection<StockMasterSyncMarketResult> rows);
}
