package io.groo.damda.asset.service.dto;

import io.groo.damda.asset.domain.AssetTrade;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class AssetTradeServiceDto {
    private AssetTradeServiceDto() {}

    /**
     * 매수·매도 입력.
     *
     * <p>{@code amount} 는 수수료를 뺀 순수 거래대금이다. 수수료는 매수면 원가에 더해지고
     * 매도면 대금에서 빠진다 — 어느 쪽이든 예수금에서 실제로 나간다.
     */
    public record CreateTradeCommand(
        Long userRowId,
        Long assetRowId,
        TradeType tradeType,
        HoldingType holdingType,
        /** 종목 식별자 — 연동은 토스 종목코드, 미연동은 항목명. */
        /** 보유 행 아이디 — 있으면 이름 대신 이걸로 묶는다(이름을 고쳐도 안 끊긴다). */
        Long holdingRowId,
        String holdingKey,
        Boolean linked,
        BigDecimal quantity,
        Long amount,
        Long fee,
        LocalDateTime tradeDate,
        String description,
        /**
         * 결제 계좌 — 지정하면 증권계좌 예수금 대신 이 계좌에서 나가고 들어온다.
         *
         * <p>예수금을 따로 관리하지 않는 사용자를 위한 길이다. 증권계좌에 돈을 옮겨 두는
         * 이체를 먼저 적지 않아도 매수 한 번으로 끝난다. 통장이 마이너스가 되는 건 막지 않는다 —
         * 초기 잔액을 안 채우고 쓰는 가계부에선 정상적인 상태다.
         */
        Long settlementAssetRowId,
        /**
         * 외화 예수금 결제 통화(2-C) — 값이 있으면 원화 예수금 대신 같은 자산의 그 통화 외화 줄에서 돈이 오간다.
         * 그때 {@code amount} · {@code fee}(원화)는 무시하고 서버가 아래 외화 값 × 환율로 1회 반올림해 정한다.
         */
        String settlementCurrency,
        /** 외화 체결 금액(수수료 제외, 양수). */
        BigDecimal fxAmount,
        /** 외화 수수료(0 이상, null=0). 외화 줄에서 함께 빠진다. */
        BigDecimal fxFee,
        /** 적용 환율(통화 1단위당 원화). null 이면 외화 줄의 환율 — 줄도 없으면 400. */
        BigDecimal fxRate
    ) {
        /** 외화 결제를 모르는 호출자 — 원화 결제. */
        public CreateTradeCommand(Long userRowId, Long assetRowId, TradeType tradeType, HoldingType holdingType,
                                  Long holdingRowId, String holdingKey, Boolean linked, BigDecimal quantity,
                                  Long amount, Long fee, LocalDateTime tradeDate, String description,
                                  Long settlementAssetRowId) {
            this(userRowId, assetRowId, tradeType, holdingType, holdingRowId, holdingKey, linked, quantity,
                amount, fee, tradeDate, description, settlementAssetRowId, null, null, null, null);
        }

        /** 외화 결제 요청인가 — 통화 칸이 비어 있지 않다. */
        public boolean fxSettled() {
            return settlementCurrency != null && !settlementCurrency.isBlank();
        }
    }

    public record TradeInfo(
        Long rowId,
        Long assetRowId,
        TradeType tradeType,
        HoldingType holdingType,
        String holdingKey,
        boolean linked,
        BigDecimal quantity,
        Long amount,
        Long fee,
        Long realizedPl,
        LocalDateTime tradeDate,
        String description,
        Long settlementAssetRowId,
        /** 종목 마스터 한글명 — 종목코드가 있는 거래(연동 · 코드 있는 수동), 못 찾으면 null(보유 응답과 같은 규칙). */
        String nameKr,
        /** 종목 마스터 영문명 — 종목코드가 있는 거래만, 못 찾으면 null. */
        String nameEn,
        /** 외화 예수금 결제 통화 — 원화 결제면 null. */
        String settlementCurrency,
        /** 외화 체결 금액(수수료 제외). 원화 결제면 null. */
        BigDecimal fxAmount,
        /** 외화 수수료. 원화 결제면 null. */
        BigDecimal fxFee,
        /** 적용 환율. 원화 결제면 null. */
        BigDecimal fxRate,
        /** 시장코드 — 이 매매가 가리키는 보유 행(지워졌어도)에서 읽는다. 모르면 null. */
        String marketCode,
        /** 종목코드 — 연동 매매는 holdingKey, 수동 매매는 그 보유 행의 코드. 없으면 null. */
        String symbol,
        /** 그 보유 행의 사용자 별칭(지워진 행 포함). 없으면 null. */
        String holdingAlias,
        /** 종목 마스터 거래소 — 미국은 NASDAQ · NYSE …, 그 밖은 시장코드와 같은 값. 종목명과 같이 찾고, 못 찾으면 null. */
        String exchangeCode
    ) {
        /** 엔티티만으로 만든다 — 종목명은 비어 있고, 서비스가 {@link #withNames} 로 한 번에 채운다. */
        public static TradeInfo from(AssetTrade t) {
            return new TradeInfo(
                t.getRowId(), t.getAsset().getRowId(), t.getTradeType(), t.getHoldingType(),
                t.getHoldingKey(), t.getLinked() == io.groo.core.type.YNType.Y,
                t.getQuantity(), t.getAmount(), t.getFee(), t.getRealizedPl(),
                t.getTradeDate(), t.getDescription(),
                t.getSettlementAsset() != null ? t.getSettlementAsset().getRowId() : null,
                null, null,
                t.getSettlementCurrency(), t.getSettlementFxAmount(), t.getSettlementFxFee(),
                t.getSettlementFxRate(),
                null, t.getLinked() == io.groo.core.type.YNType.Y ? t.getHoldingKey() : null, null, null);
        }

        /** 종목 마스터에서 찾은 이름 · 거래소를 싣는다. */
        public TradeInfo withNames(String nameKr, String nameEn, String exchangeCode) {
            return new TradeInfo(rowId, assetRowId, tradeType, holdingType, holdingKey, linked, quantity,
                amount, fee, realizedPl, tradeDate, description, settlementAssetRowId, nameKr, nameEn,
                settlementCurrency, fxAmount, fxFee, fxRate, marketCode, symbol, holdingAlias, exchangeCode);
        }

        /** 보유 행에서 읽은 종목 정체(시장 · 코드 · 별칭)를 싣는다. */
        public TradeInfo withHolding(String marketCode, String symbol, String holdingAlias) {
            return new TradeInfo(rowId, assetRowId, tradeType, holdingType, holdingKey, linked, quantity,
                amount, fee, realizedPl, tradeDate, description, settlementAssetRowId, nameKr, nameEn,
                settlementCurrency, fxAmount, fxFee, fxRate, marketCode, symbol, holdingAlias, exchangeCode);
        }
    }

    /**
     * 매매 미리보기 — 저장하면 어떤 숫자가 남는지 <b>서버가</b> 계산해 돌려준다.
     *
     * <p>클라이언트가 double 로 흉내 내면 어긋난다. 서버는 BigDecimal 이고 전량 매도면
     * 비율 계산을 아예 건너뛰는데(반올림을 안 타게), 그 분기가 화면에 없었다.
     * 본 숫자와 남는 숫자가 다르면 신뢰가 깎인다.
     */
    public record TradePreview(
        /** 판 만큼의 원가 (매도 전용, 매수면 0) */
        Long soldCost,
        /** 실현손익 (매도 전용, 매수면 null) */
        Long realizedPl,
        /** 예수금 변동(<b>자산 통화</b>) — 매수 −round((대금+수수료) ÷ 환율), 매도 +round((대금−수수료) ÷ 환율). 원화 계좌는 원화 그대로 */
        Long cashDelta,
        /** 거래 후 예수금(자산 통화) */
        Long cashAfter,
        /** 결제 계좌에서 나갈 금액(<b>결제 계좌 통화</b> — 원화 통장이면 원화, 없으면 0) */
        Long fundingAmount,
        /** cashDelta · cashAfter 의 통화 — 투자 계좌 통화(예: USD). soldCost · realizedPl 은 늘 원화 */
        String cashCurrency,
        /** fundingAmount 의 통화 — 결제 계좌 통화. 결제 계좌를 안 골랐으면 null */
        String fundingCurrency,
        /** 외화 결제 통화 — 원화 결제면 null(아래 외화 칸도 전부 null) */
        String fxCurrency,
        /** 거래 전 외화 예수금 줄 금액(줄이 없으면 0) */
        BigDecimal fxBefore,
        /** 외화 예수금 증감 — 매수 −(금액+수수료), 매도 +(금액−수수료) */
        BigDecimal fxDelta,
        /** 거래 후 외화 예수금 줄 금액 */
        BigDecimal fxAfter,
        /** 서버가 정할 원화 거래대금(수수료 제외) — 매수 round((금액+수수료)×환율) − round(수수료×환율) */
        Long amountKrw,
        /** 서버가 정할 원화 수수료 = round(수수료 × 환율) */
        Long feeKrw,
        /** 저장하면 외화 예수금 줄이 새로 생긴다(지금 그 통화 줄이 없다) */
        Boolean fxLineCreated,
        /**
         * [userClock] 이 매매를 받아들이는 가장 이른 시각 — 자산을 만든 시각(INIT 앵커, 분 단위). 이 시각 자체는 된다.
         * 제한이 없으면 null(기초 보유 · 앵커가 없는 옛 자산).
         */
        LocalDateTime earliestTradeAt
    ) {
        /** 원화 결제 미리보기 — 외화 칸은 비운다. */
        public TradePreview(Long soldCost, Long realizedPl, Long cashDelta, Long cashAfter, Long fundingAmount,
                            String cashCurrency, String fundingCurrency) {
            this(soldCost, realizedPl, cashDelta, cashAfter, fundingAmount, cashCurrency, fundingCurrency,
                null, null, null, null, null, null, null, null);
        }

        public TradePreview withEarliestTradeAt(LocalDateTime at) {
            return new TradePreview(soldCost, realizedPl, cashDelta, cashAfter, fundingAmount, cashCurrency,
                fundingCurrency, fxCurrency, fxBefore, fxDelta, fxAfter, amountKrw, feeKrw, fxLineCreated, at);
        }
    }
}
