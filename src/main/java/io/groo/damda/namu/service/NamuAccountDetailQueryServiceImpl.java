package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.api.NamuGbStockInquiryApi;
import io.groo.damda.namu.api.NamuKrStockInquiryApi;
import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockInquiryApiDto;
import io.groo.damda.namu.client.NamuHttpClient;
import io.groo.damda.namu.client.dto.NamuResponse;
import io.groo.damda.namu.dto.NamuAccountDetailDto;
import io.groo.damda.securities.client.http.ContinuationPager;
import io.groo.damda.securities.config.NamuProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * {@link NamuAccountDetailQueryService} 구현. 응답 칸은 모두 null 허용이고 숫자는 문자열이다.
 *
 * <p><b>실현손익은 국내 {@code /krstock/inquiry/v1/tradingPnl} · 미국 {@code /gbstock/inquiry/v1/periodPnl} 로 부른다.</b>
 * 나무가 권장하는 통합 API({@code /common/inquiry/v1/tradingPnl} · {@code periodPnl})로 옮겼다가(#468) dev 실계좌에서
 * 값이 바뀌어 되돌렸다 — 문서는 같은 뜻처럼 적었지만 실제 응답은 이랬다.
 * <ul>
 *   <li>미국 합계: 통합 API {@code fc_rzt_pls_sum} 이 예전 {@code fc_rzt_pls_sum} 과 다른 값이다(2,074,821 → 565,636).
 *       줄 합계(약 2,499,188)와도 맞지 않아 어느 쪽이 무엇을 더한 것인지 문서로는 가릴 수 없다.</li>
 *   <li>미국 줄 순서: 예전은 주문일 오름차순, 통합 API 는 내림차순.</li>
 *   <li>숫자 형식: 통합 API 는 소수 자리를 채워 보낸다({@code 143080} → {@code 143080.000}, {@code 19} → {@code 19.000000}).</li>
 * </ul>
 * 통합 API 는 L1({@code NamuCommonApi})에 그대로 있다 — 다른 자리에서 쓸 수 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NamuAccountDetailQueryServiceImpl implements NamuAccountDetailQueryService {

    public static final String KIND_SCHEDULED = "scheduled";
    public static final String KIND_HELD = "held";

    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final NamuKrStockInquiryApi krInquiryApi;
    private final NamuGbStockInquiryApi gbInquiryApi;
    private final NamuQueryService namuQueryService;
    private final NamuProperties namuProperties;
    private final Clock clock;

    /** 연속조회로 모은 결과. {@code truncated} 는 끝까지 못 읽었다는 뜻(최대 쪽 수 · 중간 유량 제한 · 응답코드 연속조회). */
    private record Collected<S, I>(S summary, List<I> items, boolean truncated) {
    }

    /**
     * 연속조회를 따라가며 줄을 모은다 — 언제 멈출지(헤더 {@code cts_flag} · 같은 표 반복 · 최대 쪽 수
     * {@code app.namu.max-continuation-pages} · 응답코드로만 알리는 연속조회 · 중간 유량 제한)는 L0
     * {@link ContinuationPager} 가 한 곳에서 정한다. 요약은 처음 온 것.
     *
     * @param fetch     표 → 한 쪽(첫 쪽은 표 null)
     * @param summaryOf 봉투 → 요약 블록
     * @param itemsOf   봉투 → 목록 블록
     */
    private <R extends NamuResponse, S, I> Collected<S, I> collect(
            Function<NamuHttpClient.Continuation, NamuHttpClient.NamuPage<R>> fetch,
            Function<R, S> summaryOf, Function<R, List<I>> itemsOf) {
        AtomicReference<S> summary = new AtomicReference<>();
        ContinuationPager.Collected<I> all = ContinuationPager.<I, NamuHttpClient.Continuation>collect(continuation -> {
            NamuHttpClient.NamuPage<R> page = fetch.apply(continuation);
            if (summary.get() == null) {
                summary.set(summaryOf.apply(page.body()));
            }
            return page.toPage(NamuResponse.rows(itemsOf.apply(page.body())));
        }, namuProperties.getMaxContinuationPages());
        return new Collected<>(summary.get(), all.items(), all.truncated());
    }

    @Override
    public NamuAccountDetailDto.AssetStatus getAssetStatus(Long userRowId) {
        String account = namuQueryService.resolveAccountNo(userRowId, null);
        if (account == null) {
            return new NamuAccountDetailDto.AssetStatus(null, null, null, null, null);
        }
        var input = new NamuKrStockInquiryApiDto.AssetStatusRequest(
            account,
            "2",   // eal_aly_cd 시가평가
            "2",   // aet_bse 총자산
            "UNT", // qut_dit_cd 통합시세
            "1");  // aly_qut_cd 정규장
        // 계좌 단위 요약 하나라 첫 쪽만 읽는다(예전과 같다).
        NamuKrStockInquiryApiDto.AssetStatusOutput0 raw = krInquiryApi.assetStatus(userRowId, input, null).body().output0();
        if (raw == null) {
            return new NamuAccountDetailDto.AssetStatus(null, null, null, null, null);
        }
        return new NamuAccountDetailDto.AssetStatus(NamuMarketCodes.text(raw.tot_aet_amt()),
            NamuMarketCodes.text(raw.nas_amt()), NamuMarketCodes.text(raw.dca()), NamuMarketCodes.text(raw.nxt2_dd_dca()),
            NamuMarketCodes.text(raw.drn_pbl_amt()));
    }

    @Override
    public NamuAccountDetailDto.RealizedPnl getRealizedPnl(Long userRowId, LocalDate from, LocalDate to) {
        return getRealizedPnl(userRowId, null, from, to);
    }

    @Override
    public NamuAccountDetailDto.RealizedPnl getRealizedPnl(Long userRowId, String accountNo, LocalDate from,
                                                           LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new InvalidValueException(DeskErrorCode.INVALID_DATE_VALUE);
        }
        String account = namuQueryService.resolveAccountNo(userRowId, accountNo);
        if (account == null) {
            return new NamuAccountDetailDto.RealizedPnl(null, null, null, null, false);
        }

        // 숫자는 상류 문자열을 그대로 내보낸다(앞뒤 공백만 걷는다) — 예전 응답과 형식까지 같아야 한다. 그래서 두 API 의
        // L1 응답은 숫자 칸도 문자열로 받는다(NamuKrStockInquiryApiDto.TradingPnlOutput* · NamuGbStockInquiryApiDto.PeriodPnlOutput*).
        // 줄 순서도 상류 그대로다 — 다시 정렬하지 않는다(미국은 주문일 오름차순으로 온다).
        boolean truncated = false;
        String krTotal = null;
        List<NamuAccountDetailDto.KrPnlItem> krItems = null;
        try {
            var input = new NamuKrStockInquiryApiDto.TradingPnlRequest(account, YMD.format(from), YMD.format(to));
            var res = collect(c -> krInquiryApi.tradingPnl(userRowId, input, c),
                NamuKrStockInquiryApiDto.TradingPnlResponse::output0, NamuKrStockInquiryApiDto.TradingPnlResponse::output1);
            truncated |= res.truncated();
            // 합계는 머리(Output_0)의 손익금액 — 줄을 다시 더하지 않는다.
            krTotal = res.summary() == null ? null : blank(res.summary().pls_amt());
            // 판 것만 — 매도 수량 0 인 줄(산 것만 있는 종목)은 버린다. 국내 줄에는 매도 날짜가 없다(기간 합산).
            krItems = res.items().stream()
                .filter(r -> sold(r.sll_qty()))
                .map(r -> new NamuAccountDetailDto.KrPnlItem(blank(r.iem_cd()), blank(r.iem_nm()),
                    blank(r.sll_qty()), blank(r.pls_amt()), blank(r.pft_rt())))
                .toList();
        } catch (RuntimeException e) {
            log.warn("나무 실현손익(국내) 조회 실패 - 그쪽만 비운다: userRowId={}: {}", userRowId, e.getMessage());
        }

        String usTotal = null;
        List<NamuAccountDetailDto.UsPnlRow> usRows = null;
        try {
            var input = new NamuGbStockInquiryApiDto.PeriodPnlRequest(account,
                "2",                    // iqr_dit 원화기준
                YMD.format(from),       // sta_orr_dt
                YMD.format(to),         // end_orr_dt
                "",                     // iem_cd 전체
                "USD",                  // trd_cur_cd
                "200");                 // fc_sec_trd_nat_cd 미국
            var res = collect(c -> gbInquiryApi.periodPnl(userRowId, input, c),
                NamuGbStockInquiryApiDto.PeriodPnlResponse::output0, NamuGbStockInquiryApiDto.PeriodPnlResponse::output1);
            truncated |= res.truncated();
            // 합계는 머리(Output_0)의 외화실현손익합계 — 예전 화면이 보여 주던 값이다.
            usTotal = res.summary() == null ? null : blank(res.summary().fc_rzt_pls_sum());
            // 기간손익은 날짜(주문일자)별 줄이다 — 종목 이름 칸이 없다(Q3 결정).
            usRows = res.items().stream()
                .filter(r -> sold(r.sll_qty()))
                .map(r -> new NamuAccountDetailDto.UsPnlRow(isoDate(r.orr_dt()), blank(r.sll_qty()),
                    blank(r.fc_rzt_pls()), blank(r.fc_rzt_pft_rt())))
                .toList();
        } catch (RuntimeException e) {
            log.warn("나무 실현손익(미국) 조회 실패 - 그쪽만 비운다: userRowId={}: {}", userRowId, e.getMessage());
        }
        return new NamuAccountDetailDto.RealizedPnl(krTotal, krItems, usTotal, usRows, truncated);
    }

    @Override
    public NamuAccountDetailDto.Rights getRights(Long userRowId, String kind, LocalDate from) {
        boolean held;
        if (KIND_SCHEDULED.equals(kind)) {
            held = false;
        } else if (KIND_HELD.equals(kind)) {
            held = true;
        } else {
            throw new InvalidValueException(DeskErrorCode.INVALID_PARAMETER_VALUE);
        }
        String account = namuQueryService.resolveAccountNo(userRowId, null);
        if (account == null) {
            return new NamuAccountDetailDto.Rights(List.of(), false);
        }
        if (!held) {
            var input = new NamuKrStockInquiryApiDto.RightsScheduledRequest(account);
            var res = collect(c -> krInquiryApi.rightsScheduled(userRowId, input, c),
                r -> (Void) null, NamuKrStockInquiryApiDto.RightsScheduledResponse::output0);
            return new NamuAccountDetailDto.Rights(res.items().stream()
                .map(r -> new NamuAccountDetailDto.Right(blank(r.iem_cd()), blank(r.iem_nm()), blank(r.rit_tp_cd()),
                    blank(r.rit_tp_nm()), isoDate(r.bse_dt()), NamuMarketCodes.text(r.aloc_qty()), null, null))
                .toList(), res.truncated());
        }
        // 지난 것 — 올해 1월 1일부터(화면이 from 을 안 주면). rit_tp_cd "" 는 전체.
        LocalDate start = from != null ? from : LocalDate.now(clock.withZone(SEOUL)).withDayOfYear(1);
        var input = new NamuKrStockInquiryApiDto.RightsHeldRequest(YMD.format(start), account, "");
        var res = collect(c -> krInquiryApi.rightsHeld(userRowId, input, c),
            NamuKrStockInquiryApiDto.RightsHeldResponse::output0, NamuKrStockInquiryApiDto.RightsHeldResponse::output1);
        return new NamuAccountDetailDto.Rights(res.items().stream()
            // 지난 것은 유형 이름이 없다 — 화면이 typeCode 로 이름을 붙인다.
            .map(r -> new NamuAccountDetailDto.Right(blank(r.iem_cd()), blank(r.iem_nm()), blank(r.rit_tp_cd()),
                null, isoDate(r.bse_dt()), NamuMarketCodes.text(r.hld_qty()), NamuMarketCodes.text(r.rit_aloc_amt()),
                isoDate(r.aloc_amt_pym_dt())))
            .toList(), res.truncated());
    }

    private static boolean sold(String qty) {
        BigDecimal v = NamuMarketCodes.decimal(qty);
        return v != null && v.signum() != 0;
    }

    private static String blank(String raw) {
        return raw == null || raw.isBlank() ? null : raw.trim();
    }

    /** {@code yyyyMMdd} → {@code yyyy-MM-dd}. 못 읽으면 null. */
    private static String isoDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim(), YMD).toString();
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }
}
