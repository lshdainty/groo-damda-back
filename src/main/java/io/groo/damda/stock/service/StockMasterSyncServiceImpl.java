package io.groo.damda.stock.service;

import io.groo.damda.stock.client.MasterFileClient;
import io.groo.damda.stock.client.dto.FetchedMasterFile;
import io.groo.damda.stock.exception.MasterFileLayoutChangedException;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.service.dto.StockMasterSyncReport;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMasterSyncFileStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 마스터파일 동기화를 묶어 실행한다 — <b>원천 → 대사 → 마스터</b>.
 *
 * <p>파일마다 원천({@code stock_master_source})만 맞추고, 17개 파일이 다 끝난 뒤 {@link StockMasterDeriver} 가
 * 원천 → 대사 → 마스터를 한 번 돈다(두 소스의 합집합이 필요해서).
 *
 * <p>트랜잭션은 하위 컴포넌트가 파일 · 시장 단위로 잡으므로 여기서는 열지 않는다. 한 파일이 실패해도 나머지는 그대로 진행한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockMasterSyncServiceImpl implements StockMasterSyncService {

    private final MasterFileClient masterFileClient;
    private final StockMasterSourceSynchronizer sourceSynchronizer;
    private final StockMasterDeriver deriver;

    /** 원천 동기화가 빈 파일이라 손대지 않은 경우의 회차 기록 사유. */
    static final String EMPTY_FILE_MESSAGE = "파일에 데이터 없음 — 기존 원천 유지";

    /**
     * 파일 결과는 원천 동기화 결과다(종목 마스터 변경은 시장 단위라 파생 결과 · 로그가 따로 남긴다).
     * 받기 · 원천 동기화에 실패한 파일은 어제까지의 원천이 그대로 활성이라 파생은 그 값으로 돈다.
     */
    @Override
    public StockMasterSyncReport syncAll(StockMasterSyncContext context) {
        List<StockMasterSyncResult> results = new ArrayList<>();
        for (MasterFile file : MasterFile.values()) {
            results.add(syncFile(file));
        }
        StockMasterDeriveResult derived = null;
        String deriveError = null;
        try {
            derived = deriver.derive(context);
        } catch (RuntimeException e) {
            log.error("종목 마스터 파생 실패", e);
            deriveError = describe(e);
        }
        try {
            sourceSynchronizer.logSummary();
        } catch (RuntimeException e) {
            log.error("종목 원천 대사 요약 실패", e);
        }
        return new StockMasterSyncReport(List.copyOf(results), derived, deriveError);
    }

    /** 파일 하나 — 받기 · 파싱 뒤 원천 동기화. 어느 단계의 오류도 삼키고 실패 결과로 돌려준다(나머지 파일을 막지 않게). */
    private StockMasterSyncResult syncFile(MasterFile file) {
        long started = System.nanoTime();
        FetchedMasterFile fetched;
        try {
            fetched = masterFileClient.fetch(file);
        } catch (MasterFileLayoutChangedException e) {
            // 파서가 이미 ERROR 로 크기 · 나머지를 남겼다. 예전처럼 기존 원천을 그대로 쓴다는 것만 남긴다.
            log.warn("종목 원천 동기화 - 파일 구조 개정 의심, 기존 데이터 유지: file={}", file);
            return StockMasterSyncResult.failed(file, StockMasterSyncFileStatus.LAYOUT_CHANGED, null,
                elapsedMs(started), describe(e));
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 중 오류: file={}", file, e);
            return StockMasterSyncResult.failed(file, StockMasterSyncFileStatus.FAILED, null, elapsedMs(started),
                describe(e));
        }
        try {
            StockMasterSourceSyncResult r = sourceSynchronizer.sync(file, fetched.records());
            if (r.failed()) {
                return StockMasterSyncResult.failed(file, StockMasterSyncFileStatus.FAILED, fetched, elapsedMs(started),
                    EMPTY_FILE_MESSAGE);
            }
            return StockMasterSyncResult.ok(fetched, r, elapsedMs(started));
        } catch (RuntimeException e) {
            log.error("종목 원천 동기화 중 오류: file={}", file, e);
            return StockMasterSyncResult.failed(file, StockMasterSyncFileStatus.FAILED, fetched, elapsedMs(started),
                describe(e));
        }
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000L;
    }

    /** 회차 기록용 실패 사유 — 메시지가 없는 예외는 타입 이름으로. */
    private static String describe(RuntimeException e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
