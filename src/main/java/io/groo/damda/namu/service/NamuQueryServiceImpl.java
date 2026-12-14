package io.groo.damda.namu.service;

import io.groo.core.exception.InvalidValueException;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.damda.namu.api.NamuCommonApi;
import io.groo.damda.namu.api.NamuGbStockInquiryApi;
import io.groo.damda.namu.api.NamuKrStockInquiryApi;
import io.groo.damda.namu.api.dto.NamuGbStockInquiryApiDto;
import io.groo.damda.namu.api.dto.NamuKrStockInquiryApiDto;
import io.groo.damda.namu.client.dto.NamuResponse;
import io.groo.damda.namu.dto.NamuAccountDto;
import io.groo.damda.securities.config.NamuProperties;
import io.groo.damda.securities.service.cache.SecuritiesAccountCache;
import io.groo.damda.securities.service.dto.SecuritiesAccount;
import io.groo.damda.securities.type.NamuEnvironment;
import io.groo.damda.securities.type.SecuritiesBroker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class NamuQueryServiceImpl implements NamuQueryService {

    private static final String KRW = "KRW";

    /**
     * 해외 잔고의 거래국가 — <b>미국 고정</b>이다.
     *
     * <p><b>여기 빈 문자열을 넣으면 안 된다.</b> 예전 값이 {@code ""} 였다. "전체" 를 노린
     * 것이었는데 나무 스펙에 그런 코드값이 없다 — {@code /gbstock/inquiry/v1/balance} 의
     * {@code fc_sec_trd_nat_cd} 는 <b>필수</b>이고 개별 국가(200 미국 · 070 일본 · 120 홍콩 ·
     * 160 상해 · 170 심천)만 받는다. 나무는 이걸 <b>에러로 거절하지 않고 0건을 돌려줬다.</b>
     * 그래서 화면에는 "보유 중인 종목이 없어요" 가 떴고, 실제로는 미국 주식을 들고 있었다
     * (dev 실측 2026-08-26: {@code currency=USD} → {@code items:[] totalEvalAmount:"0.000"}).
     * 국내 잔고({@code /krstock/inquiry/v1/balance})에는 이 파라미터가 없어 멀쩡했다.
     *
     * <p><b>왜 미국만인가</b> — 사용자가 미국만 쓴다고 정했다(2026-08-26). 국가를 하나로
     * 박으면 호출도 한 번으로 끝난다.
     *
     * <p><b>다른 국가를 붙이려면</b> 국가별로 <b>나눠 호출해 병합</b>해야 한다. 나무엔 여러
     * 국가를 한 번에 주는 잔고 API 가 없고, 호출 수가 국가 수만큼 늘어 <b>429(한도 초과)</b> 를
     * 건드린다({@code NamuHttpClient} 는 429 를 재시도하지 않는다). 합칠 때 요약({@code Output_0})은
     * 통화가 섞여 그대로 더할 수 없다는 것도 같이 풀어야 한다.
     * 참고로 형제 API {@code /gbstock/inquiry/v1/periodPnl} 에는 {@code 000.전체} 가 있다 —
     * 잔고에도 먹는지는 <b>확인되지 않았다.</b> 실계좌로 찍어 보고 0건이면 이 방식이 맞다.
     */
    private static final String NATION_US = "200";

    /**
     * 미국 거래국가에서 유효한 통화. {@link #NATION_US} 가 고정이므로 통화도 하나로 묶인다 —
     * 둘이 어긋나면 나무는 또 조용히 0건을 준다.
     */
    private static final String USD = "USD";

    private final NamuCommonApi commonApi;
    private final NamuKrStockInquiryApi krInquiryApi;
    private final NamuGbStockInquiryApi gbInquiryApi;
    private final NamuProperties namuProperties;
    private final SecuritiesAccountCache accountCache;

    // === 계좌·잔고 ===

    /**
     * 계좌 목록. <b>거르지 않는다</b> — 사용자가 자기 계좌를 다 보는 건 맞다. 대신 현재 환경에서
     * 쓸 수 있는지를 {@code usable} 로 표시해 화면이 고를 수 있게 한다. 거르는 건 잔고 조회에
     * 쓸 계좌를 <b>자동으로</b> 고를 때다({@link #resolveAccountNo}).
     *
     * <p>공통 계좌 목록 캐시를 지난다 — 나무는 AppKey 합산 초당 4건이라, 보유 · 예수금 · 거래내역마다 계좌를 정하려고
     * {@code acctInfo} 를 부르면 그만큼 시세 몫이 깎인다. 옛 {@code /namu/*} 경로 · 게이트웨이 · 계좌 고르기가 모두 여기를
     * 지나므로 한 캐시를 같이 쓴다. 캐시에는 공통 모양으로 담는다(계좌번호 · 구분 · 사용 가능 — 같은 정보다).
     */
    @Override
    public List<NamuAccountDto.Account> getAccounts(Long userRowId) {
        return accountCache.load(SecuritiesBroker.NAMU, userRowId, () -> fetchAccounts(userRowId)).stream()
            .map(a -> new NamuAccountDto.Account(a.accountNo(), a.accountType(), a.usable()))
            .toList();
    }

    private List<SecuritiesAccount> fetchAccounts(Long userRowId) {
        NamuEnvironment env = namuProperties.getEnvironment();
        return NamuResponse.rows(commonApi.acctInfo(userRowId).output0()).stream()
            .map(a -> new SecuritiesAccount(SecuritiesBroker.NAMU, a.acct_no(), a.acct_no(), a.acct_type(),
                env.accepts(a.acct_type())))
            .toList();
    }

    @Override
    public NamuAccountDto.Holdings getHoldings(Long userRowId, String accountNo, String currency) {
        String account = resolveAccountNo(userRowId, accountNo);
        if (account == null) {
            return NamuAccountDto.Holdings.empty("", currency);
        }
        return KRW.equalsIgnoreCase(currency)
            ? krHoldings(userRowId, account)
            : gbHoldings(userRowId, account, currency);
    }

    /**
     * 잔고 조회에 쓸 계좌를 정한다.
     *
     * <p><b>계좌구분을 반드시 본다.</b> 나무는 {@code acct_type} 이 그 계좌를 쓸 수 있는 도메인을
     * 정한다(운영 01·02 / 모의투자 03). 예전에는 {@code accounts.get(0)} 으로 첫 계좌를 집었는데,
     * 실제 사용자 목록이 {@code 03·03·01·03} 순으로 와서 운영 도메인에 모의투자 계좌가 나갔다 —
     * {@code rsp_cd=11165} "계좌번호를 잘못 입력하셨습니다". 목록 순서는 우리가 정하는 게 아니다.
     *
     * <p>넘겨받은 계좌도 그냥 믿지 않는다. 남의 환경 계좌를 그대로 태우면 같은 자리에서 다시
     * 업스트림 오류로 터지고, 502 + "API 호출에 실패했습니다" 만 남아 원인을 알 수 없다.
     *
     * @return 쓸 계좌번호. 계좌가 <b>한 건도 없으면</b> null — 호출부가 빈 잔고로 본다
     *         (연동은 됐는데 계좌가 없는 상태는 오류가 아니다)
     * @throws InvalidValueException 넘겨받은 계좌가 목록에 없거나 다른 환경 계좌일 때,
     *         또는 계좌는 있는데 현재 환경에 맞는 게 하나도 없을 때
     */
    @Override
    public String resolveAccountNo(Long userRowId, String requested) {
        NamuEnvironment env = namuProperties.getEnvironment();
        List<NamuAccountDto.Account> accounts = getAccounts(userRowId);

        if (requested != null && !requested.isBlank()) {
            String want = requested.trim();
            NamuAccountDto.Account matched = accounts.stream()
                .filter(a -> want.equals(a.accountNo() == null ? null : a.accountNo().trim()))
                .findFirst()
                .orElseThrow(() -> {
                    log.warn("나무 잔고 - 목록에 없는 계좌 지정: userRowId={}, account={}",
                        userRowId, maskAccountNo(want));
                    return new InvalidValueException(DeskErrorCode.SECURITIES_ACCOUNT_NOT_FOUND);
                });
            if (!env.accepts(matched.accountType())) {
                log.warn("나무 잔고 - 환경과 다른 구분의 계좌 지정: env={}, acctType={}, account={}",
                    env, matched.accountType(), maskAccountNo(want));
                throw new InvalidValueException(DeskErrorCode.SECURITIES_ACCOUNT_ENVIRONMENT_MISMATCH);
            }
            return want;
        }

        if (accounts.isEmpty()) {
            return null;
        }

        NamuAccountDto.Account picked = accounts.stream()
            .filter(a -> env.accepts(a.accountType()))
            .findFirst()
            .orElseThrow(() -> {
                log.warn("나무 잔고 - {} 환경에 맞는 계좌가 없다: userRowId={}, 보유 구분={}, 유효 구분={}",
                    env, userRowId, accounts.stream().map(NamuAccountDto.Account::accountType).toList(),
                    env.getAccountTypes());
                return new InvalidValueException(DeskErrorCode.SECURITIES_ACCOUNT_ENVIRONMENT_UNAVAILABLE);
            });

        log.debug("나무 잔고 계좌 선택 - env={}, acctType={}, account={} ({}건 중)",
            env, picked.accountType(), maskAccountNo(picked.accountNo()), accounts.size());
        return picked.accountNo();
    }

    /**
     * 로그용 계좌번호 마스킹 — <b>뒤 4자리만</b> 남긴다.
     *
     * <p>이 레포는 평문 시크릿이 로그로 샌 적이 있다(커밋 {@code 516de21}, 재발 {@code #253}).
     * 계좌번호도 같은 부류다. {@code RequestResponseLoggingFilter} 가 HTTP 본문·쿼리를 막지만
     * 서비스가 직접 찍는 로그는 거기 안 걸리므로 여기서 막는다.
     */
    static String maskAccountNo(String accountNo) {
        if (accountNo == null || accountNo.isBlank()) {
            return "(없음)";
        }
        String trimmed = accountNo.trim();
        return trimmed.length() <= 4 ? "****" : "****" + trimmed.substring(trimmed.length() - 4);
    }

    private NamuAccountDto.Holdings krHoldings(Long userRowId, String account) {
        var res = krInquiryApi.balance(userRowId, krBalanceRequest(account), null).body();

        NamuKrStockInquiryApiDto.BalanceOutput0 s = res.output0();
        // 국내 잔고 Output_1 에는 매도가능 칸이 없다 → sellableQuantity null.
        List<NamuAccountDto.HoldingItem> items = NamuResponse.rows(res.output1()).stream()
            .map(h -> new NamuAccountDto.HoldingItem(h.iem_cd(), h.iem_nm(), NamuMarketCodes.text(h.itg_bnc_qty()),
                NamuMarketCodes.text(h.phs_pr()), NamuMarketCodes.text(h.now_pr()), NamuMarketCodes.text(h.eal_amt()),
                NamuMarketCodes.text(h.eal_pls_amt()), null))
            .toList();

        // 예수금(dca) · 주문가능금액(orr_pbl_amt4 — 100%)은 요약에 이미 와 있다 — 호출이 늘지 않는다.
        return new NamuAccountDto.Holdings(account, KRW,
            s == null ? "0" : NamuMarketCodes.text(s.tot_eal_amt()),
            s == null ? "0" : NamuMarketCodes.text(s.tot_eal_pls()),
            s == null ? "0" : NamuMarketCodes.text(s.pft_rt()),
            items,
            s == null ? null : NamuMarketCodes.text(s.dca()),
            s == null ? null : NamuMarketCodes.text(s.orr_pbl_amt4()));
    }

    /**
     * 국내 잔고 요청 — 잔고 화면과 나무 게이트웨이(보유 · 예수금)가 같은 요청을 쓴다. 한 곳에 두어 두 경로의 평가 기준이
     * 어긋나지 않게 한다.
     */
    static NamuKrStockInquiryApiDto.BalanceRequest krBalanceRequest(String account) {
        return new NamuKrStockInquiryApiDto.BalanceRequest(
            account,
            "5",   // bnc_bse_cd 주식잔고평가(현재가기준) — 화면이 보여줄 평가액이라 체결기준(1)이 아니다
            "1",   // ltg_aot_dit_cd 상장종목만 (9=전체는 상장폐지분까지 섞인다)
            "2",   // aet_bse 총자산
            "UNT", // qut_dit_cd 통합시세 — NXT 거래 종목도 한 번에 잡힌다(KRX/NXT 로 나눠 부를 필요가 없다)
            "1"    // aly_qut_cd 정규장 — 문서(2026-12-03)가 필수로 적은 칸인데 예전엔 보내지 않았다. 자산현황과 같은 값
        );
    }

    private NamuAccountDto.Holdings gbHoldings(Long userRowId, String account, String currency) {
        var res = gbBalance(userRowId, account, currency);

        NamuGbStockInquiryApiDto.BalanceOutput0 s = res.output0();
        // 금액은 외화 기준(fc_*)을 쓴다. 한글명이 비면 null — 예전엔 영문명 칸으로 채웠는데 그 칸은
        // 문서(2026-12-03)에 없다(L1 은 문서에 없는 칸을 읽지 않는다).
        List<NamuAccountDto.HoldingItem> items = NamuResponse.rows(res.output1()).stream()
            .map(h -> new NamuAccountDto.HoldingItem(h.iem_cd(),
                h.iem_nm() == null || h.iem_nm().isBlank() ? null : h.iem_nm(),
                NamuMarketCodes.text(h.cns_bse_bnc_qty()), NamuMarketCodes.text(h.fc_avg_phs_pr()),
                NamuMarketCodes.text(h.fc_sec_end_pr()), NamuMarketCodes.text(h.fc_eal_amt()),
                NamuMarketCodes.text(h.fc_eal_pls_amt()), NamuMarketCodes.text(h.sll_pbl_qty1())))
            .toList();

        // 요약도 종목과 같은 외화 기준이다 — 섞으면 원화 금액에 USD 를 붙여 보여주게 된다.
        return new NamuAccountDto.Holdings(account, currency,
            s == null ? "0" : NamuMarketCodes.text(s.fc_eal_amt()),
            s == null ? "0" : NamuMarketCodes.text(s.fc_eal_pls_amt()),
            s == null ? "0" : NamuMarketCodes.text(s.pft_rt()),
            items, null, null);
    }

    /**
     * 해외 잔고 요청. 거래국가는 {@link #NATION_US} 로 고정이다.
     *
     * <p>{@code cur_cd} 는 문서상 {@code KRW}=전체(원화 환산) · {@code USD}/{@code CNY}/
     * {@code HKD}/{@code JPY}=해당 통화다. <b>미지정이면 USD</b> — 국가가 미국으로 고정이라
     * 이 경로에서 뜻이 통하는 통화가 그것뿐이다.
     *
     * @throws InvalidValueException 미국에서 거래되지 않는 통화를 물었을 때
     *         — {@link #requireUsCompatible} 참고
     */
    private NamuGbStockInquiryApiDto.BalanceResponse gbBalance(Long userRowId, String account, String currency) {
        return gbInquiryApi.balance(userRowId, usBalanceRequest(account, currency), null).body();
    }

    /**
     * 해외 잔고 요청 — 잔고 화면과 나무 환율 1순위({@code NamuSecuritiesGateway})가 같은 요청을 쓴다. 거래국가는
     * {@link #NATION_US} 로 고정이다.
     *
     * <p>{@code cur_cd} 는 문서상 {@code KRW}=전체(원화 환산) · {@code USD}/{@code CNY}/{@code HKD}/{@code JPY}=해당
     * 통화다. <b>미지정이면 USD</b> — 국가가 미국으로 고정이라 이 경로에서 뜻이 통하는 통화가 그것뿐이다.
     *
     * @throws InvalidValueException 미국에서 거래되지 않는 통화를 물었을 때 — {@link #requireUsCompatible} 참고
     */
    static NamuGbStockInquiryApiDto.BalanceRequest usBalanceRequest(String account, String currency) {
        String cur = currency == null || currency.isBlank() ? USD : currency.trim().toUpperCase();
        requireUsCompatible(cur);
        return new NamuGbStockInquiryApiDto.BalanceRequest(
            account,
            "1",       // qut_iqr_dit_cd 정규장
            NATION_US, // fc_sec_trd_nat_cd 미국 — "" 는 0건을 부른다. 위 상수 주석 참고
            cur,       // cur_cd
            "1"        // xns_dit_cd 비용 포함 — 실제 손익에 가깝다
        );
    }

    /**
     * 통화가 미국 거래국가와 맞는지 본다. <b>안 맞으면 400 으로 거절한다.</b>
     *
     * <p>거래국가를 {@code 200}(미국)으로 박은 순간 {@code cur_cd} 는 자유 파라미터가 아니게
     * 됐다. {@code JPY} 를 물으면 "미국 계좌에서 엔화 종목을 찾아 달라" 는 모순된 요청이고,
     * 나무는 그걸 <b>에러 없이 0건</b>으로 답한다 — 이 클래스가 방금 고친 버그와 정확히 같은
     * 모양이다.
     *
     * <p><b>왜 통화를 USD 로 슬쩍 바꾸지 않는가.</b> 그러면 JPY 를 물은 화면에 달러 금액이
     * {@code JPY} 라벨을 달고 나간다. 빈 화면보다 나쁘다 — 틀린 걸 눈치챌 방법이 없다.
     * <b>왜 빈 결과 + warn 이 아닌가.</b> warn 은 로그에만 남고 화면에는 "보유 중인 종목이
     * 없어요" 가 뜬다. 화면이 정상으로 보이니 아무도 신고하지 않는다 — 이번 버그가
     * 실측하러 가기 전까지 안 잡힌 이유가 그것이다.
     *
     * <p>같은 판단을 국내 시세의 거래소 코드 검사({@code /namu/kr/price})에서 이미 했다 — 조용히 틀리느니 400 으로 시끄럽게
     * 틀리는 게 낫다. 지금 화면이 보내는 값은 {@code KRW}(국내 탭)와 {@code USD}(해외 탭)
     * 둘뿐이라 실제로 막히는 요청도 없다.
     *
     * <p>{@code KRW} 도 여기서는 거절이다. 원화 조회는 국내 엔드포인트로 가야 하고
     * ({@link #getHoldings} 가 갈라 준다), 이 경로의 {@code KRW}=전체는 우리가 지원하지 않는
     * 국가까지 포함하는 뜻이라 반쪽짜리 답이 된다.
     */
    private static void requireUsCompatible(String currency) {
        if (!USD.equals(currency)) {
            throw new InvalidValueException(DeskErrorCode.SECURITIES_CURRENCY_UNSUPPORTED);
        }
    }

}
