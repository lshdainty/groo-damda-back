package io.groo.damda.namu.service;

import io.groo.damda.namu.dto.NamuQuoteDto;

import java.util.List;

/**
 * 나무증권 전용 시세 조회 — ETF 구성 · 시간외 단일가 · 증거금(읽기 전용).
 *
 * <p>상세 시세 · 체결 · 투자자별은 증권사 무관 개념이라 나무 게이트웨이({@link NamuSecuritiesGateway})로 옮겼고 화면은
 * {@code SecuritiesMarketService} 로 부른다(공통 캐시를 지난다).
 *
 * <p>모든 호출은 <b>그 사람 본인 키로 그 사람 것만</b> 부른다. 캐시도 키에 사용자를 넣는다.
 */
public interface NamuMarketQueryService {

    /** ETF 구성 종목 — 비중 큰 순. 캐시 없음. */
    List<NamuQuoteDto.EtfComponent> getEtfComponents(Long userRowId, String symbol);

    /** 국내 시간외 단일가. 사용자 × 종목 20초 캐시. */
    NamuQuoteDto.AfterHours getKrAfterHours(Long userRowId, String symbol);

    /** 해외 증거금의 USD 행. 화면 줄 이름은 "예수금 · 달러". */
    NamuQuoteDto.Margin getMargin(Long userRowId);
}
