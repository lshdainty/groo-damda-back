package io.groo.damda.namu.api;

import io.groo.damda.namu.api.dto.NamuCommonApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 나무증권 L1 — 공통 — 계좌 목록 · 계좌 거래내역(종합 · 입출금) · 국내/해외주식 통합 손익.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 경로의 마지막 마디다. 요청은 문서 필드 이름 그대로인
 * {@link NamuCommonApiDto} 의 {@code *Request}({@code Input_0})로 받고, 응답은 같은 곳의 {@code *Response} 원본 봉투로 돌려준다
 * (가공 없음). 화면에 맞춘 변환은 위층(L2 · L3) 몫이다.
 *
 * <p>유량은 그룹이 없다 — 나무 한도는 AppKey(= 담다 사용자 한 명) 기준 <b>전 API 합산</b>이라
 * {@link NamuHttpClient} 의 조절기 하나를 모두 같이 지난다.
 *
 * <p>연속조회 API 는 한 쪽과 응답 헤더의 표({@code cts} · {@code cts_flag})를 {@link NamuHttpClient.NamuPage} 로 그대로
 * 돌려준다. 끝까지 모으려면 호출부가 {@code ContinuationPager} 로 감싼다(응답코드로만 끝을 알리는 API 판정도 거기 있다).
 */
@Component
@RequiredArgsConstructor
public class NamuCommonApi {

    /** 입력 칸이 없는 조회 — 봉투({@code {"Input_0": {}}})는 그대로 지킨다. 서버가 {@code Input_0} 을 요구한다. */
    private static final Map<String, Object> NO_INPUT = Map.of();

    private final NamuHttpClient client;

    /**
     * 계좌 목록 조회 — {@code POST /n2/acctinfo} · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     */
    public NamuCommonApiDto.AcctInfoResponse acctInfo(Long userRowId) {
        return client.call(userRowId, "/n2/acctinfo", NO_INPUT,
            NamuCommonApiDto.AcctInfoResponse.class);
    }

    /**
     * 종합거래내역 — {@code POST /common/inquiry/v1/totalTransaction} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuCommonApiDto.TotalTransactionResponse> totalTransaction(
            Long userRowId,
            NamuCommonApiDto.TotalTransactionRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/common/inquiry/v1/totalTransaction", input,
            NamuCommonApiDto.TotalTransactionResponse.class, continuation);
    }

    /**
     * 입출금내역 — {@code POST /common/inquiry/v1/depositWithdrawal} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuCommonApiDto.DepositWithdrawalResponse> depositWithdrawal(
            Long userRowId,
            NamuCommonApiDto.DepositWithdrawalRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/common/inquiry/v1/depositWithdrawal", input,
            NamuCommonApiDto.DepositWithdrawalResponse.class, continuation);
    }

    /**
     * 종목별실현손익현황조회 — {@code POST /common/inquiry/v1/tradingPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuCommonApiDto.TradingPnlResponse> tradingPnl(
            Long userRowId,
            NamuCommonApiDto.TradingPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/common/inquiry/v1/tradingPnl", input,
            NamuCommonApiDto.TradingPnlResponse.class, continuation);
    }

    /**
     * 종목별실현손익일별매매내역조회 — {@code POST /common/inquiry/v1/dailyTradingPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuCommonApiDto.DailyTradingPnlResponse> dailyTradingPnl(
            Long userRowId,
            NamuCommonApiDto.DailyTradingPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/common/inquiry/v1/dailyTradingPnl", input,
            NamuCommonApiDto.DailyTradingPnlResponse.class, continuation);
    }

    /**
     * 기간손익 — {@code POST /common/inquiry/v1/periodPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuCommonApiDto.PeriodPnlResponse> periodPnl(
            Long userRowId,
            NamuCommonApiDto.PeriodPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/common/inquiry/v1/periodPnl", input,
            NamuCommonApiDto.PeriodPnlResponse.class, continuation);
    }

    /**
     * 기간손익 상세 — {@code POST /common/inquiry/v1/periodPnlDetail} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuCommonApiDto.PeriodPnlDetailResponse> periodPnlDetail(
            Long userRowId,
            NamuCommonApiDto.PeriodPnlDetailRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/common/inquiry/v1/periodPnlDetail", input,
            NamuCommonApiDto.PeriodPnlDetailResponse.class, continuation);
    }
}
