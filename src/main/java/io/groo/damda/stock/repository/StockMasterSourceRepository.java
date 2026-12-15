package io.groo.damda.stock.repository;

import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface StockMasterSourceRepository {

    /**
     * 파일 하나의 원천 전부를 대조용 투영으로 읽는다 — 비활성 · 삭제분까지(빼고 보면 유니크 키에 걸려 재적재가 실패한다).
     *
     * <p>엔티티로 올리면 수만 행의 payload(LONGTEXT)와 스냅샷이 트랜잭션 끝까지 남는다. 대조에는 해시 · 대사 결과 ·
     * 상태만 필요하다 — payload · 이름 칸은 읽지 않는다.
     */
    List<SyncState> findSyncStates(MasterFile file);

    /** 원천 행들을 엔티티로 읽는다 — 동기화가 고칠 행만 덩어리로 올린다. */
    List<StockMasterSource> findAllByRowIdIn(Collection<Long> rowIds);

    /** 고친 엔티티를 DB 로 내려 보내고 그 엔티티들만 영속성 컨텍스트에서 뗀다 — 덩어리마다 메모리를 비운다. */
    void flushAndDetach(Collection<StockMasterSource> rows);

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
     * 한 파일의 payload 를 한 번에 읽지 않도록 rowId 키셋으로 나눠 읽는다.
     *
     * @param afterRowId 이 rowId 보다 큰 행만. null 이면 처음부터
     * @param limit      최대 행 수
     * @return rowId 오름차순
     */
    List<SourceRow> findActiveRows(MasterFile file, Long afterRowId, int limit);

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

    /** 동기화가 대조하는 원천 한 행 — payload 없이 해시 · 대사 결과 · 상태만. */
    record SyncState(Long rowId, String sourceMarket, String sourceSymbol, String matchSymbol, String payloadHash,
                     Long stockMasterRowId, SourceMatchStatus matchStatus, boolean active, boolean deleted) {

        /** 파일 안 유니크 키 — {@code SourceRecord.key()} 와 같은 모양. */
        public String key() {
            return sourceMarket + ':' + sourceSymbol;
        }
    }

    record StatusCount(MasterSource source, SourceMatchStatus status, boolean active, long count) {
    }
}
