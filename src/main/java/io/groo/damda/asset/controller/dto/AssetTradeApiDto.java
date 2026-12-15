package io.groo.damda.asset.controller.dto;

import io.groo.damda.asset.service.dto.AssetTradeServiceDto;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class AssetTradeApiDto {
    private AssetTradeApiDto() {}

    /**
     * 매수·매도 입력.
     *
     * <p>{@code amount} 는 수수료를 뺀 순수 거래대금이다. 수수료는 매수면 취득원가에 들어가고
     * 매도면 대금에서 빠진다 — 어느 쪽이든 예수금에서 실제로 나간다.
     */
    public record CreateTradeRequest(
        Long assetRowId,
        TradeType tradeType,
        HoldingType holdingType,
        /** 보유 행 아이디 — 보내면 이름 대신 이걸로 묶어 종목명을 바꿔도 이력이 안 끊긴다. */
        Long holdingRowId,
        /** 종목 식별자 — 연동은 토스 종목코드, 미연동은 항목명. */
        String holdingKey,
        Boolean linked,
        BigDecimal quantity,
        Long amount,
        Long fee,
        LocalDateTime tradeDate,
        String description,
        /**
         * 결제 계좌 — 지정하면 증권계좌 예수금 대신 이 계좌에서 나가고 들어온다.
         * 예수금을 따로 관리하지 않는 사용자를 위한 길이라, 통장이 마이너스가 되는 건 막지 않는다.
         */
        Long settlementAssetRowId,
        /**
         * 외화 예수금 결제 통화(2-C) — <b>선택</b>, 지금은 "USD" 만. 보내면 원화 예수금이 아니라 같은 계좌의 달러
         * 예수금 줄에서 오가고, {@code amount} · {@code fee}(원화)는 무시된다 — 서버가 {@code fxAmount} ·
         * {@code fxFee} × 환율로 1회 반올림해 정한다. {@code settlementAssetRowId} · OPENING 과 함께면 400(AST_044).
         */
        @Schema(nullable = true, example = "USD")
        String settlementCurrency,
        /** 외화 체결 금액(수수료 제외, 0 초과, 소수는 통화 자릿수까지 — USD 2). */
        @Schema(nullable = true, example = "1234.56")
        BigDecimal fxAmount,
        /** 외화 수수료(0 이상, 선택 — 안 보내면 0). 달러 예수금 줄에서 함께 빠진다. */
        @Schema(nullable = true, example = "1.23")
        BigDecimal fxFee,
        /** 적용 환율(통화 1단위당 원화, 0 초과 · 소수 6자리까지). 안 보내면 달러 예수금 줄의 환율 — 줄도 없으면 400. */
        @Schema(nullable = true, example = "1385.5")
        BigDecimal fxRate
    ) {
        public AssetTradeServiceDto.CreateTradeCommand toCommand(Long userRowId) {
            return new AssetTradeServiceDto.CreateTradeCommand(
                userRowId, assetRowId, tradeType, holdingType, holdingRowId, holdingKey, linked,
                quantity, amount, fee, tradeDate, description, settlementAssetRowId,
                settlementCurrency, fxAmount, fxFee, fxRate);
        }
    }

    public record TradeResponse(
        Long rowId,
        Long assetRowId,
        TradeType tradeType,
        HoldingType holdingType,
        String holdingKey,
        boolean linked,
        /** 소수 정밀도 보존 — 금 3.75g·코인 0.05 개가 숫자로 나가면 자릿수가 흔들린다. */
        @com.fasterxml.jackson.databind.annotation.JsonSerialize(using = com.fasterxml.jackson.databind.ser.std.ToStringSerializer.class)
        @Schema(type = "string", format = "decimal", example = "3.75")
        BigDecimal quantity,
        Long amount,
        Long fee,
        /** 실현손익 (매도 전용). 이익 양수 / 손실 음수. */
        Long realizedPl,
        LocalDateTime tradeDate,
        String description,
        Long settlementAssetRowId,
        /**
         * 종목 마스터 한글명 — 종목코드가 있는 거래(연동 · 종목 검색으로 고른 수동 줄). 코드와 시장은 이 매매의
         * 보유 행(다 팔아 지워진 행 포함)에서 읽고, 보유 행을 모르는 옛 연동 매매는 심볼 우선순위로 찾는다.
         * 코드가 없거나 못 찾으면 null. 미국 종목은 영문이 든 경우가 많다.
         */
        @Schema(nullable = true, example = "삼성전자")
        String nameKr,
        /** 종목 마스터 영문명 — 국내 종목은 대개 null. 로케일에 따라 고르는 건 클라이언트 몫이다. */
        @Schema(nullable = true, example = "SAMSUNG ELECTRONICS")
        String nameEn,
        /** 외화 예수금 결제 통화 — 원화 결제면 null. 이때 amount · fee 는 서버가 환율로 정한 원화다. */
        @Schema(nullable = true, example = "USD")
        String settlementCurrency,
        /** 외화 체결 금액(수수료 제외) — JSON 숫자. 원화 결제면 null. */
        @Schema(nullable = true, example = "1234.56")
        BigDecimal fxAmount,
        /** 외화 수수료 — JSON 숫자. 원화 결제면 null. */
        @Schema(nullable = true, example = "1.23")
        BigDecimal fxFee,
        /** 적용 환율(통화 1단위당 원화) — JSON 숫자. 원화 결제면 null. */
        @Schema(nullable = true, example = "1385.5")
        BigDecimal fxRate,
        /** 시장코드 — 보유 응답의 {@code marketCode} 와 같은 뜻. 모르면 null. */
        @Schema(nullable = true, example = "US")
        String marketCode,
        /**
         * 종목코드 — 보유 응답의 {@code tossSymbol} 과 같은 뜻(연동이면 holdingKey 와 같다). 수동 매매도
         * 보유 행이 코드를 가졌으면 실린다. 없으면 null.
         */
        @Schema(nullable = true, example = "AAPL")
        String tossSymbol,
        /**
         * 이 매매가 가리키는 보유의 사용자 별칭(지워진 보유 포함) — 없으면 null.
         * 표시는 보유와 같은 순서: 별칭 → 언어별 마스터 이름 → holdingKey(수동 이름) → 코드.
         */
        @Schema(nullable = true, example = "내 애플")
        String holdingAlias,
        /** 종목 마스터 거래소 — {@code marketCode} 와 나란히(보유 응답의 {@code exchangeCode} 와 같은 뜻). 못 찾으면 null. */
        @Schema(nullable = true, example = "NASDAQ")
        String exchangeCode
    ) {
        public static TradeResponse from(AssetTradeServiceDto.TradeInfo t) {
            return new TradeResponse(t.rowId(), t.assetRowId(), t.tradeType(), t.holdingType(),
                t.holdingKey(), t.linked(), t.quantity(), t.amount(), t.fee(),
                t.realizedPl(), t.tradeDate(), t.description(), t.settlementAssetRowId(),
                t.nameKr(), t.nameEn(),
                t.settlementCurrency(), t.fxAmount(), t.fxFee(), t.fxRate(),
                t.marketCode(), t.symbol(), t.holdingAlias(), t.exchangeCode());
        }

        public static List<TradeResponse> from(List<AssetTradeServiceDto.TradeInfo> list) {
            return list.stream().map(TradeResponse::from).toList();
        }
    }

    /** 매매 미리보기 응답 — 저장하면 남을 숫자를 서버가 계산해 준다. */
    public record TradePreviewResponse(
        Long soldCost,
        Long realizedPl,
        Long cashDelta,
        Long cashAfter,
        Long fundingAmount,
        /** cashDelta · cashAfter 의 통화(투자 계좌 통화). soldCost · realizedPl 은 원화 */
        String cashCurrency,
        /** fundingAmount 의 통화(결제 계좌 통화). 결제 계좌를 안 골랐으면 null */
        String fundingCurrency,
        /** 외화 결제 통화 — 원화 결제면 null(아래 외화 칸도 전부 null). 외화 결제면 cashDelta=0 */
        String fxCurrency,
        /** 거래 전 외화 예수금 줄 금액(줄이 없으면 0) — JSON 숫자 */
        BigDecimal fxBefore,
        /** 외화 예수금 증감 — 매수 −(금액+수수료), 매도 +(금액−수수료) — JSON 숫자 */
        BigDecimal fxDelta,
        /** 거래 후 외화 예수금 줄 금액 — JSON 숫자 */
        BigDecimal fxAfter,
        /** 서버가 정할 원화 거래대금(수수료 제외). 환율을 모르면 null */
        Long amountKrw,
        /** 서버가 정할 원화 수수료. 환율을 모르면 null */
        Long feeKrw,
        /** 저장하면 외화 예수금 줄이 새로 생긴다 */
        Boolean fxLineCreated,
        /**
         * [userClock] 받아들이는 가장 이른 거래일시 — 자산을 만든 시각(분 단위, 이 시각 자체는 된다).
         * 날짜 선택기의 하한으로 쓴다. 제한이 없으면 null. 자산 응답의 createAt 은 [UTC] 라 이 자리에 못 쓴다.
         */
        LocalDateTime earliestTradeAt
    ) {
        public static TradePreviewResponse from(AssetTradeServiceDto.TradePreview p) {
            return new TradePreviewResponse(
                p.soldCost(), p.realizedPl(), p.cashDelta(), p.cashAfter(), p.fundingAmount(),
                p.cashCurrency(), p.fundingCurrency(),
                p.fxCurrency(), p.fxBefore(), p.fxDelta(), p.fxAfter(), p.amountKrw(), p.feeKrw(),
                p.fxLineCreated(), p.earliestTradeAt());
        }
    }
}
