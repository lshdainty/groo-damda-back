package io.groo.damda.namu.service;

import io.groo.damda.namu.dto.NamuAccountDto;

import java.util.List;

/**
 * 나무증권 계좌 · 잔고 조회 (읽기 전용 프록시).
 *
 * <p>주문 · 정정 · 취소는 범위에서 제외한다 — 나무는 실제 체결이 나가는 운영 도메인 하나뿐이라 잘못 부르면 되돌릴 수
 * 없다.
 *
 * <p>시세 · 캔들 · 환율은 여기 없다 — 증권사 무관 게이트웨이({@link NamuSecuritiesGateway})로 옮겼고 화면은
 * {@code SecuritiesMarketService} 로 부른다(공통 캐시를 지난다). 계좌 계열의 공통 모양({@code /securities/accounts ·
 * /holdings})은 4b 에서 게이트웨이가 낸다 — 여기는 옛 {@code /namu/accounts · /namu/holdings} 의 통화별 모양과 계좌 고르기
 * ({@link #resolveAccountNo})를 맡는다. 옛 보유 모양(통화 하나 · 예수금 · 주문 가능 칸)은 공통 DTO(두 통화를 합친 것)로
 * 다시 만들 수 없어 남긴다.
 */
public interface NamuQueryService {

    /** 본인 계좌 목록. 잔고 조회의 {@code act_no} 를 여기서 얻는다. */
    List<NamuAccountDto.Account> getAccounts(Long userRowId);

    /**
     * 조회에 쓸 계좌번호를 정한다 — 지정하지 않으면 현재 환경에서 쓸 수 있는 첫 계좌.
     *
     * @return 계좌번호. 계좌가 한 건도 없으면 null(연동은 됐는데 계좌가 없는 상태는 오류가 아니다)
     */
    String resolveAccountNo(Long userRowId, String requested);

    /**
     * 보유 종목. 국내와 해외는 엔드포인트도 필드명도 달라 서비스가 한 모양으로 옮긴다.
     *
     * @param accountNo 계좌번호. null 이면 첫 계좌를 쓴다
     * @param currency  통화. {@code KRW} 면 국내, 그 밖(USD·CNY·HKD·JPY)이면 해외 해당 통화
     */
    NamuAccountDto.Holdings getHoldings(Long userRowId, String accountNo, String currency);
}
