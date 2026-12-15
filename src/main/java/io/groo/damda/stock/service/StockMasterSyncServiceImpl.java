package io.groo.damda.stock.service;

import io.groo.damda.stock.client.MasterFileClient;
import io.groo.damda.stock.client.dto.ParsedMasterFile;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 마스터파일 동기화를 묶어 실행한다.
 *
 * <p>트랜잭션은 {@link MasterFileSynchronizer} · {@link StockMasterSourceSynchronizer} 가 파일 단위로 잡으므로
 * 여기서는 열지 않는다. 한 파일이 실패해도 나머지는 그대로 진행한다.
 *
 * <p>파일마다 두 갈래로 적재한다 — 종목 마스터(지금까지와 같다)와 원천({@code stock_master_source}, 전 필드 보관 +
 * 새 대사 규칙의 그림자 계산). 원천 쪽이 실패해도 종목 마스터 결과는 그대로다. 원천은 종목 마스터를 갱신한 <b>뒤에</b>
 * 돌아 오늘 반영된 행과 대사한다.
 *
 * <p><b>순서가 의미를 갖는다.</b> {@code MasterFile} 선언 순서대로 도는데, KIS 파일이 앞이고
 * NH 가 뒤다. NH 는 KIS 가 만든 행을 찾아 보강하므로 먼저 돌면 붙일 행이 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockMasterSyncServiceImpl implements StockMasterSyncService {

    private final MasterFileClient masterFileClient;
    private final MasterFileSynchronizer fileSynchronizer;
    private final StockMasterSourceSynchronizer sourceSynchronizer;

    @Override
    public List<StockMasterSyncResult> syncAll() {
        List<StockMasterSyncResult> results = new ArrayList<>();
        for (MasterFile file : MasterFile.values()) {
            ParsedMasterFile parsed;
            try {
                parsed = masterFileClient.fetch(file);
            } catch (RuntimeException e) {
                // 한 파일의 다운로드 오류가 나머지 파일까지 막지 않도록 삼킨다.
                log.error("종목 마스터 동기화 중 오류: file={}", file, e);
                results.add(StockMasterSyncResult.failed(file));
                continue;
            }
            try {
                results.add(fileSynchronizer.sync(file, parsed.instruments()));
            } catch (RuntimeException e) {
                log.error("종목 마스터 동기화 중 오류: file={}", file, e);
                results.add(StockMasterSyncResult.failed(file));
            }
            try {
                sourceSynchronizer.sync(file, parsed.sources());
            } catch (RuntimeException e) {
                // 원천은 그림자 기록이다 — 실패해도 종목 마스터 결과를 실패로 돌리지 않는다.
                log.error("종목 원천 동기화 중 오류: file={}", file, e);
            }
        }
        try {
            sourceSynchronizer.logSummary();
        } catch (RuntimeException e) {
            log.error("종목 원천 대사 요약 실패", e);
        }
        return results;
    }
}
