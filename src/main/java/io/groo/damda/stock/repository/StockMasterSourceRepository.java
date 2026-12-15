package io.groo.damda.stock.repository;

import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface StockMasterSourceRepository {

    /** 파일 하나의 원천 전부 — 비활성 · 삭제분까지. 동기화 대조용(빼고 보면 유니크 키에 걸려 재적재가 실패한다). */
    List<StockMasterSource> findAllByMasterFile(MasterFile file);

    /** 전체 행 수. 기동 백필이 "비었나" 를 본다. */
    long countAll();

    /**
     * 파일의 활성 행 중 {@code lastSeenDate} 가 오늘보다 앞선 행을 오늘로 올린다 — 한 문장.
     *
     * <p>안 바뀐 수만 행을 엔티티로 하나씩 고치면 매일 그만큼 UPDATE 가 나간다. 바뀐 행 · 비활성화는 엔티티가
     * 처리하므로 먼저 flush 한 뒤 남은 활성 행만 올린다.
     *
     * @return 올린 행 수
     */
    long markSeen(MasterFile file, LocalDate today);

    /** (소스, 대사 상태, 활성) 별 행 수 — 삭제분 제외. 동기화 요약 로그용. */
    List<StatusCount> countByStatus();

    /**
     * 활성 원천의 대사 심볼 — 파일 · 원천 시장으로 거른다. 미국 티커 중복 · 합집합 집계용.
     *
     * @param sourceMarkets null 이면 시장으로 거르지 않는다
     */
    List<String> findActiveMatchSymbols(Collection<MasterFile> files, Collection<String> sourceMarkets);

    StockMasterSource save(StockMasterSource source);

    /**
     * 파일 하나의 <b>활성</b> 원천을 투영으로 읽는다 — 삭제분 제외. 새 동기화 경로(원천 → 마스터)가 쓴다.
     *
     * <p>엔티티로 올리면 수만 행이 영속성 컨텍스트에 스냅샷까지 쌓인다. 파생에는 값만 필요하다.
     */
    List<SourceRow> findActiveRows(MasterFile file);

    /**
     * 원천 행들의 대사 결과를 한 문장으로 고친다 — 같은 (마스터 행, 상태) 로 가는 행을 묶어 부른다.
     *
     * @return 고친 행 수
     */
    long updateMatch(Collection<Long> rowIds, Long stockMasterRowId, SourceMatchStatus status);

    /** 새 경로가 읽는 원천 한 행. {@code payload} 는 파일 전 필드 JSON. */
    record SourceRow(Long rowId, MasterFile masterFile, String sourceMarket, String matchSymbol,
                     String standardCode, String nameKr, String nameEn, String sourceType, String currency,
                     String payload, Long stockMasterRowId, SourceMatchStatus matchStatus) {
    }

    record StatusCount(MasterSource source, SourceMatchStatus status, boolean active, long count) {
    }
}
