package io.groo.damda.toss.api;

import io.groo.damda.securities.client.http.BrokerRequest;
import io.groo.damda.toss.api.dto.TossSectorApiDto;
import io.groo.damda.toss.client.TossHttpClient;
import io.groo.damda.toss.client.TossRateLimitGroup;
import io.groo.damda.toss.client.dto.TossEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * 토스증권 L1 — 섹터 — 목록 · 랭킹 · 상세 · 구성 주식 · 관련 ETF.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 문서의 operationId 다. 요청 파라미터는 문서 이름 그대로
 * 받고, 응답은 {@link TossSectorApiDto} 의 원본 레코드로 돌려준다(가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 * 유량 그룹은 문서의 각 API 표기를 그대로 단다 — 틀리면 다른 그룹의 한도를 먹는다.
 *
 * <p>연속조회 API 는 한 쪽과 "다음 표" 를 그대로 돌려준다. 끝까지 모으려면 호출부가
 * {@code ContinuationPager} 로 감싼다.
 */
@Component
@RequiredArgsConstructor
public class TossSectorApi {

    private static final ParameterizedTypeReference<TossEnvelope<TossSectorApiDto.SectorsResponse>> LIST_SECTORS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossSectorApiDto.SectorRankingResponse>> GET_SECTOR_RANKINGS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossSectorApiDto.SectorDetailResponse>> GET_SECTOR =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossSectorApiDto.SectorStocksResponse>> GET_SECTOR_STOCKS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<TossEnvelope<TossSectorApiDto.SectorEtfsResponse>> GET_SECTOR_ETFS =
        new ParameterizedTypeReference<>() {
        };

    private final TossHttpClient client;

    /**
     * 섹터 목록 조회 — {@code GET /api/v1/sectors} · 유량 그룹 {@code SECTOR}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     */
    public TossSectorApiDto.SectorsResponse listSectors(Long userRowId) {
        return client.call(userRowId, TossRateLimitGroup.SECTOR, null,
            BrokerRequest.get("/api/v1/sectors"), LIST_SECTORS);
    }

    /**
     * 섹터 랭킹 조회 — {@code GET /api/v1/sectors/rankings} · 유량 그룹 {@code SECTOR_RANKING}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param type 필수 — 랭킹 종류.
     * @param marketCountry 필수 — 조회 시장
     * @param duration 필수 — 랭킹 산정 기간. 모든 기간은 거래일 기준입니다.
     */
    public TossSectorApiDto.SectorRankingResponse getSectorRankings(Long userRowId, String type, String marketCountry, String duration) {
        return client.call(userRowId, TossRateLimitGroup.SECTOR_RANKING, null,
            BrokerRequest.get("/api/v1/sectors/rankings")
                .query("type", type)
                .query("marketCountry", marketCountry)
                .query("duration", duration), GET_SECTOR_RANKINGS);
    }

    /**
     * 섹터 상세 조회 — {@code GET /api/v1/sectors/{sectorId}} · 유량 그룹 {@code SECTOR}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param sectorId 필수 — 섹터 식별자. `GET /api/v1/sectors` 응답의 `sectorId` 값을 사용합니다.
     * @param marketCountry 필수 — 등락률(`performance`)의 기준 시장
     */
    public TossSectorApiDto.SectorDetailResponse getSector(Long userRowId, String sectorId, String marketCountry) {
        return client.call(userRowId, TossRateLimitGroup.SECTOR, null,
            BrokerRequest.get("/api/v1/sectors/{sectorId}")
                .pathVar("sectorId", sectorId)
                .query("marketCountry", marketCountry), GET_SECTOR);
    }

    /**
     * 섹터 구성 주식 조회 — {@code GET /api/v1/sectors/{sectorId}/stocks} · 유량 그룹 {@code SECTOR}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param sectorId 필수 — 섹터 식별자. `GET /api/v1/sectors` 응답의 `sectorId` 값을 사용합니다. 하위 섹터의 종목을 포함합니다.
     * @param marketCountry 필수 — 조회 시장
     */
    public TossSectorApiDto.SectorStocksResponse getSectorStocks(Long userRowId, String sectorId, String marketCountry) {
        return client.call(userRowId, TossRateLimitGroup.SECTOR, null,
            BrokerRequest.get("/api/v1/sectors/{sectorId}/stocks")
                .pathVar("sectorId", sectorId)
                .query("marketCountry", marketCountry), GET_SECTOR_STOCKS);
    }

    /**
     * 섹터 관련 ETF 조회 — {@code GET /api/v1/sectors/{sectorId}/etfs} · 유량 그룹 {@code SECTOR}.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param sectorId 필수 — 섹터 식별자. `GET /api/v1/sectors` 응답의 `sectorId` 값을 사용합니다. 하위 섹터는 포함하지 않습니다.
     * @param marketCountry 필수 — 조회 시장 (KR = 국내 상장 ETF, US = 미국 상장 ETF)
     */
    public TossSectorApiDto.SectorEtfsResponse getSectorEtfs(Long userRowId, String sectorId, String marketCountry) {
        return client.call(userRowId, TossRateLimitGroup.SECTOR, null,
            BrokerRequest.get("/api/v1/sectors/{sectorId}/etfs")
                .pathVar("sectorId", sectorId)
                .query("marketCountry", marketCountry), GET_SECTOR_ETFS);
    }
}
