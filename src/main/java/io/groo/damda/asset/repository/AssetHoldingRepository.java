package io.groo.damda.asset.repository;

import io.groo.damda.asset.domain.AssetHolding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AssetHoldingRepository extends JpaRepository<AssetHolding, Long> {

    /** 자산의 활성 보유 — 정렬순. */
    @Query("""
        select h from AssetHolding h
        where h.asset.rowId = :assetRowId
          and h.isDeleted = io.groo.core.type.YNType.N
        order by h.sortOrder asc, h.rowId asc
        """)
    List<AssetHolding> findActiveByAsset(@Param("assetRowId") Long assetRowId);

    /** 여러 자산의 활성 보유를 in-query 1회로 일괄 조회 (목록 N+1 방지). */
    @Query("""
        select h from AssetHolding h
        where h.asset.rowId in :assetRowIds
          and h.isDeleted = io.groo.core.type.YNType.N
        order by h.sortOrder asc, h.rowId asc
        """)
    List<AssetHolding> findActiveByAssets(@Param("assetRowIds") List<Long> assetRowIds);

    /**
     * 자산의 보유 <b>전부</b> — 지워진 행까지. 매매 내역 이름 붙이기 전용(질의 1회).
     *
     * <p>매매는 보유 행 아이디(holding_row_id)로 종목 정체(시장코드 · 종목코드 · 별칭)를 찾는다. 다 팔아
     * 지워진 종목의 매매도 이름이 언어를 따라야 해서 삭제 행을 빼지 않는다.
     */
    @Query("""
        select h from AssetHolding h
        where h.asset.rowId = :assetRowId
        order by h.rowId asc
        """)
    List<AssetHolding> findAllByAssetIncludingDeleted(@Param("assetRowId") Long assetRowId);
}
