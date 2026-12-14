package io.groo.damda.namu.service;

import io.groo.damda.namu.dto.NamuAccountDto;
import io.groo.damda.namu.dto.NamuQuoteDto;
import io.groo.damda.securities.service.dto.CandlePage;
import io.groo.damda.securities.service.dto.CandleQuery;
import io.groo.damda.securities.service.dto.InstrumentRef;
import io.groo.damda.securities.service.dto.PriceQuote;

import java.math.BigDecimal;
import java.util.List;

/**
 * 나무증권 Open API 조회 서비스 (읽기 전용 프록시).
 *
 * <p>주문·정정·취소는 범위에서 제외한다 — 나무는 실제 체결이 나가는 운영 도메인 하나뿐이라
 * 잘못 부르면 되돌릴 수 없다.
 *
 * <p><b>토스와 엔드포인트 집합이 일부만 겹친다.</b> 나무엔 랭킹·시장지표가 없고, 채권·금현물은 나무에만
 * 있다. 호가 · 체결 · 투자자별(국내) · 경고 · 기본 정보 · 장 상태는 두 증권사 모두 주고, 증권 화면은
 * 공통 구역 + 증권사별 구역으로 그린다. 조회는 합치지 않고 증권사별 경로로 둔다
 * ({@code /api/v1/toss/**} · {@code /api/v1/namu/**} — 그 탭의 증권사 키로 부른다).
 * 가계부 자산이 쓰는 현재가만 {@code SecuritiesPriceProvider} 뒤로 공통화했다.
 */
public interface NamuQueryService {

    /**
     * 국내주식 현재가. 종목코드 6자리.
     *
     * @param marketCode 거래소 구분 {@code KRX}(기본) · {@code NXT} · {@code UNT}.
     *                   종목이 NXT 거래 대상인지는 {@code stock_master.nxt_tradable} 이 안다
     */
    PriceQuote getKrPrice(Long userRowId, String symbol, String marketCode);

    /** 해외주식 현재가. 티커. */
    PriceQuote getGbPrice(Long userRowId, String symbol);

    /**
     * 국내·해외를 섞어 다건 조회. 못 구한 종목은 결과에서 빠진다.
     *
     * <p>유량 제한 · 일시 실패로 새로 못 받은 종목은 <b>마지막 성공 값</b>이 {@code app.namu.quote-stale-max-seconds}
     * 안이면 그 값으로 채운다(화면용). 지난 값이 안 되는 자리는 {@link #getFreshPrices} 를 쓴다.
     */
    List<PriceQuote> getPrices(Long userRowId, List<InstrumentRef> instruments);

    /** {@link #getPrices} 와 같은 규칙이되 지난 값을 쓰지 않는다 — 신선 캐시와 새로 받은 값만(종가 스냅샷용). */
    List<PriceQuote> getFreshPrices(Long userRowId, List<InstrumentRef> instruments);

    /**
     * {@link #getPrices} 와 같은 규칙의 다건 조회 + 종목마다 장 상태({@code marketState}) —
     * {@code GET /api/v1/namu/prices}(나무 탭의 관심 시세 · 시장 띠).
     */
    List<NamuQuoteDto.ListQuote> getListQuotes(Long userRowId, List<InstrumentRef> instruments);

    // === 캔들(기간별시세) ===

    /**
     * 캔들 한 페이지. 시간 오름차순.
     *
     * <p>국내({@code /krstock/quote/v1/period})와 해외({@code /gbstock/quote/v1/period})는
     * 엔드포인트도, 파라미터 이름도, <b>같은 주기를 가리키는 숫자도</b> 다르다. 어느 쪽으로
     * 갈지는 {@code stock_master} 의 국가코드가 정한다 — 시세({@link #getPrices})와 같은 규칙이다.
     *
     * <p><b>종목당 1콜이다.</b> 나무엔 다건 캔들 API 가 없고 429 한도가 있어, 구현이 짧은
     * 메모리 캐시를 둔다(기간 탭을 빠르게 눌러도 상류로는 한 번만 나간다).
     *
     * @throws io.groo.core.exception.InvalidValueException 종목 마스터에 없는 심볼일 때
     *         ({@code SECURITIES_SYMBOL_INVALID}). 시세는 조용히 건너뛰지만 여기는 <b>한 종목을
     *         보러 온 자리</b>라 빈 차트로 얼버무리지 않는다
     */
    CandlePage getCandles(Long userRowId, CandleQuery query);

    // === 계좌·잔고 ===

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

    /**
     * 원화 환산 환율. <b>USD 만 지원한다</b>(나무 해외 연동이 미국 고정).
     *
     * <p><b>나무는 환율 전용 조회가 없다.</b> 지수·환율 통합 API 는 있지만 {@code iem_cd} 에
     * 넣을 환율 코드가 공개 문서 어디에도 없다. 대신 <b>네 군데에 환율이 딸려 온다</b> — 아래 둘이 우리가 쓰는 경로고, 나머지 둘(해외 증거금 · 국내 기간별 시세 머리)은 쓰지 않는다.
     *
     * <ol>
     *   <li>해외 잔고의 당일매매기준환율({@code tdt_sby_bse_xcg_rt}) — 계좌 평가에 실제
     *       적용된 값이라 화면과 일치한다. 단 <b>계좌 + 보유 종목</b>이 있어야 한다</li>
     *   <li>해외 현재가의 {@code currency_prc} — 종목코드 하나만 있으면 되므로
     *       <b>계좌가 없어도</b> 얻는다</li>
     * </ol>
     *
     * <p>1번을 먼저 쓰고 없으면 2번으로 넘어간다. 둘 다 실패해야 null 이고, 그때 호출부는
     * 외화 평가를 접는다.
     *
     * <p><b>예전 주석은 잔고가 "문서화된 유일한 경로" 라고 했는데 틀렸다</b> — 그래서 해외
     * 계좌가 없는 사용자가 환율을 영영 못 구했다. 근거는 구현부 주석 참고.
     *
     * <p>나머지 둘 — 해외 증거금({@code sby_bse_xcg_rt})과 국내 기간별 시세 머리({@code exchange_prpr}) —
     * 은 <b>경로를 바꾸지 않는다.</b> 증거금은 계좌가 필요한데 현재가 경로가 이미 계좌 없이 덮고,
     * 기간별 시세 머리는 호출이 무겁다. 그래서 대체 경로로 쓰지 않는다.
     *
     * <p><b>싸지 않다.</b> 한 번 부르면 계좌목록 + 잔고(+ 폴백 시 현재가)로 <b>최대 3콜</b>이
     * 100ms 안에 몰려 나가고, 나무엔 유량 제한(429)이 있다. 그래서 구현이 결과를 캐시하고
     * (성공 10분 · 실패 1분 · 429 뒤 5분) 429 를 맞으면 폴백을 타지 않는다. 그래도
     * <b>반복 호출은 호출부가 줄이는 게 맞다</b> — 통화별로 한 번만 물어라.
     */
    BigDecimal getFxRate(Long userRowId, String currency);
}
