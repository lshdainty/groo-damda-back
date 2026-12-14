package io.groo.damda.namu.api;

import io.groo.damda.namu.api.dto.NamuKrStockInquiryApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;


/**
 * 나무증권 L1 — 국내주식 조회 — 주문체결 · 잔고 · 가능수량 · 예약주문 · 손익 · 자산 · 증거금 · 권리.
 *
 * <p><b>문서와 1:1</b>: 메서드 하나가 API 하나이고 이름은 경로의 마지막 마디다. 요청은 문서 필드 이름 그대로인
 * {@link NamuKrStockInquiryApiDto} 의 {@code *Request}({@code Input_0})로 받고, 응답은 같은 곳의 {@code *Response} 원본 봉투로 돌려준다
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
public class NamuKrStockInquiryApi {

    private final NamuHttpClient client;

    /**
     * 주식일별주문체결조회 — {@code POST /krstock/inquiry/v1/dailyOrderExecution} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.DailyOrderExecutionResponse> dailyOrderExecution(
            Long userRowId,
            NamuKrStockInquiryApiDto.DailyOrderExecutionRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/dailyOrderExecution", input,
            NamuKrStockInquiryApiDto.DailyOrderExecutionResponse.class, continuation);
    }

    /**
     * 주식잔고조회 — {@code POST /krstock/inquiry/v1/balance} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.BalanceResponse> balance(
            Long userRowId,
            NamuKrStockInquiryApiDto.BalanceRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/balance", input,
            NamuKrStockInquiryApiDto.BalanceResponse.class, continuation);
    }

    /**
     * 매수가능수량조회 — {@code POST /krstock/inquiry/v1/buyableQuantity} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.BuyableQuantityResponse> buyableQuantity(
            Long userRowId,
            NamuKrStockInquiryApiDto.BuyableQuantityRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/buyableQuantity", input,
            NamuKrStockInquiryApiDto.BuyableQuantityResponse.class, continuation);
    }

    /**
     * 매도가능수량조회 — {@code POST /krstock/inquiry/v1/sellableQuantity} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.SellableQuantityResponse> sellableQuantity(
            Long userRowId,
            NamuKrStockInquiryApiDto.SellableQuantityRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/sellableQuantity", input,
            NamuKrStockInquiryApiDto.SellableQuantityResponse.class, continuation);
    }

    /**
     * 대주가능종목수량조회 — {@code POST /krstock/inquiry/v1/shortSellableQuantity} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.ShortSellableQuantityResponse> shortSellableQuantity(
            Long userRowId,
            NamuKrStockInquiryApiDto.ShortSellableQuantityRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/shortSellableQuantity", input,
            NamuKrStockInquiryApiDto.ShortSellableQuantityResponse.class, continuation);
    }

    /**
     * 주식예약주문조회 — {@code POST /krstock/inquiry/v1/reservedInquiry} · 연속조회(응답 헤더 {@code cts}) · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.ReservedInquiryResponse> reservedInquiry(
            Long userRowId,
            NamuKrStockInquiryApiDto.ReservedInquiryRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/reservedInquiry", input,
            NamuKrStockInquiryApiDto.ReservedInquiryResponse.class, continuation);
    }

    /**
     * 주식잔고조회_실현손익 — {@code POST /krstock/inquiry/v1/realizedPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.RealizedPnlResponse> realizedPnl(
            Long userRowId,
            NamuKrStockInquiryApiDto.RealizedPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/realizedPnl", input,
            NamuKrStockInquiryApiDto.RealizedPnlResponse.class, continuation);
    }

    /**
     * 투자계좌자산현황조회 — {@code POST /krstock/inquiry/v1/assetStatus} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.AssetStatusResponse> assetStatus(
            Long userRowId,
            NamuKrStockInquiryApiDto.AssetStatusRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/assetStatus", input,
            NamuKrStockInquiryApiDto.AssetStatusResponse.class, continuation);
    }

    /**
     * 실현손익일별합산조회 — {@code POST /krstock/inquiry/v1/dailyPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.DailyPnlResponse> dailyPnl(
            Long userRowId,
            NamuKrStockInquiryApiDto.DailyPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/dailyPnl", input,
            NamuKrStockInquiryApiDto.DailyPnlResponse.class, continuation);
    }

    /**
     * 종목별실현손익현황조회 — {@code POST /krstock/inquiry/v1/tradingPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.TradingPnlResponse> tradingPnl(
            Long userRowId,
            NamuKrStockInquiryApiDto.TradingPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/tradingPnl", input,
            NamuKrStockInquiryApiDto.TradingPnlResponse.class, continuation);
    }

    /**
     * 종목별실현손익일별매매내역조회 — {@code POST /krstock/inquiry/v1/dailyTradingPnl} · 연속조회(응답 헤더 {@code cts}).
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.DailyTradingPnlResponse> dailyTradingPnl(
            Long userRowId,
            NamuKrStockInquiryApiDto.DailyTradingPnlRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/dailyTradingPnl", input,
            NamuKrStockInquiryApiDto.DailyTradingPnlResponse.class, continuation);
    }

    /**
     * 주식통합증거금 현황 — {@code POST /krstock/inquiry/v1/integratedMargin} · 연속조회(응답 헤더 {@code cts}) · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.IntegratedMarginResponse> integratedMargin(
            Long userRowId,
            NamuKrStockInquiryApiDto.IntegratedMarginRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/integratedMargin", input,
            NamuKrStockInquiryApiDto.IntegratedMarginResponse.class, continuation);
    }

    /**
     * 기간별계좌권리현황조회보유 — {@code POST /krstock/inquiry/v1/rightsHeld} · 연속조회(응답 헤더 {@code cts}) · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.RightsHeldResponse> rightsHeld(
            Long userRowId,
            NamuKrStockInquiryApiDto.RightsHeldRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/rightsHeld", input,
            NamuKrStockInquiryApiDto.RightsHeldResponse.class, continuation);
    }

    /**
     * 기간별계좌권리현황조회예정 — {@code POST /krstock/inquiry/v1/rightsScheduled} · 연속조회(응답 헤더 {@code cts}) · <b>모의투자 미제공</b>.
     *
     * @param userRowId 담다 사용자(본인 키로 부른다)
     * @param input     {@code Input_0}(문서 필드 이름 그대로)
     * @param continuation 직전 쪽의 연속조회 표({@code cts} · {@code cts_flag}). 첫 쪽은 null
     */
    public NamuHttpClient.NamuPage<NamuKrStockInquiryApiDto.RightsScheduledResponse> rightsScheduled(
            Long userRowId,
            NamuKrStockInquiryApiDto.RightsScheduledRequest input,
            NamuHttpClient.Continuation continuation) {
        return client.callPage(userRowId, "/krstock/inquiry/v1/rightsScheduled", input,
            NamuKrStockInquiryApiDto.RightsScheduledResponse.class, continuation);
    }
}
