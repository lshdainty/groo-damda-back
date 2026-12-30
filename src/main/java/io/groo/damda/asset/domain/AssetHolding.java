package io.groo.damda.asset.domain;

import io.groo.core.type.YNType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.common.domain.AuditingFieldsWithIp;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 투자(INVESTMENT) 자산의 보유 종목.
 * linked=Y: 종목코드×수량 — 실시간 시세로 평가. linked=N: 평가액을 손으로 적는다(수량은 선택).
 *
 * <p><b>linked 는 "실시간 시세로 평가하나" 하나만 뜻한다</b>(2026-12-03 사용자 결정 D). 종목코드
 * (market_code · symbol)는 linked 와 별개다 — 구독 없이 종목 마스터 검색으로 고른 수동 줄(STOCK)도
 * 코드를 가진다. 그래야 언어를 바꿀 때 종목명이 따라 바뀐다. 시세 평가 · 스냅샷은 여전히 linked=Y 만 본다.
 *
 * <p>금(GOLD)은 2026-12-15 부터 연동 줄만 KRX 금시장 종목(market_code {@code KRX_GOLD})을 가진다 — g 당 시세 × g.
 *
 * <p>유형(holdingType)마다 수량 단위가 다르다 — 주식 주 / 금 g / 코인 개.
 * 그래서 수량은 소수를 담는다(코인 0.05 BTC·금 3.75g).
 */
@Entity
@Table(name = "asset_holding")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AssetHolding extends AuditingFieldsWithIp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Long rowId;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "asset_row_id", nullable = false)
    private Asset asset;

    @Enumerated(EnumType.STRING)
    @Column(name = "holding_type", nullable = false, length = 10)
    private HoldingType holdingType;

    @Enumerated(EnumType.STRING)
    @Column(name = "linked", nullable = false, length = 1)
    private YNType linked;

    /** stock_master 기준 시장코드. symbol 과 짝으로 종목을 특정한다(증권사 표기 아님). */
    @Column(name = "market_code", length = 10)
    private String marketCode;

    @Column(name = "symbol", length = 30)
    private String symbol;

    @Column(name = "quantity", precision = 28, scale = 8)
    private BigDecimal quantity;

    /**
     * 항목명 — 수동 줄의 <b>매매 키</b>다({@link #holdingKey()}). 사용자가 이름을 고쳐도 이 칸은 그대로 두고
     * {@link #holdingAlias} 에 담는다 — 클라이언트가 이 이름으로 매매를 보내 와서, 바꾸면 매매 짝이 끊긴다.
     */
    @Column(name = "holding_name", length = 100)
    private String holdingName;

    /**
     * 사용자가 붙인 별칭 — 있으면 화면은 이 이름을 먼저 보인다
     * (별칭 → 언어별 마스터 이름 → holdingName → 코드). 코드 · 매매 키 · 유일성과 무관하다. 없으면 null.
     */
    @Column(name = "holding_alias", length = 100)
    private String holdingAlias;

    @Column(name = "holding_value")
    private Long holdingValue;

    /** 외화 예수금({@link HoldingType#CASH_FX}) 줄의 통화 — ISO 4217 대문자. 그 외 줄은 null. */
    @Column(name = "currency", length = 10)
    private String currency;

    /**
     * 외화 예수금 줄의 환율 — 통화 1단위당 원화(0 초과). 그 외 줄은 null.
     *
     * <p>기본은 사용자가 손으로 적은 값이다. 증권 연동 구독자는 16시 스냅샷이 provider 환율로 갈아 끼운다.
     */
    @Column(name = "exchange_rate", precision = 18, scale = 6)
    private BigDecimal exchangeRate;

    /** 총 매수원가 (원화, 수수료 포함). 평단가는 {@link #avgPrice()} 로 파생한다. */
    @Column(name = "total_cost", nullable = false)
    private Long totalCost;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "is_deleted", nullable = false, length = 1)
    private YNType isDeleted;

    /**
     * @param marketCode stock_master 기준 시장코드. 모르면 null 로 둔다 — 같은 심볼이 여러
     *                   시장에 걸릴 때 아무거나 넣으면 런던 상장분 시세로 미국 보유를 평가한다.
     */
    public static AssetHolding create(Asset asset, HoldingType holdingType, YNType linked,
                                       String marketCode, String symbol,
                                       BigDecimal quantity, String holdingName, Long holdingValue,
                                       Long totalCost, Integer sortOrder) {
        AssetHolding holding = new AssetHolding();
        holding.asset = asset;
        holding.holdingType = holdingType != null ? holdingType : HoldingType.STOCK;
        holding.linked = linked != null ? linked : YNType.N;
        holding.marketCode = marketCode;
        holding.symbol = symbol;
        holding.quantity = quantity;
        holding.holdingName = holdingName;
        holding.holdingValue = holdingValue;
        holding.totalCost = totalCost != null ? totalCost : 0L;
        holding.sortOrder = sortOrder != null ? sortOrder : 0;
        holding.isDeleted = YNType.N;
        return holding;
    }

    /**
     * 외화 예수금 줄을 만든다 — 통화 + 금액(수량 칸) + 환율. 원화 평가는 {@link #recomputeFxValue()} 가 채운다.
     *
     * @param amount 외화 금액(통화 단위). 음수 허용 — 잔액 부족으로 막지 않는다. null 은 0.
     */
    public static AssetHolding createFxCash(Asset asset, String currency, BigDecimal amount,
                                            BigDecimal exchangeRate, Integer sortOrder) {
        AssetHolding holding = create(asset, HoldingType.CASH_FX, YNType.N, null, null,
            amount != null ? amount : BigDecimal.ZERO, null, null, 0L, sortOrder);
        holding.currency = normalizeKey(currency);
        holding.exchangeRate = exchangeRate;
        holding.recomputeFxValue();
        return holding;
    }

    /** 외화 예수금 줄인가 — 종목이 아니라 돈이다. 매매 · 종목 목록에서 빠진다. */
    public boolean isFxCash() {
        return holdingType == HoldingType.CASH_FX;
    }

    /**
     * 외화 예수금 금액을 움직인다 — 달러 결제 매수는 {@code −(금액+수수료)}, 매도는 {@code +(금액−수수료)},
     * 취소는 그 부호를 뒤집은 값이 들어온다. 덧셈만 하므로 왕복이 정확히 대칭이다.
     *
     * <p>0 이하가 돼도 <b>지우지 않는다</b>. 줄은 사용자가 만든(또는 매매가 만든) 계좌의 칸이고, 마이너스는
     * "입금을 아직 안 적었다" 는 정상 상태다. 지우면 다음 취소가 줄을 다시 만들며 환율을 잃는다.
     */
    public void applyFxDelta(BigDecimal delta) {
        if (delta == null || delta.signum() == 0) {
            return;
        }
        BigDecimal base = quantity != null ? quantity : BigDecimal.ZERO;
        this.quantity = base.add(delta);
        recomputeFxValue();
    }

    /** 편집 폼이 보낸 금액 · 환율로 제자리 수정 — row_id 가 그대로라 매매 기록과의 연결이 안 끊긴다. */
    public void updateFxCash(BigDecimal amount, BigDecimal exchangeRate, Integer sortOrder) {
        this.quantity = amount != null ? amount : BigDecimal.ZERO;
        this.exchangeRate = exchangeRate;
        this.sortOrder = sortOrder != null ? sortOrder : this.sortOrder;
        recomputeFxValue();
    }

    /** 환율만 바꾼다 — 16시 스냅샷이 provider 환율을 받아 왔을 때(매매는 줄의 환율을 바꾸지 않는다). */
    public void updateFxRate(BigDecimal exchangeRate) {
        this.exchangeRate = exchangeRate;
        recomputeFxValue();
    }

    /**
     * 원화 평가 = {@code 금액 × 환율} 을 원 단위로 <b>한 번</b> 반올림(HALF_UP). 원가는 없다(0).
     * 환율이 없으면 평가도 0 이다(검증이 환율 없는 줄을 막으므로 실제로는 생기지 않는다).
     */
    public void recomputeFxValue() {
        BigDecimal amount = quantity != null ? quantity : BigDecimal.ZERO;
        this.holdingValue = exchangeRate == null ? 0L
            : amount.multiply(exchangeRate).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
        this.totalCost = 0L;
    }

    public boolean isLinked() {
        return linked == YNType.Y;
    }

    /**
     * 종목 식별자 — 거래({@link AssetTrade})와 보유를 묶는 키.
     * 보유 목록은 편집할 때마다 통째로 재생성돼서 row_id 로는 묶을 수 없다.
     */
    public String holdingKey() {
        if (isFxCash()) {
            return currency;
        }
        return isLinked() ? symbol : holdingName;
    }

    /**
     * 한 자산 안에서 이 보유를 유일하게 만드는 키 — <b>DB {@code UNIQUE} 와 정확히 같은 판정</b>이다.
     *
     * <p>{@link #holdingKey()} 를 자바에서 그냥 {@code equals} 로 비교하면 DB 와 어긋난다.
     * 이름·종목코드 컬럼의 콜레이션이 {@code utf8mb4_unicode_ci}(PAD SPACE) 라 DB 는
     * {@code "aapl"} 과 {@code "AAPL"}, {@code "금괴"} 와 {@code "금괴 "} 를 <b>같은 값</b>으로 본다.
     * 자바만 대소문자를 가리면 "코드는 없다고 하는데 DB 는 있다고 하는" 상태가 되어, 새 행을 만들려다
     * 유일성 위반으로 터진다. 그래서 비교 전에 대문자·앞뒤공백 제거로 두 판정을 겹친다.
     *
     * <p>연동 여부를 접두사로 앞에 붙이는 이유는 {@code holdingKey()} 가 <b>연동이면 종목코드,
     * 아니면 항목명</b>이라는 조건부 값이기 때문이다. 접두사가 없으면 골드바(수동 {@code "GOLD"})와
     * 금광 주식(연동 {@code "GOLD"})이 한 행으로 접힌다 — 서로 다른 자산인데 하나가 사라진다.
     *
     * @return 키를 만들 수 없으면(종목코드·항목명이 비었으면) null
     */
    public String uniquenessKey() {
        if (isFxCash()) {
            return fxUniquenessKey(currency);
        }
        return uniquenessKey(isLinked(), holdingKey());
    }

    /**
     * 외화 예수금 줄의 유일성 키 — {@code "F:"+통화}. DB 생성 컬럼의 {@code CASH_FX} 분기와 같은 판정이다.
     * 접두사가 달라 종목 이름이 "USD" 인 수동 보유({@code "M:USD"})나 연동 종목({@code "L:USD"})과 겹치지 않는다.
     */
    public static String fxUniquenessKey(String currency) {
        String normalized = normalizeKey(currency);
        return normalized == null ? null : "F:" + normalized;
    }

    /** @see #uniquenessKey() */
    public static String uniquenessKey(boolean linked, String rawKey) {
        String normalized = normalizeKey(rawKey);
        return normalized == null ? null : (linked ? "L:" : "M:") + normalized;
    }

    /**
     * 저장·비교용으로 다듬은 종목 식별자 — 앞뒤 공백을 떼고 대문자로 올린다. 비면 null.
     *
     * <p>종목코드는 이 값을 <b>그대로 저장</b>한다(사용자가 고른 이름이 아니라 시장이 정한 코드라
     * 대소문자에 뜻이 없다). 항목명은 사용자가 친 대소문자를 살려야 하므로 저장은
     * {@code NameNormalizer} 로 trim 만 하고, 비교할 때만 이 값을 쓴다.
     */
    public static String normalizeKey(String rawKey) {
        if (rawKey == null) {
            return null;
        }
        String trimmed = rawKey.trim();
        return trimmed.isEmpty() ? null : trimmed.toUpperCase(java.util.Locale.ROOT);
    }

    /** 평단가 — 총원가 / 수량. 수량이 없으면 없다. 평단가를 직접 들면 부분 매도마다 오차가 쌓인다. */
    public BigDecimal avgPrice() {
        if (quantity == null || quantity.signum() == 0 || totalCost == null) {
            return null;
        }
        return BigDecimal.valueOf(totalCost).divide(quantity, 8, java.math.RoundingMode.HALF_UP);
    }

    /**
     * 거래 한 건을 반영한다 — 수량과 원가가 함께 움직인다.
     * 취소는 부호를 뒤집어 같은 메서드로 되돌린다.
     *
     * <p>매수/매도는 costDelta 부호로 알 수 없어 따로 받는다 — 매수의 취소도 음수로
     * 들어와서, 부호로 가르면 매수 취소가 매도 취급되어 되돌린 값이 어긋난다.
     */
    public void applyTrade(BigDecimal quantityDelta, long costDelta, boolean sell) {
        BigDecimal base = quantity != null ? quantity : BigDecimal.ZERO;
        BigDecimal next = base.add(quantityDelta);
        applyValuationDelta(base, next, costDelta, sell);
        this.quantity = next;
        this.totalCost = Math.max(0L, (totalCost != null ? totalCost : 0L) + costDelta);
    }

    /**
     * 손으로 넣어 둔 평가액을 거래에 맞춰 따라가게 한다.
     *
     * <p>평가액이 없으면(연동 종목이거나 아직 안 넣었으면) 아무것도 안 한다 — 그때는
     * 취득원가나 시세 스냅샷이 평가금액을 대신한다.
     *
     * <p>평가액이 있는데 그대로 두면 <b>순자산이 증발한다.</b> 골드바 평가액 18,000 인
     * 상태에서 6,000 어치를 더 사면 예수금은 6,000 빠지는데 평가액은 18,000 그대로라
     * 6,000 이 사라진다. 돈이 자산 안에서 자리만 옮긴 것이므로 총액은 그대로여야 한다.
     *
     * <ul>
     *   <li>매수: 산 값만큼 늘린다(18,000 + 6,000 = 24,000). 미연동은 시세를 모르니
     *       방금 치른 값이 그 몫의 현재 값이다. 취소는 costDelta 가 음수로 들어와
     *       같은 식으로 빠진다.</li>
     *   <li>매도: 판 비율만큼 줄인다. 원가가 아니라 <b>평가액</b> 기준이라야 남은 몫의
     *       평가가 유지된다. 취소는 before·after 가 뒤집혀 들어와 곱이 저절로
     *       역연산이 된다.</li>
     * </ul>
     *
     * <p>연산과 역연산이 짝을 이뤄야 취소가 원래 값으로 돌아온다 — 매수 취소를 비율로
     * 덜면(평가액 ≠ 원가일 때) 매수·취소 왕복마다 평가액이 새어 순자산이 표류한다.
     */
    private void applyValuationDelta(BigDecimal before, BigDecimal after, long costDelta, boolean sell) {
        if (holdingValue == null) {
            return;
        }
        if (!sell) {
            // 매수 — 치른 값만큼. 취소로 원가보다 아래로 뚫리면 0 에서 멈춘다(totalCost 와 같은 취급).
            this.holdingValue = Math.max(0L, holdingValue + costDelta);
            return;
        }
        // 매도 — 판 비율만큼 덜어낸다. 다 팔면 0.
        if (before.signum() <= 0 || after.signum() <= 0) {
            this.holdingValue = 0L;
            return;
        }
        this.holdingValue = BigDecimal.valueOf(holdingValue)
            .multiply(after)
            .divide(before, 0, java.math.RoundingMode.HALF_UP)
            .longValue();
    }

    /**
     * 편집 폼이 보낸 값으로 제자리 수정 — row_id 가 그대로라 거래(asset_trade) 연결이 끊기지 않는다.
     * 원가는 매수·매도가 쌓은 값이라 안 보내오면(null) 유지한다.
     *
     * <p>나머지 칸은 <b>그대로 덮는다</b> — 요청의 "키 없음 = 유지"(종목코드 · 별칭)는 서비스가 기존 값과
     * 합쳐 완성한 값으로 넘긴다({@code AssetServiceImpl#resolveHoldingPatches}).
     */
    public void updateHolding(HoldingType holdingType, YNType linked, String marketCode, String symbol,
                              BigDecimal quantity, String holdingName, Long holdingValue,
                              Long totalCost, Integer sortOrder, String holdingAlias) {
        this.holdingType = holdingType != null ? holdingType : this.holdingType;
        this.linked = linked != null ? linked : this.linked;
        this.marketCode = marketCode;
        this.symbol = symbol;
        this.quantity = quantity;
        this.holdingName = holdingName;
        this.holdingValue = holdingValue;
        if (totalCost != null) {
            this.totalCost = totalCost;
        }
        this.sortOrder = sortOrder != null ? sortOrder : this.sortOrder;
        this.holdingAlias = holdingAlias;
    }

    /** 별칭을 바꾼다 — null 이면 해제. 매매 키(holding_name)는 건드리지 않는다. */
    public void changeAlias(String holdingAlias) {
        this.holdingAlias = holdingAlias;
    }

    /**
     * 지워진 원래 보유 행에서 종목 정체(시장코드 · 종목코드 · 별칭)와 자리를 이어받는다 —
     * 전량 매도를 취소해 줄을 되살릴 때. 매매에는 이름 키와 linked 만 남아 그것만으로 다시 만들면
     * 수동 줄의 코드와 별칭이 사라진다.
     */
    public void inheritIdentity(AssetHolding origin) {
        if (origin == null) {
            return;
        }
        if (isLinked()) {
            // 연동 줄의 종목코드는 매매 키 그 자체라 바꾸지 않는다 — 같은 종목일 때만 확정된 시장을 잇는다.
            if (origin.marketCode != null && symbol != null && symbol.equalsIgnoreCase(origin.symbol)) {
                this.marketCode = origin.marketCode;
            }
        } else if (holdingType == HoldingType.STOCK && origin.symbol != null) {
            this.marketCode = origin.marketCode;
            this.symbol = origin.symbol;
        }
        this.holdingAlias = origin.holdingAlias;
        if (origin.sortOrder != null) {
            this.sortOrder = origin.sortOrder;
        }
    }

    /** 사용자가 보유를 직접 고칠 때 — 매수/매도를 거치지 않는 보정 경로. */
    public void adjust(BigDecimal quantity, Long holdingValue, Long totalCost) {
        this.quantity = quantity;
        this.holdingValue = holdingValue;
        this.totalCost = totalCost != null ? totalCost : this.totalCost;
    }

    public void deleteHolding() {
        this.isDeleted = YNType.Y;
    }

    /**
     * 매도로 다 팔려 지운다 — 매도를 취소할 때 되살릴 수 있게 <b>기초 몫</b>(매매 기록으로 설명되지 않는 몫 = 편집 폼으로
     * 담은 원가 · 평가액)을 지운 행에 남긴다. 다 판 매도는 평가에 0 을 곱한 것이라 결과만으로는 앞 값을 알 수 없다.
     *
     * <p>지운 행의 칸 뜻이 활성 행과 다르다: 수량 = 다 판 뒤 남은 수(0, 앞선 매수를 취소해 보유보다 많이 판 상태면 음수),
     * 원가 · 평가액 = 기초 몫. 지운 행은 보유 · 평가 집계에 들지 않아(모두 활성만 읽는다) 순자산에 닿지 않는다.
     * 이 규칙 전에 지워진 행은 원가 0 · 평가 0(평가를 안 넣은 종목은 null)이다.
     */
    public void closeByTrade(BigDecimal remaining, long openingCost, Long openingValue) {
        this.quantity = remaining;
        this.totalCost = openingCost;
        this.holdingValue = openingValue;
        this.isDeleted = YNType.Y;
    }

    /** 매매로 다 팔려 지워진 행인가 — 편집 폼에서 지운 행은 수량이 남아 있다. */
    public boolean isClosedByTrade() {
        return isDeleted == YNType.Y && !isFxCash() && quantity != null && quantity.signum() <= 0;
    }

    /** 다시 쌓은 값으로 맞춘다 — 다 팔려 지워졌던 행이면 같은 행(row_id · 별칭 · 자리 그대로)을 되살린다. */
    public void settleTo(BigDecimal quantity, long totalCost, Long holdingValue) {
        this.quantity = quantity;
        this.totalCost = totalCost;
        this.holdingValue = holdingValue;
        this.isDeleted = YNType.N;
    }

    /** 비어 있던 시장코드를 확정한다. */
    public void confirmMarketCode(String marketCode) {
        this.marketCode = marketCode;
    }
}
