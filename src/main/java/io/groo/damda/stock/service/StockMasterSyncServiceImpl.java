package io.groo.damda.stock.service;

import io.groo.damda.stock.client.MasterFileClient;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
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

    /**
     * 파일 결과는 원천 동기화 결과다(종목 마스터 변경은 시장 단위라 파생 로그가 따로 남긴다).
     * 받기 · 원천 동기화에 실패한 파일은 어제까지의 원천이 그대로 활성이라 파생은 그 값으로 돈다.
     */
    @Override
    public List<StockMasterSyncResult> syncAll() {
        List<StockMasterSyncResult> results = new ArrayList<>();
        for (MasterFile file : MasterFile.values()) {
            List<SourceRecord> sources = fetch(file);
            if (sources == null) {
                results.add(StockMasterSyncResult.failed(file));
                continue;
            }
            try {
                StockMasterSourceSyncResult r = sourceSynchronizer.sync(file, sources);
                results.add(new StockMasterSyncResult(file, r.failed(), r.inserted(), r.updated(), r.deactivated(),
                    r.unchanged()));
            } catch (RuntimeException e) {
                log.error("종목 원천 동기화 중 오류: file={}", file, e);
                results.add(StockMasterSyncResult.failed(file));
            }
        }
        try {
            deriver.derive();
        } catch (RuntimeException e) {
            log.error("종목 마스터 파생 실패", e);
        }
        try {
            sourceSynchronizer.logSummary();
        } catch (RuntimeException e) {
            log.error("종목 원천 대사 요약 실패", e);
        }
        return results;
    }

    /** 받기 · 파싱. 한 파일의 다운로드 오류가 나머지 파일까지 막지 않도록 삼키고 null 을 돌려준다. */
    private List<SourceRecord> fetch(MasterFile file) {
        try {
            return masterFileClient.fetch(file);
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 중 오류: file={}", file, e);
            return null;
        }
    }
}
