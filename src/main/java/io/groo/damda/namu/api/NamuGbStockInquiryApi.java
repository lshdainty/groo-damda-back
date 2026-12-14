package io.groo.damda.namu.api;

import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;


/**
 * 나무증권 L1 — 해외주식 조회 — 가능금액 · 주문체결 · 잔고 · 예약주문 · 일별거래 · 기간손익 · 증거금.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 경로의 마지막 마디다. 요청은 문서 필드 이름 그대로인
 * {@link NamuGbStockInquiryApiDto} 의 {@code *Request}({@code Input_0})로 받고, 응답은 같은 곳의 {@code *Response} 원본 봉투로 돌려준다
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
public class NamuGbStockInquiryApi {

    private final NamuHttpClient client;

    /**
     * 해외주식 매수가능금액·수량 / 매도가능수량 조회 — {@code POST /gbstock/inquiry/v1/buyableAmount} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.BuyableAmountResponse> buyableAmount(
            Long userRowId,
            NamuGbStockInquiryApiDto.BuyableAmountRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/buyableAmount", input,
            NamuGbStockInquiryApiDto.BuyableAmountResponse.class, continuation);
    }

    /**
     * 해외주식 주문체결내역 — {@code POST /gbstock/inquiry/v1/unexecuted} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.UnexecutedResponse> unexecuted(
            Long userRowId,
            NamuGbStockInquiryApiDto.UnexecutedRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/unexecuted", input,
            NamuGbStockInquiryApiDto.UnexecutedResponse.class, continuation);
    }

    /**
     * 해외주식 잔고 — {@code POST /gbstock/inquiry/v1/balance} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.BalanceResponse> balance(
            Long userRowId,
            NamuGbStockInquiryApiDto.BalanceRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/balance", input,
            NamuGbStockInquiryApiDto.BalanceResponse.class, continuation);
    }

    /**
     * 해외주식 예약주문조회 — {@code POST /gbstock/inquiry/v1/reservedInquiry} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.ReservedInquiryResponse> reservedInquiry(
            Long userRowId,
            NamuGbStockInquiryApiDto.ReservedInquiryRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/reservedInquiry", input,
            NamuGbStockInquiryApiDto.ReservedInquiryResponse.class, continuation);
    }

    /**
     * 해외주식 STOP예약주문조회 — {@code POST /gbstock/inquiry/v1/stopReservedInquiry} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.StopReservedInquiryResponse> stopReservedInquiry(
            Long userRowId,
            NamuGbStockInquiryApiDto.StopReservedInquiryRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/stopReservedInquiry", input,
            NamuGbStockInquiryApiDto.StopReservedInquiryResponse.class, continuation);
    }

    /**
     * 해외주식 일별거래내역 — {@code POST /gbstock/inquiry/v1/dailyTransaction} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.DailyTransactionResponse> dailyTransaction(
            Long userRowId,
            NamuGbStockInquiryApiDto.DailyTransactionRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/dailyTransaction", input,
            NamuGbStockInquiryApiDto.DailyTransactionResponse.class, continuation);
    }

    /**
     * 해외주식 기간손익 — {@code POST /gbstock/inquiry/v1/periodPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.PeriodPnlResponse> periodPnl(
            Long userRowId,
            NamuGbStockInquiryApiDto.PeriodPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/periodPnl", input,
            NamuGbStockInquiryApiDto.PeriodPnlResponse.class, continuation);
    }

    /**
     * 해외주식 기간손익 상세 — {@code POST /gbstock/inquiry/v1/periodPnlDetail} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.PeriodPnlDetailResponse> periodPnlDetail(
            Long userRowId,
            NamuGbStockInquiryApiDto.PeriodPnlDetailRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/periodPnlDetail", input,
            NamuGbStockInquiryApiDto.PeriodPnlDetailResponse.class, continuation);
    }

    /**
     * 해외증거금 통화별조회 — {@code POST /gbstock/inquiry/v1/margin} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuGbStockInquiryApiDto.MarginResponse> margin(
            Long userRowId,
            NamuGbStockInquiryApiDto.MarginRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/gbstock/inquiry/v1/margin", input,
            NamuGbStockInquiryApiDto.MarginResponse.class, continuation);
    }
}
