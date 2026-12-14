package io.groo.damda.namu.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 나무증권 계좌·잔고 응답 DTO.
 *
 * <p>금액은 <b>문자열</b>로 내린다 — 정밀도와 자릿수를 지키려는 것이고 double 로 바꾸면 그 의도가 무너진다.
 * 원본(L1)은 {@code BigDecimal} 이고 {@code toPlainString} 으로 옮긴다.
 *
 * <p>나무 원본 응답(잔고 · 계좌목록)은 L1 원본 DTO({@code namu.api.dto})로 받고, 서비스가 여기 모양으로 옮긴다.
 */
public final class NamuAccountDto {

    private NamuAccountDto() {
    }

    /**
     * 계좌 1건 — {@code GET /api/v1/namu/accounts} 의 한 줄. 나무 계좌목록({@code POST /n2/acctinfo} 의
     * {@code acct_no} · {@code acct_type})을 서비스가 옮겨 담는다. 나가는 이름은 front · app 이 읽는
     * {@code accountNo} · {@code accountType} 이다.
     *
     * <p>{@code usable} 은 <b>나무가 주는 값이 아니라 우리가 채우는 값</b>이다. 계좌구분이
     * 그 계좌를 쓸 수 있는 도메인을 정하므로(운영 01·02 / 모의투자 03), 목록만 보고는 어느 것을
     * 골라야 하는지 알 수 없다. 화면이 고를 수 있게 서버가 미리 표시한다 — 목록 자체는 거르지
     * 않는다(사용자가 자기 계좌를 다 보는 건 맞다).
     */
    @Schema(name = "NamuAccount")
    public record Account(
        String accountNo,
        String accountType,
        @Schema(description = "현재 연동 환경에서 잔고 조회에 쓸 수 있는 계좌인지. 나무 응답이 아니라 서버가 채운다")
        Boolean usable
    ) {

        /** 계좌번호 · 구분으로 만든다({@code usable} 미정 — 서비스가 환경을 보고 채운다). */
        public static Account of(String accountNo, String accountType) {
            return new Account(accountNo, accountType, null);
        }

        /** 나가는 응답에서는 서비스가 항상 채우므로 null 이 새지 않는다. */
        public Account withUsable(boolean usable) {
            return new Account(accountNo, accountType, usable);
        }
    }

    /**
     * 증권사 무관 보유 목록 — 화면이 국내·해외를 같은 모양으로 그린다.
     *
     * <p>나무는 국내와 해외가 <b>엔드포인트도 필드명도 다르다.</b> 그 차이를 서비스가 흡수해
     * 여기까지만 오면 한 가지 모양이다.
     */
    public record Holdings(
        String accountNo,
        String currency,
        String totalEvalAmount,
        String totalProfitLoss,
        String profitRate,
        List<HoldingItem> items,
        @Schema(description = "예수금 — 국내(KRW) 잔고 요약의 dca. 해외 잔고에는 이 칸이 없어 null")
        String deposit,
        @Schema(description = "주문 가능 금액 — 국내(KRW) 잔고 요약의 orr_pbl_amt4(100%). 해외는 null")
        String orderableAmount
    ) {
        public static Holdings empty(String accountNo, String currency) {
            return new Holdings(accountNo, currency, "0", "0", "0", List.of(), null, null);
        }
    }

    /** 보유 종목 1건. */
    public record HoldingItem(
        String symbol,
        String name,
        String quantity,
        String avgPrice,
        String currentPrice,
        String evalAmount,
        String profitLoss,
        @Schema(description = "매도 가능 수량 — 해외(미국)만. 국내 잔고에는 이 칸이 없어 null")
        String sellableQuantity
    ) {
    }
}
