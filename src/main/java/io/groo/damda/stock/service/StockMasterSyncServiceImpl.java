package io.groo.damda.stock.service;

import io.groo.damda.stock.client.MasterFileClient;
import io.groo.damda.stock.client.dto.ParsedMasterFile;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.service.dto.StockMasterSourceSyncResult;
import io.groo.damda.stock.service.dto.StockMasterSyncResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 마스터파일 동기화를 묶어 실행한다.
 *
 * <p>트랜잭션은 하위 컴포넌트가 파일 · 시장 단위로 잡으므로 여기서는 열지 않는다. 한 파일이 실패해도 나머지는 그대로 진행한다.
 *
 * <h2>경로가 둘이고 데이터가 고른다(설정 스위치 없음)</h2>
 * <ul>
 *   <li><b>옛 경로</b> — 종목 마스터에 옛 미국 시장코드(NAS · NYS · AMS · BTQ · PNK) 행이 하나라도 있으면. 파일마다
 *       종목 마스터(소유 시장 upsert + 남의 시장 보강)와 원천(그림자 대사)을 함께 맞춘다. KIS 파일이 앞이고 NH 가 뒤다 —
 *       NH 는 KIS 가 만든 행을 찾아 보강하므로 먼저 돌면 붙일 행이 없다.</li>
 *   <li><b>새 경로</b> — 하나도 없으면. 파일마다 원천만 맞추고, 17개 파일이 다 끝난 뒤 {@link StockMasterDeriver} 가
 *       원천 → 대사 → 마스터를 한 번 돈다.</li>
 * </ul>
 * groo-sql M2 가 미국 행을 {@code US} 로 옮기면 재시작 없이 다음 동기화부터 새 경로가 된다. 판정은 동기화를 시작할 때
 * 한 번 한다 — 도중에 경로가 바뀌지 않게.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockMasterSyncServiceImpl implements StockMasterSyncService {

    private final MasterFileClient masterFileClient;
    private final MasterFileSynchronizer fileSynchronizer;
    private final StockMasterSourceSynchronizer sourceSynchronizer;
    private final StockMasterDeriver deriver;
    private final StockMasterRepository stockMasterRepository;

    @Override
    public List<StockMasterSyncResult> syncAll() {
        boolean legacy = usesLegacyPath();
        log.info("종목 마스터 동기화 경로: {}", legacy ? "옛 경로(옛 미국 시장코드 행 있음)" : "새 경로(원천 → 대사 → 마스터)");
        List<StockMasterSyncResult> results = legacy ? syncLegacy() : syncDerived();
        try {
            sourceSynchronizer.logSummary();
        } catch (RuntimeException e) {
            log.error("종목 원천 대사 요약 실패", e);
        }
        return results;
    }

    /** 옛 미국 시장코드 행이 하나라도 남아 있으면 옛 경로다. */
    boolean usesLegacyPath() {
        return stockMasterRepository.existsByMarketIn(StockMarket.LEGACY_US);
    }

    private List<StockMasterSyncResult> syncLegacy() {
        List<StockMasterSyncResult> results = new ArrayList<>();
        for (MasterFile file : MasterFile.values()) {
            ParsedMasterFile parsed = fetch(file);
            if (parsed == null) {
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
                sourceSynchronizer.sync(file, parsed.sources(), true);
            } catch (RuntimeException e) {
                // 원천은 그림자 기록이다 — 실패해도 종목 마스터 결과를 실패로 돌리지 않는다.
                log.error("종목 원천 동기화 중 오류: file={}", file, e);
            }
        }
        return results;
    }

    /**
     * 새 경로. 파일 결과는 원천 동기화 결과다(종목 마스터 변경은 시장 단위라 파생 로그가 따로 남긴다).
     * 받기 · 원천 동기화에 실패한 파일은 어제까지의 원천이 그대로 활성이라 파생은 그 값으로 돈다.
     */
    private List<StockMasterSyncResult> syncDerived() {
        List<StockMasterSyncResult> results = new ArrayList<>();
        for (MasterFile file : MasterFile.values()) {
            ParsedMasterFile parsed = fetch(file);
            if (parsed == null) {
                results.add(StockMasterSyncResult.failed(file));
                continue;
            }
            try {
                StockMasterSourceSyncResult r = sourceSynchronizer.sync(file, parsed.sources(), false);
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
        return results;
    }

    /** 받기 · 파싱. 한 파일의 다운로드 오류가 나머지 파일까지 막지 않도록 삼키고 null 을 돌려준다. */
    private ParsedMasterFile fetch(MasterFile file) {
        try {
            return masterFileClient.fetch(file);
        } catch (RuntimeException e) {
            log.error("종목 마스터 동기화 중 오류: file={}", file, e);
            return null;
        }
    }
}
