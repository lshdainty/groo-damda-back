package io.groo.damda.namu.service;

import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockInquiryApiDto;
import io.groo.damda.securities.service.dto.SecuritiesOrder;
import io.groo.damda.securities.type.SecuritiesOrderSide;
import io.groo.damda.securities.type.SecuritiesOrderStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 나무 주문 조회 한 줄 → 공통 주문.
 *
 * <h2>상태는 수량으로 가른다</h2>
 * 국내 {@code dailyOrderExecution} 에는 상태 칸이 없고, 해외 {@code unexecuted} 의 상태 코드는 전송 · 접수 · 거부 · 확인뿐이라
 * 체결 여부를 말하지 않는다. 그래서 <b>거부 → 미체결 수량 → 취소 수량 → 체결 수량</b> 순으로 가른다:
 * 거부 사유가 있거나 해외 상태 코드가 2(거부)면 REJECTED, 미체결이 남았으면 체결이 있느냐에 따라 PARTIAL_FILLED · PENDING,
 * 미체결이 없고 취소가 있으면 CANCELED, 체결만 있으면 FILLED, 어느 것도 아니면 OTHER.
 *
 * <p>방향은 국내 매매구분명({@code 현금매수} …)의 낱말, 해외 매매구분 코드(1 매도 · 2 매수)로 가른다. 모르면 null.
 */
final class NamuOrders {

    private NamuOrders() {
    }

    static SecuritiesOrder domestic(NamuKrStockInquiryApiDto.DailyOrderExecutionOutput0 r, LocalDate day, String date) {
        boolean rejected = NamuMarketCodes.blankToNull(r.orr_rjt_rsn_cd_nm()) != null;
        return new SecuritiesOrder(NamuOrderId.of(true, day, r.itg_orr_no()), date,
            NamuMarketCodes.blankToNull(r.iem_cd()), NamuMarketCodes.blankToNull(r.iem_nm()), "KRW",
            domesticSide(r.sby_dit_cd_nm()), NamuMarketCodes.blankToNull(r.nmn_pr_tp_cd_nm()),
            status(rejected, r.ny_cns_qty(), r.can_qty(), r.tot_cns_qty()), null,
            NamuMarketCodes.text(r.orr_qty()), NamuMarketCodes.nonZero(r.orr_pr()),
            NamuMarketCodes.text(r.tot_cns_qty()), NamuMarketCodes.nonZero(r.cns_avg_uit_pr()),
            NamuMarketCodes.text(r.cns_amt()), null, null, null, null);
    }

    static SecuritiesOrder overseas(NamuGbStockInquiryApiDto.UnexecutedOutput0 r, LocalDate day) {
        boolean rejected = "2".equals(NamuMarketCodes.blankToNull(r.oss_ato_orr_sts_cd()));
        return new SecuritiesOrder(NamuOrderId.of(false, day, r.orr_no()), day.toString(),
            NamuMarketCodes.blankToNull(r.iem_cd()), NamuMarketCodes.blankToNull(r.iem_nm()), "USD",
            overseasSide(r.oss_sby_dit_cd()), NamuMarketCodes.blankToNull(r.ahi_nmn_pr_tp_cd_nm()),
            status(rejected, r.ny_cns_orr_qty(), r.can_qty(), r.cns_qty()), NamuMarketCodes.blankToNull(r.orr_sts_nm()),
            NamuMarketCodes.text(r.orr_qty()), NamuMarketCodes.nonZero(r.fc_orr_uit_pr()),
            NamuMarketCodes.text(r.cns_qty()), NamuMarketCodes.nonZero(r.cns_pr()), null, null, null, null, null);
    }

    static SecuritiesOrderStatus status(boolean rejected, BigDecimal unfilled, BigDecimal canceled, BigDecimal filled) {
        if (rejected) {
            return SecuritiesOrderStatus.REJECTED;
        }
        if (positive(unfilled)) {
            return positive(filled) ? SecuritiesOrderStatus.PARTIAL_FILLED : SecuritiesOrderStatus.PENDING;
        }
        if (positive(canceled)) {
            return SecuritiesOrderStatus.CANCELED;
        }
        return positive(filled) ? SecuritiesOrderStatus.FILLED : SecuritiesOrderStatus.OTHER;
    }

    private static boolean positive(BigDecimal v) {
        return v != null && v.signum() > 0;
    }

    private static SecuritiesOrderSide domesticSide(String name) {
        String n = NamuMarketCodes.blankToNull(name);
        if (n == null) {
            return null;
        }
        boolean buy = n.contains("매수");
        boolean sell = n.contains("매도");
        return buy == sell ? null : buy ? SecuritiesOrderSide.BUY : SecuritiesOrderSide.SELL;
    }

    private static SecuritiesOrderSide overseasSide(String code) {
        String c = NamuMarketCodes.blankToNull(code);
        if ("1".equals(c)) {
            return SecuritiesOrderSide.SELL;
        }
        return "2".equals(c) ? SecuritiesOrderSide.BUY : null;
    }
}
