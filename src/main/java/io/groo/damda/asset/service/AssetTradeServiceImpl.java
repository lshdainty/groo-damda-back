package io.groo.damda.asset.service;

import io.groo.core.time.UserClock;
import io.groo.core.util.MessageResolver;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.domain.AssetTrade;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTradeRepository;
import io.groo.damda.asset.service.dto.AssetServiceDto;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.common.exception.DeskErrorCode;
import io.groo.core.exception.EntityNotFoundException;
import io.groo.core.exception.InvalidValueException;
import io.groo.damda.expense.domain.Expense;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.expense.type.ExpenseType;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 투자 자산의 매수·매도.
 *
 * <p>예수금이 줄고 느는 진짜 사건을 기록한다. 이게 없으면 평가액 갱신을 보고 예수금을 추측해야
 * 하는데, 시세 변동·추가 매수·재등록이 전부 같은 갱신으로 들어와 구분되지 않는다.
 *
 * <p>원가는 이동평균이다. 매수 수수료는 취득원가에 넣고 매도 수수료는 대금에서 뺀다 —
 * 어느 쪽이든 예수금에서 실제로 나간다.
 *
 * <p>거래마다 수량·원가 변동분을 함께 남긴다. 이동평균은 순서에 의존해서, 취소할 때 "그때
 * 원가가 얼마나 빠졌는지" 를 현재 기준으로 다시 계산하면 어긋난다. 변동분을 박아 두면
 * 역적용으로 정확히 되돌아간다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AssetTradeServiceImpl implements AssetTradeService {

    private final AssetTradeRepository tradeRepository;
    private final AssetHoldingRepository holdingRepository;
    private final AssetRepository assetRepository;
    private final UserRepository userRepository;
    private final ExpenseRepository expenseRepository;
    private final AssetBalanceHistoryService balanceHistoryService;
    private final UserClock userClock;
    /** 예수금 충당 이체를 만들고 지운다 — 매수 한 건이 이체+매수 두 기록이 된다. */
    private final AssetService assetService;
    /** 매매로 새로 생기는 보유에 시장코드를 채운다 — 모호한 심볼은 비워 둔다. */
    private final StockMasterResolver stockMasterResolver;
    /** "자산을 만든 시각보다 이른 매매" 문구에 만든 시각을 넣는다 — 요청 Locale 의 번들로. */
    private final MessageResolver messageResolver;

    /** 자동 생성 이체의 메모 — 사용자가 직접 만든 이체와 구분된다. */
    private static final String SETTLEMENT_TRANSFER_DESC = "예수금 입금 (매수)";
    /** 안내 문구 속 자산 생성 시각 — INIT 앵커가 분 단위라 분까지. */
    private static final DateTimeFormatter CREATED_AT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @Override
    @Transactional
    public AssetTradeServiceDto.TradeInfo createTrade(AssetTradeServiceDto.CreateTradeCommand command) {
        User user = userRepository.findById(command.userRowId())
            .orElseThrow(() -> new EntityNotFoundException(DeskErrorCode.USER_NOT_FOUND));
        Asset asset = findInvestmentAsset(command.assetRowId(), command.userRowId());

        TradeType type = command.tradeType();
        // 외화 예수금 줄은 종목이 아니다 — 사고팔 대상으로 오면 끊는다.
        if (command.holdingType() == HoldingType.CASH_FX) {
            throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_FX_LINE_NOT_TRADABLE);
        }
        LocalDateTime tradeAt = resolveTradeAt(command);
        requireNotBeforeAssetCreated(earliestTradeAt(asset, type), tradeAt);
        BigDecimal quantity = command.quantity();
        if (quantity == null || quantity.signum() <= 0) {
            throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_INVALID_QUANTITY);
        }
        // 달러 결제(2-C)면 원화 대금 · 수수료를 서버가 외화 × 환율로 정한다 — 요청의 원화 칸은 보지 않는다.
        FxSettlement fx = command.fxSettled() ? resolveFxSettlement(asset, command, true) : null;
        long amount = fx != null ? fx.amountKrw() : (command.amount() != null ? command.amount() : 0L);
        long fee = fx != null ? fx.feeKrw() : (command.fee() != null ? command.fee() : 0L);
        if (amount <= 0 || fee < 0) {
            throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_INVALID_AMOUNT);
        }

        // 종목 식별자도 보유 편집과 같은 규칙으로 다듬는다 — 연동은 대문자·앞뒤공백 제거, 미연동은 trim.
        // 안 다듬으면 "aapl" 매수가 기존 "AAPL" 보유를 못 찾아 같은 종목이 새 행으로 생기고,
        // DB 유일성(콜레이션이 대소문자를 안 가린다)에 걸려 매수 자체가 실패한다.
        String holdingKey = normalizeHoldingKey(command.linked(), command.holdingKey());

        AssetHolding holding = findHolding(asset.getRowId(), command.holdingRowId(), holdingKey);
        BigDecimal quantityDelta;
        long costDelta;
        Long realized = null;

        if (type == TradeType.SELL) {
            if (holding == null) {
                throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_HOLDING_NOT_FOUND);
            }
            BigDecimal held = holding.getQuantity() != null ? holding.getQuantity() : BigDecimal.ZERO;
            if (held.compareTo(quantity) < 0) {
                throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_INSUFFICIENT_QUANTITY);
            }
            // 판 만큼의 원가 = 총원가 × (판 수량 / 보유 수량). 평단가를 따로 들면 반올림이 쌓인다.
            long soldCost = proportionalCost(holding.getTotalCost(), quantity, held);
            quantityDelta = quantity.negate();
            costDelta = -soldCost;
            realized = (amount - fee) - soldCost;
        } else {
            // 매수·기초보유 — 취득원가에 수수료를 포함한다.
            quantityDelta = quantity;
            costDelta = amount + fee;
        }

        // 예수금 증감은 자산 통화다 — 원화 대금을 외화 계좌 환율로 나눈다(원화 계좌는 그대로).
        // 달러 결제면 원화 예수금은 움직이지 않는다(0) — 돈은 외화 예수금 줄에서 오간다.
        long cashDelta = fx != null ? 0L : AssetTrade.cashDeltaOf(asset, type, amount, fee);
        // 결제 계좌는 매수에만 쓴다 — 매도 대금은 예수금에 남기고 사용자가 이체로 관리한다
        // (팔았다고 통장으로 자동 이체되지는 않는다).
        Asset settlement = type == TradeType.BUY
            ? resolveSettlementAsset(command.settlementAssetRowId(), command.userRowId())
            : null;
        // 예수금이 모자라도 막지 않는다 — 이건 기록용 앱이다. 입금을 안 적고 매수만 적는
        // 사용자가 있고, 마이너스 통장처럼 음수로 쌓이는 게 정상이다.

        AssetTrade trade = AssetTrade.create(user, asset, settlement, type,
            command.holdingType() != null ? command.holdingType() : HoldingType.STOCK,
            holdingKey,
            Boolean.TRUE.equals(command.linked()) ? YNType.Y : YNType.N,
            quantity, amount, fee, quantityDelta, costDelta, tradeAt,
            command.description());
        if (fx != null) {
            trade.settleInFx(fx.currency(), fx.fxAmount(), fx.fxFee(), fx.rate());
        }
        tradeRepository.save(trade);

        // 외화 예수금 줄 — 없으면 이 매매의 환율로 0 에서 만들고(마이너스로 시작해도 막지 않는다) 증감을 더한다.
        // 줄의 환율은 바꾸지 않는다 — 줄의 환율은 평가용 설정이고, 바꾸면 취소로 되돌릴 수 없다.
        if (fx != null) {
            AssetHolding line = fx.line() != null ? fx.line() : createFxLine(asset, fx.currency(), fx.rate());
            line.applyFxDelta(trade.fxDeltaOf());
        }

        // 손으로 넣은 평가액은 매매 순서를 탄다(매수 더하기 · 매도 비율) — 과거 날짜로 끼면 그 자리에서 다시 맞추려고 넣기 전 값을 쥔다
        ValuationPoint valuationBefore = ValuationPoint.of(holding);
        // 매도는 보유를 0 으로 만들 수 있다 — 취소할 때 되살릴 기초 몫을 팔기 전에 쥔다.
        List<AssetTrade> sequence = type == TradeType.SELL && holding.getRowId() != null
            ? inReplayOrder(rowTrades(holding, holdingKey), trade) : List.of();
        Opening opening = sequence.isEmpty() ? null : openingOf(holding, without(sequence, trade));
        AssetHolding applied = applyToHolding(asset, command, holdingKey, holding, quantityDelta, costDelta);
        // 이 거래가 어느 보유를 건드렸는지 id 로 남긴다 — 이름이 바뀌어도 안 끊긴다.
        if (applied != null && applied.getRowId() != null) {
            trade.linkHolding(applied.getRowId());
        }

        // 증권계좌는 예수금이 있어야 주식을 산다 — 결제 계좌를 골랐으면 통장에서 주식이
        // 바로 사지는 게 아니라 두 단계로 나뉜다.
        //   ① 이체  통장 → 예수금 (모자란 만큼만)
        //   ② 매수  예수금 → 보유
        // 예수금이 충분하면 ①이 생기지 않는다. 이 이체는 앱이 매수 때문에 만든 것이라
        // 거래를 취소하면 함께 지운다(카드 결제의 card_billing ↔ 이체와 같은 구조).
        if (settlement != null) {
            // 부족분은 예수금과 같은 자산 통화로 잰다(cashNow · cashDelta 모두 자산 통화).
            long cashNow = balanceHistoryService.balanceAt(asset, trade.getTradeDate()).cash();
            long shortfall = -cashDelta - cashNow;
            if (shortfall > 0) {
                AssetServiceDto.TransferInfo funding = assetService.createTransfer(
                    settlementFundingCommand(command.userRowId(), settlement, asset,
                        shortfall, trade.getTradeDate()));
                trade.linkSettlementTransfer(funding.rowId());
            }
        }
        // 예수금 flow — 평가금액은 시세×수량으로 따로 산정되므로 건드리지 않는다.
        // 기초 보유는 돈이 오간 적이 없어 이력을 남기지 않는다.
        if (cashDelta != 0L) {
            balanceHistoryService.recordTrade(
                trade.cashAsset(), trade.getRowId(), cashDelta, trade.getTradeDate());
        }

        if (realized != null && realized != 0L) {
            Expense pl = createRealizedExpense(user, asset, trade, realized);
            trade.recordRealized(realized, pl.getRowId());
        } else if (realized != null) {
            trade.recordRealized(0L, null);
        }

        // 과거 날짜 거래를 뒤늦게 넣으면 그 뒤 매도들의 원가·손익이 달라진다 — 맨 뒤에
        // 붙은 게 아니면 그 종목을 다시 쌓는다(맨 뒤면 방금 계산한 값이 이미 맞다).
        if (opening != null && sellsOut(opening.quantity(), sequence)) {
            settle(asset, holding, opening, sequence);
        } else if (isBackdated(asset, trade)) {
            replayHolding(asset, trade.getHoldingRowId(), holdingKey);
            revalueAt(asset, trade, holdingKey, valuationBefore, true);
        }
        // 보유가 확정된 뒤에 평가금액을 맞춘다 — 안 하면 예수금만 빠지고 산 물건 값이
        // 어디에도 안 잡혀 순자산이 매수금액만큼 증발한다.
        syncValuationForTrade(asset, trade.getTradeDate(), userClock.now(command.userRowId()));

        log.info("투자 거래 등록: assetId={}, type={}, key={}, qty={}, amount={}, realized={}",
            asset.getRowId(), type, holdingKey, quantity, amount, realized);
        return withMasterNames(asset.getRowId(), List.of(trade)).get(0);
    }

    @Override
    @Transactional
    public void deleteTrade(Long tradeRowId, Long userRowId) {
        AssetTrade trade = tradeRepository.findById(tradeRowId)
            .filter(t -> t.getIsDeleted() == YNType.N)
            .orElseThrow(() -> new EntityNotFoundException(DeskErrorCode.ASSET_TRADE_NOT_FOUND));
        if (!Objects.equals(trade.getUser().getRowId(), userRowId)) {
            throw new InvalidValueException(DeskErrorCode.ASSET_ACCESS_DENIED);
        }

        Asset asset = trade.getAsset();
        // 지운 자산의 매매는 취소하지 않는다(결정 E 보강) — 취소가 보유 · 외화 예수금 줄을 되살리고 평가 앵커까지
        // 찍어, 지운 자산에 활성 보유가 다시 매달린다. 매매 기록은 자산을 지울 때 일부러 남긴 것이다.
        requireNotDeleted(asset);
        // 달러 결제 매매면 외화 예수금 줄을 정확히 되돌린다 — 저장해 둔 외화 금액 · 수수료로(원화에서 역산하지 않는다).
        // 줄을 지운 뒤 취소하면 그 매매의 환율로 줄을 다시 만든다. 0 이 돼도 줄은 지우지 않는다.
        if (trade.isFxSettled()) {
            AssetHolding line = findFxLine(asset.getRowId(), trade.getSettlementCurrency());
            if (line == null) {
                line = createFxLine(asset, trade.getSettlementCurrency(), trade.getSettlementFxRate());
            }
            line.applyFxDelta(trade.fxDeltaOf().negate());
        }
        AssetHolding holding = findHolding(asset.getRowId(), trade.getHoldingRowId(), trade.getHoldingKey());
        ValuationPoint valuationBefore = ValuationPoint.of(holding);
        // 다 판 매도가 끼어 있으면 부호를 뒤집는 것으로는 못 되돌린다(평가에 0 을 곱했다) — 기초 몫에서 다시 쌓는다.
        Resettle resettle = resettleFor(asset, trade, holding);
        if (resettle != null) {
            log.debug("다 판 매도를 지나는 취소 — 기초 몫부터 다시 쌓는다: tradeId={}", tradeRowId);
        } else if (holding != null) {
            // 남겨 둔 변동분을 부호만 뒤집어 되돌린다 — 현재 원가로 다시 계산하면 어긋난다.
            holding.applyTrade(trade.getQuantityDelta().negate(), -trade.getCostDelta(),
                trade.getTradeType() == TradeType.SELL);
            if (holding.getQuantity() == null || holding.getQuantity().signum() <= 0) {
                holding.deleteHolding();
            }
        } else if (trade.getQuantityDelta().signum() < 0) {
            // 전량 매도로 사라졌던 보유를 되살린다. 매매에는 이름 키와 linked 만 남아 있어 그것만으로 만들면
            // 수동 줄의 종목코드 · 별칭이 사라진다 — 지워진 원래 보유 행이 있으면 그 값을 잇는다.
            AssetHolding origin = deletedOrigin(asset, trade.getHoldingRowId());
            boolean linked = trade.getLinked() == YNType.Y;
            boolean originMarketKnown = linked && origin != null && origin.getMarketCode() != null
                && trade.getHoldingKey() != null && trade.getHoldingKey().equalsIgnoreCase(origin.getSymbol());
            AssetHolding revived = AssetHolding.create(asset, trade.getHoldingType(),
                trade.getLinked(),
                linked && !originMarketKnown
                    ? stockMasterResolver.confirmMarketCode(null, trade.getHoldingKey()) : null,
                linked ? trade.getHoldingKey() : null,
                trade.getQuantityDelta().negate(),
                linked ? null : trade.getHoldingKey(),
                null, -trade.getCostDelta(), 0);
            revived.inheritIdentity(origin);
            holdingRepository.save(revived);
        }

        balanceHistoryService.removeTrade(trade.getRowId());
        // 예수금 충당 이체도 함께 지운다 — 사용자가 만든 게 아니라 이 매수 때문에 앱이
        // 만든 것이라, 매수가 사라지면 존재 이유가 없다. 안 지우면 "통장에서 빼서 예수금에
        // 넣어 둔" 상태로 남아 매수 전으로 안 돌아간다.
        if (trade.getSettlementTransferRowId() != null) {
            assetService.deleteTransfer(trade.getSettlementTransferRowId(), userRowId);
        }
        if (trade.getRealizedExpenseRowId() != null) {
            // soft delete 로 지운다 — 다른 모든 거래가 그렇고, 물리 삭제하면 그 행에
            // 달아 둔 카테고리·분할까지 흔적 없이 사라진다.
            expenseRepository.findById(trade.getRealizedExpenseRowId())
                .ifPresent(Expense::deleteExpense);
        }
        trade.deleteTrade();
        // 이동평균은 순서에 의존한다 — 중간 거래를 지우면 그 뒤 매도들의 원가·손익이 달라진다.
        // 그 종목만 처음부터 다시 쌓아 맞춘다.
        if (resettle != null) {
            settle(asset, resettle.row(), resettle.opening(), resettle.trades());
        } else {
            replayHolding(asset, trade.getHoldingRowId(), trade.getHoldingKey());
            // 손으로 넣은 평가액도 그 매매의 자리에서 빼낸다 — 끝에서 거꾸로 되돌리면 뒤 매매와 순서가 섞여 평가가 샌다.
            revalueAt(asset, trade, trade.getHoldingKey(), valuationBefore, false);
        }
        // 생성과 같은 규칙 — 매매 시각의 앵커(생성 때 찍은, 이 매매가 든 값)를 덮고, 지금보다 이르면 지금에도.
        syncValuationForTrade(asset, trade.getTradeDate(), userClock.now(userRowId));
        log.info("투자 거래 취소: tradeId={}, assetId={}", tradeRowId, asset.getRowId());
    }

    @Override
    public List<AssetTradeServiceDto.TradeInfo> getTrades(Long assetRowId, Long userRowId) {
        findInvestmentAsset(assetRowId, userRowId);
        return withMasterNames(assetRowId, tradeRepository.findActiveByAsset(assetRowId, YNType.N));
    }

    /**
     * 거래 목록에 종목 정체(시장코드 · 종목코드 · 별칭)와 마스터의 한글 · 영문명을 붙인다 —
     * 거래 수와 무관하게 <b>질의 2회</b>(보유 1 · 마스터 1, 거래가 없으면 0 · 코드가 하나도 없으면 마스터 0).
     *
     * <p>거래에는 시장코드도, 수동 거래엔 종목코드도 없다. 그래서 거래의 보유 행 아이디(holding_row_id)로
     * <b>지워진 행까지</b> 읽어 그 행의 코드 · 시장 · 별칭을 쓴다 — 다 판 종목도 이름이 언어를 따른다.
     * <ul>
     *   <li>연동 거래 — 종목코드는 holdingKey. 시장은 그 보유 행(같은 코드일 때) → 같은 코드의 활성 연동 행 →
     *       미지정({@link StockMasterResolver} 우선순위).</li>
     *   <li>수동 거래 — 종목코드 · 시장은 그 보유 행의 값. 보유 행 아이디가 없는 옛 거래는 같은 이름의 활성 행.</li>
     * </ul>
     */
    private List<AssetTradeServiceDto.TradeInfo> withMasterNames(Long assetRowId, List<AssetTrade> trades) {
        List<AssetTradeServiceDto.TradeInfo> infos = trades.stream()
            .map(AssetTradeServiceDto.TradeInfo::from)
            .toList();
        if (infos.isEmpty()) {
            return infos;
        }
        Map<Long, AssetHolding> byRow = new java.util.HashMap<>();
        Map<String, String> marketBySymbol = new java.util.HashMap<>();
        Map<String, AssetHolding> activeByManualName = new java.util.HashMap<>();
        for (AssetHolding h : holdingRepository.findAllByAssetIncludingDeleted(assetRowId)) {
            if (h.isFxCash()) {
                continue;
            }
            byRow.put(h.getRowId(), h);
            if (h.getIsDeleted() != YNType.N) {
                continue;
            }
            if (h.getSymbol() != null && h.getMarketCode() != null) {
                marketBySymbol.putIfAbsent(AssetHolding.normalizeKey(h.getSymbol()), h.getMarketCode());
            }
            if (!h.isLinked() && h.getHoldingName() != null) {
                activeByManualName.putIfAbsent(AssetHolding.normalizeKey(h.getHoldingName()), h);
            }
        }

        List<AssetTradeServiceDto.TradeInfo> withHolding = new ArrayList<>(infos.size());
        List<StockMasterResolver.MarketSymbol> keys = new ArrayList<>(infos.size());
        for (int i = 0; i < infos.size(); i++) {
            AssetTradeServiceDto.TradeInfo t = infos.get(i);
            AssetHolding h = trades.get(i).getHoldingRowId() != null ? byRow.get(trades.get(i).getHoldingRowId()) : null;
            String symbol;
            String market = null;
            if (t.linked()) {
                symbol = t.holdingKey() == null || t.holdingKey().isBlank() ? null : t.holdingKey();
                if (symbol != null && h != null && symbol.equalsIgnoreCase(h.getSymbol())) {
                    market = h.getMarketCode();
                }
                if (symbol != null && market == null) {
                    market = marketBySymbol.get(AssetHolding.normalizeKey(symbol));
                }
            } else {
                if (h == null && t.holdingKey() != null) {
                    h = activeByManualName.get(AssetHolding.normalizeKey(t.holdingKey()));
                }
                symbol = h != null ? h.getSymbol() : null;
                market = h != null ? h.getMarketCode() : null;
            }
            withHolding.add(t.withHolding(market, symbol, h != null ? h.getHoldingAlias() : null));
            keys.add(symbol == null ? null : new StockMasterResolver.MarketSymbol(market, symbol));
        }
        List<StockMasterResolver.MarketSymbol> distinct = keys.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return withHolding;
        }
        Map<StockMasterResolver.MarketSymbol, StockMaster> masters = stockMasterResolver.resolveAll(distinct);
        if (masters == null || masters.isEmpty()) {
            return withHolding;
        }
        List<AssetTradeServiceDto.TradeInfo> named = new ArrayList<>(infos.size());
        for (int i = 0; i < withHolding.size(); i++) {
            StockMaster m = keys.get(i) == null ? null : masters.get(keys.get(i));
            named.add(m == null ? withHolding.get(i) : withHolding.get(i).withNames(m.getNameKr(), m.getNameEn(), m.getExchangeCode()));
        }
        return named;
    }


    /**
     * 한 종목의 거래를 처음부터 다시 쌓아 수량·원가·실현손익을 맞춘다.
     *
     * <p>이동평균은 순서에 의존한다. 앞선 매수를 지우거나 과거 날짜 거래를 뒤늦게 넣으면
     * 그 뒤 매도들의 "판 만큼의 원가" 가 달라지는데, 각 거래에 박아 둔 변동분은 그때의
     * 값이라 그대로 두면 어긋난다. 그래서 그 종목만 시간순으로 다시 굴린다.
     *
     * <p>재계산 단위는 <b>(자산, 종목)</b> 하나다 — 다른 계좌·다른 종목은 건드리지 않는다.
     * 매도에 딸린 손익 거래(expense)도 새 값으로 갱신한다.
     *
     * <p>예수금은 건드리지 않는다. flow 의 단순 합이라 순서와 무관하게 이미 맞다.
     */
    private void replayHolding(Asset asset, Long holdingRowId, String holdingKey) {
        List<AssetTrade> trades = tradeRepository.findForReplay(asset.getRowId(), holdingRowId, holdingKey);
        if (trades.isEmpty()) {
            return;
        }
        // 매매 기록으로 설명되지 않는 몫 — 자산 편집 폼으로 담은 보유다. 매매가 없으니 다시
        // 쌓을 것도 없고, 0 부터 쌓으면 과거 날짜 매매·매매 취소 한 번에 그 수량·원가가
        // 사라졌다(QA 30 5). 지금 보유에서 저장된 변동분 합을 빼면 그 몫이 남는다 —
        // applyTrade·replaceDeltas 가 늘 "보유 = 기초 + 변동분 합" 을 지킨다. 맨 앞에 두고 쌓는다.
        AssetHolding before = findHolding(asset.getRowId(), holdingRowId, holdingKey);
        BigDecimal quantity = BigDecimal.ZERO;
        long totalCost = 0L;
        if (before != null) {
            BigDecimal tradedQty = BigDecimal.ZERO;
            long tradedCost = 0L;
            for (AssetTrade t : trades) {
                if (t.getQuantityDelta() != null) tradedQty = tradedQty.add(t.getQuantityDelta());
                if (t.getCostDelta() != null) tradedCost += t.getCostDelta();
            }
            BigDecimal held = before.getQuantity() != null ? before.getQuantity() : BigDecimal.ZERO;
            long heldCost = before.getTotalCost() != null ? before.getTotalCost() : 0L;
            quantity = held.subtract(tradedQty).max(BigDecimal.ZERO);
            totalCost = quantity.signum() > 0 ? Math.max(0L, heldCost - tradedCost) : 0L;
        }

        for (AssetTrade t : trades) {
            if (t.getTradeType() == TradeType.SELL) {
                BigDecimal sellQty = t.getQuantity();
                long soldCost = proportionalCost(totalCost, sellQty, quantity);
                long realized = (t.getAmount() - t.getFee()) - soldCost;
                t.replaceDeltas(sellQty.negate(), -soldCost, realized);
                quantity = quantity.subtract(sellQty);
                totalCost = Math.max(0L, totalCost - soldCost);
                syncRealizedExpense(t, realized);
            } else {
                long cost = t.getAmount() + t.getFee();
                t.replaceDeltas(t.getQuantity(), cost, null);
                quantity = quantity.add(t.getQuantity());
                totalCost += cost;
            }
        }

        // 보유도 다시 쌓은 값으로 맞춘다 — 거래가 진실이고 보유는 그 결과다.
        AssetHolding holding = findHolding(asset.getRowId(), holdingRowId, holdingKey);
        if (holding != null) {
            if (quantity.signum() <= 0) {
                holding.deleteHolding();
            } else {
                // 손으로 넣은 평가액도 수량 변화만큼 따라가야 한다 — 다시 쌓아 수량이
                // 달라졌는데 평가액만 옛 값이면 순자산이 그만큼 어긋난다.
                holding.adjust(quantity,
                    scaleValuation(holding.getHoldingValue(), holding.getQuantity(), quantity),
                    totalCost);
            }
        }
    }

    /**
     * 매매 하나가 생기거나(생성) 사라진(취소) 뒤 평가(HOLDING) 앵커를 맞춘다 — 두 경로가 같은 규칙을 쓴다.
     *
     * <ol>
     *   <li><b>매매 시각</b>에 찍는다 — 그 시각부터 보유가 바뀌었다. 취소면 생성 때 이 시각에 찍은(이 매매가 든)
     *       앵커를 같은 시각의 새 앵커가 덮는다(같은 시각이면 row_id 큰 쪽이 이긴다).</li>
     *   <li>매매 시각이 <b>지금과 다르면 지금에도</b> 찍는다. 평가는 "기준시각 이하 마지막 앵커" 라, 매매 시각과
     *       지금 사이에 찍힌 앵커(자산 편집 · 16시 스냅샷 · 다른 매매)가 있으면 ① 은 지금 평가에서 가려진다.</li>
     * </ol>
     *
     * <p>② 의 판정은 <b>시각</b>이다. 날짜로 보면(지난 날짜만) "오늘이지만 지금보다 이른 시각" 이 빠져,
     * 17:26 에 자산을 편집한 뒤 같은 날 10:00 매매를 적으면 지금 평가가 편집 때 값으로 남았다(QA 2026-12-03).
     * "그 사이에 앵커가 있을 때만" 으로 좁히지 않는다 — 앵커가 없으면 지금 찍는 값이 ① 과 같아 어떤 조회에도
     * 차이가 없고, 좁히려면 무엇이 앵커인지(INIT · MANUAL · VALUATION, 채널)를 집계 SQL 과 따로 한 벌 더 들어야
     * 한다. 그 두 벌이 어긋나는 순간 이 결함이 조용히 되살아난다.
     *
     * <p>생성은 지금 뒤 매매를 받지 않아({@link #resolveTradeAt}) 매매 시각이 늘 지금 이하다. 지금 뒤 매매는
     * 규칙 전에 저장된 것뿐이고, 그 둘을 위해 두 가지를 더 한다(QA 12-30 1번).
     * <ul>
     *   <li>매매 시각이 지금보다 늦어도(그런 매매의 <b>취소</b>) 지금에 찍는다. 안 찍으면 그 사이 다른 매매가 지금에
     *       찍어 둔 앵커(취소한 매매가 든 값)가 남아, 둘 다 취소해도 순자산이 그만큼 부푼 채 남았다.</li>
     *   <li>지금 뒤에 찍힌 평가 앵커(그 매매가 생성 때 찍은 것)를 지금 보유로 다시 찍는다. 안 하면 그 시각이 오는
     *       순간 평가가 그 뒤 적은 매매를 빼먹은 옛 값으로 돌아간다. 지금 뒤 매매가 하나도 없으면 지금 보유가 곧
     *       그 시각의 보유다.</li>
     * </ul>
     *
     * @param tradeAt [userClock] 매매 시각
     * @param now     [userClock] 지금 — {@link UserClock} 으로 잰 벽시계. DB NOW() 와 비교하지 않는다.
     */
    private void syncValuationForTrade(Asset asset, LocalDateTime tradeAt, LocalDateTime now) {
        long total = currentHoldingValuation(asset);
        balanceHistoryService.recordValuation(asset, total, tradeAt);
        if (now == null) {
            return;
        }
        if (!tradeAt.isEqual(now)) {
            balanceHistoryService.recordValuation(asset, total, now);
        }
        for (LocalDateTime later : balanceHistoryService.valuationAnchorTimesAfter(asset, now)) {
            if (!later.isEqual(tradeAt)) {
                balanceHistoryService.recordValuation(asset, total, later);
            }
        }
    }

    /**
     * 지금 보유의 평가 합 — 보유 평가금액(HOLDING 채널) 앵커에 찍을 값.
     *
     * <p>이게 없으면 매수할 때 예수금만 빠지고 산 물건의 값이 어디에도 안 잡혀 <b>순자산이
     * 매수금액만큼 증발</b>한다. 매도는 반대로 부풀어 오른다. 돈이 자산 안에서 자리만 옮긴
     * 것이므로 순자산은 그대로여야 한다.
     *
     * <p>값은 <b>평가액이 있으면 그것, 없으면 취득원가</b>다. 미연동 종목은 시세를 모르니
     * 산 값이 곧 현재 값이고, 사용자가 시세를 알게 되면 손으로 고친다. 연동 종목은 토스
     * 스냅샷이 다음 갱신 때 이 값을 덮어쓴다.
     */
    private long currentHoldingValuation(Asset asset) {
        return holdingRepository.findActiveByAsset(asset.getRowId()).stream()
            .mapToLong(h -> {
                if (h.getHoldingValue() != null) {
                    return h.getHoldingValue();
                }
                return h.getTotalCost() != null ? h.getTotalCost() : 0L;
            })
            .sum();
    }

    /** 수량이 바뀐 비율만큼 평가액을 옮긴다. 평가액이 없으면(연동·미입력) 그대로 둔다. */
    private static Long scaleValuation(Long valuation, BigDecimal before, BigDecimal after) {
        if (valuation == null) {
            return null;
        }
        if (before == null || before.signum() <= 0 || after.signum() <= 0) {
            return 0L;
        }
        return BigDecimal.valueOf(valuation)
            .multiply(after)
            .divide(before, 0, RoundingMode.HALF_UP)
            .longValue();
    }

    /** 재계산으로 손익이 바뀌면 딸린 거래도 따라간다 — 0 이 되면 지우고, 없다가 생기면 만든다. */
    private void syncRealizedExpense(AssetTrade trade, long realized) {
        Long expenseRowId = trade.getRealizedExpenseRowId();
        if (realized == 0L) {
            if (expenseRowId != null) {
                expenseRepository.findById(expenseRowId).ifPresent(Expense::deleteExpense);
                trade.recordRealized(0L, null);
            }
            return;
        }
        if (expenseRowId != null) {
            Expense pl = expenseRepository.findById(expenseRowId).orElse(null);
            if (pl != null) {
                pl.updateExpense(null, trade.getAsset(),
                    realized > 0 ? ExpenseType.INCOME : ExpenseType.EXPENSE,
                    Math.abs(realized), trade.getHoldingKey(), trade.getTradeDate(),
                    null, "TRADE", null, null, null, null);
                trade.recordRealized(realized, expenseRowId);
                return;
            }
        }
        Expense created = createRealizedExpense(trade.getUser(), trade.getAsset(), trade, realized);
        trade.recordRealized(realized, created.getRowId());
    }

    /** 방금 넣은 거래가 그 종목의 마지막이 아니면 소급 입력이다. */
    /** 평가액을 손으로 넣은 보유의 그때 평가액 · 수량 — 평가액이 없으면(연동 · 미입력) null. */
    private record ValuationPoint(long value, BigDecimal quantity) {
        static ValuationPoint of(AssetHolding holding) {
            return holding == null || holding.getHoldingValue() == null ? null
                : new ValuationPoint(holding.getHoldingValue(),
                    holding.getQuantity() != null ? holding.getQuantity() : BigDecimal.ZERO);
        }
    }

    /**
     * 손으로 넣은 평가액을 매매 <b>그 자리</b>에서 넣거나 빼고 다시 맞춘다 — 넣기(과거 날짜 매매) · 지우기(취소) 모두.
     *
     * <p>평가액은 매수면 치른 값을 더하고 매도면 판 비율을 곱한다({@link AssetHolding#applyTrade}). 더하기와 곱하기는
     * 순서를 바꾸면 값이 달라서, 매매를 끝에서 거꾸로 되돌리면 그 뒤 매매와 순서가 섞인다. QA(12-30, dev): 평가액 123,456 인
     * 직접 입력 종목에 매수 → 매도 → 매수를 적고 가운데 매도부터 취소하면, 셋 다 취소해도 평가가 122,872 로 남아 순자산이
     * 그만큼 줄었다(#499 전 코드에서도 같다). 그래서 그 뒤 매매를 거꾸로 되감고 → 이 매매를 넣거나 빼고 → 뒤 매매를 다시 적용한다.
     * 끝에서 한 번만 반올림한다. 맨 뒤 매매면 되감을 것이 없어 지금과 같다.
     *
     * <p>다 판 매도를 지나는 매매는 여기로 오지 않는다 — 기초 몫에서 다시 쌓는다({@link #settle}). 보유 행 아이디가 없는
     * 옛 매매로 그런 길을 만나면 앞 값을 알 수 없어 손대지 않는다.
     */
    private void revalueAt(Asset asset, AssetTrade changed, String holdingKey, ValuationPoint before, boolean insert) {
        if (before == null) {
            return;
        }
        AssetHolding holding = findHolding(asset.getRowId(), changed.getHoldingRowId(), holdingKey);
        if (holding == null || holding.getHoldingValue() == null) {
            return;
        }
        List<AssetTrade> later = tradeRepository.findForReplay(asset.getRowId(), changed.getHoldingRowId(), holdingKey)
            .stream()
            .filter(t -> !t.getRowId().equals(changed.getRowId()) && isAfterInReplay(t, changed))
            .toList();
        Long value = revalue(before, later, changed, insert);
        if (value != null) {
            holding.adjust(holding.getQuantity(), value, holding.getTotalCost());
        }
    }

    /** 다시 쌓는 순서(시각 → row_id)로 {@code t} 가 {@code ref} 보다 뒤인가 — {@code findForReplay} 정렬과 같다. */
    private static boolean isAfterInReplay(AssetTrade t, AssetTrade ref) {
        int byTime = t.getTradeDate().compareTo(ref.getTradeDate());
        return byTime != 0 ? byTime > 0 : t.getRowId() > ref.getRowId();
    }

    /**
     * {@link #revalueAt} 의 계산 — 바꾸기 전 평가 · 수량에서 뒤 매매를 되감고, 이 매매를 넣거나 빼고, 뒤 매매를 다시 적용한다.
     *
     * @return 다시 맞춘 평가액(0 아래면 0). 되감을 수 없으면 null
     */
    private static Long revalue(ValuationPoint before, List<AssetTrade> later, AssetTrade changed, boolean insert) {
        BigDecimal[] vq = {BigDecimal.valueOf(before.value()), before.quantity()};
        for (int i = later.size() - 1; i >= 0; i--) {
            if (!undoValuation(vq, later.get(i))) {
                return null;
            }
        }
        if (insert) {
            applyValuation(vq, changed);
        } else if (!undoValuation(vq, changed)) {
            return null;
        }
        for (AssetTrade t : later) {
            applyValuation(vq, t);
        }
        return Math.max(0L, vq[0].setScale(0, RoundingMode.HALF_UP).longValue());
    }

    private static final java.math.MathContext VALUATION_MATH = java.math.MathContext.DECIMAL128;

    /** 매매 하나를 평가에 적용 — 매수 · 기초 보유는 치른 값(대금 + 수수료)을 더하고, 매도는 남는 비율을 곱한다(다 팔면 0). */
    private static void applyValuation(BigDecimal[] vq, AssetTrade t) {
        BigDecimal q = vq[1];
        if (t.getTradeType() == TradeType.SELL) {
            BigDecimal after = q.subtract(t.getQuantity());
            vq[0] = q.signum() <= 0 || after.signum() <= 0 ? BigDecimal.ZERO
                : vq[0].multiply(after).divide(q, VALUATION_MATH);
            vq[1] = after;
        } else {
            vq[0] = vq[0].add(BigDecimal.valueOf(t.getAmount() + t.getFee()));
            vq[1] = q.add(t.getQuantity());
        }
    }

    /** {@link #applyValuation} 의 역 — 다 판 매도(남은 수량 0)는 그 앞 평가를 알 수 없어 false. */
    private static boolean undoValuation(BigDecimal[] vq, AssetTrade t) {
        BigDecimal q = vq[1];
        if (t.getTradeType() == TradeType.SELL) {
            if (q.signum() <= 0) {
                return false;
            }
            BigDecimal before = q.add(t.getQuantity());
            vq[0] = vq[0].multiply(before).divide(q, VALUATION_MATH);
            vq[1] = before;
        } else {
            vq[0] = vq[0].subtract(BigDecimal.valueOf(t.getAmount() + t.getFee()));
            vq[1] = q.subtract(t.getQuantity());
        }
        return true;
    }

    // === 다 판 매도를 지나는 다시 쌓기 =============================================

    /**
     * 기초 몫 — 매매 기록으로 설명되지 않는 보유(편집 폼으로 담은 것). 매매를 하나도 안 했을 때의 보유다.
     *
     * @param value 손으로 넣은 평가액의 기초 몫(매매로만 쌓인 종목은 0 아래일 수 있다). 평가액이 없거나 알 수 없으면 null
     */
    private record Opening(BigDecimal quantity, long cost, BigDecimal value) {
        BigDecimal valueOrCost() {
            return value != null ? value : BigDecimal.valueOf(cost);
        }

        Long roundedValue() {
            return value == null ? null : value.setScale(0, RoundingMode.HALF_UP).longValue();
        }
    }

    /** 취소를 기초 몫에서 다시 쌓을 때의 재료 — 결과를 담을 행 · 기초 몫 · 남는 매매(시간순). */
    private record Resettle(AssetHolding row, Opening opening, List<AssetTrade> trades) {}

    /**
     * 이 취소를 기초 몫에서 다시 쌓아야 하는지 — 다 팔린 구간에 걸리면 그 재료를, 아니면 null(지금 길).
     *
     * <ul>
     *   <li>매매의 보유가 <b>다 팔려 지워졌다</b> — 전량 매도의 취소, 그 앞 매매를 먼저 취소하는 것. 그 뒤 다시 사서 활성
     *       행이 따로 있고, 취소해서 지워진 행에 남는 것이 생기면 두 행을 먼저 만든 행으로 합친다(활성 행은 종목당 하나다).</li>
     *   <li>활성 보유지만 이 매매를 빼면 가운데 어떤 매도가 <b>보유를 0 이하</b>로 만든다.</li>
     * </ul>
     */
    private Resettle resettleFor(Asset asset, AssetTrade trade, AssetHolding active) {
        if (trade.getHoldingRowId() == null) {
            return null; // 보유 행 아이디가 없는 옛 매매 — 어느 행인지 알 수 없다
        }
        if (active != null && trade.getHoldingRowId().equals(active.getRowId())) {
            List<AssetTrade> all = rowTrades(active, trade.getHoldingKey());
            Opening opening = openingOf(active, all);
            List<AssetTrade> rest = without(all, trade);
            return sellsOut(opening.quantity(), rest) ? new Resettle(active, opening, rest) : null;
        }
        AssetHolding closed = deletedOrigin(asset, trade.getHoldingRowId());
        if (closed == null || !closed.isClosedByTrade()) {
            return null;
        }
        List<AssetTrade> all = rowTrades(closed, trade.getHoldingKey());
        Opening opening = openingOfClosed(closed, all);
        if (opening.quantity().signum() < 0 || all.isEmpty()
                || all.get(all.size() - 1).getTradeType() != TradeType.SELL
                || run(opening, all).quantity().signum() > 0) {
            return null; // 매매로 닫힌 구간이 아니다(이 규칙 전에 새 행으로 되살아나고 남은 옛 행)
        }
        List<AssetTrade> rest = without(all, trade);
        if (active == null || active.getRowId() == null) {
            return new Resettle(closed, opening, rest);
        }
        List<AssetTrade> later = rowTrades(active, trade.getHoldingKey());
        Opening laterOpening = openingOf(active, later);
        if (!keepsOpening(closed) && laterOpening.quantity().signum() > 0
                && active.getRowId() > closed.getRowId()) {
            return null; // 나중에 생긴 활성 행이 바로 되살아난 그 보유일 수 있다(고치기 전 취소) — 겹쳐 세지 않는다
        }
        if (run(opening, rest).quantity().signum() <= 0) {
            return new Resettle(closed, opening, rest); // 앞 구간은 여전히 다 팔린 상태 — 다시 산 행은 그대로다
        }
        if (active.getLinked() != closed.getLinked()) {
            return null; // 그 사이 연동 방식이 바뀐 다른 줄 — 정체가 달라 합치지 않는다
        }
        boolean valued = !active.isLinked() && (opening.value() != null || active.getHoldingValue() != null);
        Opening merged = new Opening(opening.quantity().add(laterOpening.quantity()),
            opening.cost() + laterOpening.cost(),
            valued ? opening.valueOrCost().add(laterOpening.valueOrCost()) : null);
        // 먼저 만든 행에 남긴다 — 종목코드 · 별칭 · 자리가 그 행에 있다. 나중 행에 새로 붙인 별칭은 잇는다.
        AssetHolding kept = active.getRowId() < closed.getRowId() ? active : closed;
        AssetHolding emptied = kept == active ? closed : active;
        if (emptied.getHoldingAlias() != null) {
            kept.changeAlias(emptied.getHoldingAlias());
        }
        (kept == active ? rest : later).forEach(t -> t.linkHolding(kept.getRowId()));
        emptied.closeByTrade(BigDecimal.ZERO, 0L, null); // 매매를 모두 넘긴 빈 행
        // 남길 행을 되살리기 전에 내려보낸다 — 한 번에 내려가면 활성 행 유일성(UK_asset_holding_active_key)에 걸릴 수 있다
        holdingRepository.saveAndFlush(emptied);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<AssetTrade> mergedTrades = java.util.stream.Stream.concat(rest.stream(), later.stream())
            .filter(t -> !t.getRowId().equals(trade.getRowId()) && seen.add(t.getRowId()))
            .sorted(REPLAY_ORDER)
            .toList();
        return new Resettle(kept, merged, mergedTrades);
    }

    /**
     * 기초 몫에서 매매를 시간순으로 다시 쌓아 행 · 매매 변동분 · 실현손익 · 평가를 맞춘다.
     *
     * <p>매도가 보유를 0 이하로 만들면 거기서 구간이 끝난다. 실제로 그 순서로 적었을 때와 같은 모양이 되게, 앞 구간은
     * 지운 행(기초 몫을 남긴다)으로 떼어 내고 그 뒤 매매는 0 에서 새로 쌓아 {@code row} 에 남긴다. 보유보다 많이 판
     * 상태(앞선 매수를 취소했을 때)는 막지 않고 0 으로 본다 — 판 원가는 가진 원가까지만이다.
     */
    private void settle(Asset asset, AssetHolding row, Opening opening, List<AssetTrade> trades) {
        Opening segment = opening;
        int from = 0;
        Run state = Run.from(opening);
        for (int i = 0; i < trades.size(); i++) {
            AssetTrade t = trades.get(i);
            long costBefore = state.cost;
            state.apply(t);
            if (t.getTradeType() != TradeType.SELL) {
                t.replaceDeltas(t.getQuantity(), t.getAmount() + t.getFee(), null);
                continue;
            }
            long soldCost = costBefore - state.cost;
            long realized = (t.getAmount() - t.getFee()) - soldCost;
            t.replaceDeltas(t.getQuantity().negate(), -soldCost, realized);
            syncRealizedExpense(t, realized);
            if (state.quantity.signum() <= 0 && i < trades.size() - 1) {
                AssetHolding part = AssetHolding.create(asset, row.getHoldingType(), row.getLinked(),
                    row.getMarketCode(), row.getSymbol(), BigDecimal.ZERO, row.getHoldingName(), null, 0L,
                    row.getSortOrder());
                part.changeAlias(row.getHoldingAlias());
                part.closeByTrade(state.quantity, segment.cost(), segment.roundedValue());
                holdingRepository.save(part);
                trades.subList(from, i + 1).forEach(x -> x.linkHolding(part.getRowId()));
                from = i + 1;
                segment = new Opening(BigDecimal.ZERO, 0L, row.getHoldingValue() != null ? BigDecimal.ZERO : null);
                state = Run.from(segment);
            }
        }
        if (state.quantity.signum() <= 0) {
            row.closeByTrade(state.quantity, segment.cost(), segment.roundedValue());
            return;
        }
        row.settleTo(state.quantity, state.cost, state.roundedValue());
        if (row.isLinked() && row.getMarketCode() == null) {
            row.confirmMarketCode(stockMasterResolver.confirmMarketCode(null, row.getSymbol()));
        }
    }

    /** 다시 쌓는 중의 보유 — 평가는 끝에서 한 번만 반올림한다. */
    private static final class Run {
        private BigDecimal quantity;
        private long cost;
        private BigDecimal value;

        static Run from(Opening opening) {
            Run r = new Run();
            r.quantity = opening.quantity();
            r.cost = opening.cost();
            r.value = opening.value();
            return r;
        }

        BigDecimal quantity() {
            return quantity;
        }

        void apply(AssetTrade t) {
            BigDecimal[] vq = {value != null ? value : BigDecimal.ZERO, quantity};
            applyValuation(vq, t);
            if (t.getTradeType() == TradeType.SELL) {
                cost = vq[1].signum() <= 0 ? 0L
                    : Math.max(0L, cost - proportionalCost(cost, t.getQuantity(), quantity));
            } else {
                cost += t.getAmount() + t.getFee();
            }
            value = value != null ? vq[0] : null;
            quantity = vq[1];
        }

        Long roundedValue() {
            return value == null ? null : Math.max(0L, value.setScale(0, RoundingMode.HALF_UP).longValue());
        }
    }

    /** {@link #settle} 과 같은 규칙으로 끝 보유만 본다 — 다 팔린 뒤의 매매는 0 에서 다시 쌓는다. */
    private static Run run(Opening opening, List<AssetTrade> trades) {
        Run state = Run.from(opening);
        for (int i = 0; i < trades.size(); i++) {
            state.apply(trades.get(i));
            if (trades.get(i).getTradeType() == TradeType.SELL && state.quantity.signum() <= 0
                    && i < trades.size() - 1) {
                state = Run.from(new Opening(BigDecimal.ZERO, 0L, null));
            }
        }
        return state;
    }

    /** 어느 매도에서든 보유가 0 이하가 되는가. */
    private static boolean sellsOut(BigDecimal openingQuantity, List<AssetTrade> trades) {
        BigDecimal quantity = openingQuantity;
        for (AssetTrade t : trades) {
            boolean sell = t.getTradeType() == TradeType.SELL;
            quantity = sell ? quantity.subtract(t.getQuantity()) : quantity.add(t.getQuantity());
            if (sell && quantity.signum() <= 0) {
                return true;
            }
        }
        return false;
    }

    /** 활성 보유의 기초 몫 — 수량 · 원가는 {@link #replayHolding} 과 같이 "지금 − 변동분 합", 평가는 매매를 모두 되감은 값. */
    private static Opening openingOf(AssetHolding holding, List<AssetTrade> trades) {
        BigDecimal held = holding.getQuantity() != null ? holding.getQuantity() : BigDecimal.ZERO;
        BigDecimal quantity = held.subtract(tradedQuantity(trades)).max(BigDecimal.ZERO);
        long heldCost = holding.getTotalCost() != null ? holding.getTotalCost() : 0L;
        long cost = quantity.signum() > 0 ? Math.max(0L, heldCost - tradedCost(trades)) : 0L;
        BigDecimal value = null;
        if (holding.getHoldingValue() != null) {
            BigDecimal[] vq = {BigDecimal.valueOf(holding.getHoldingValue()), held};
            boolean known = true;
            for (int i = trades.size() - 1; i >= 0 && known; i--) {
                known = undoValuation(vq, trades.get(i));
            }
            value = known ? vq[0] : null;
        }
        return new Opening(quantity, cost, value);
    }

    /**
     * 다 팔려 지워진 행의 기초 몫 — 원가 · 평가는 행에 남긴 값({@link AssetHolding#closeByTrade}).
     * 그 값을 남기기 전에 지워진 행이면 원가는 변동분 합으로 구하고(다 팔아 0 이 됐다), 평가는 알 수 없어 null 이다.
     */
    private static Opening openingOfClosed(AssetHolding closed, List<AssetTrade> trades) {
        BigDecimal quantity = closed.getQuantity().subtract(tradedQuantity(trades));
        if (!keepsOpening(closed)) {
            return new Opening(quantity, Math.max(0L, -tradedCost(trades)), null);
        }
        return new Opening(quantity, closed.getTotalCost(),
            closed.getHoldingValue() != null ? BigDecimal.valueOf(closed.getHoldingValue()) : null);
    }

    /** 지워진 행이 기초 몫을 남겼는가 — 원가 0 · 평가 0(또는 없음)이면 남기기 전에 지워졌거나 기초 몫이 없는 행이다. */
    private static boolean keepsOpening(AssetHolding closed) {
        return (closed.getTotalCost() != null && closed.getTotalCost() != 0L)
            || (closed.getHoldingValue() != null && closed.getHoldingValue() != 0L);
    }

    private static BigDecimal tradedQuantity(List<AssetTrade> trades) {
        return trades.stream().map(AssetTrade::getQuantityDelta).filter(Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static long tradedCost(List<AssetTrade> trades) {
        return trades.stream().map(AssetTrade::getCostDelta).filter(Objects::nonNull)
            .mapToLong(Long::longValue).sum();
    }

    /** 다시 쌓는 순서 — {@code findForReplay} 정렬과 같다. */
    private static final java.util.Comparator<AssetTrade> REPLAY_ORDER =
        java.util.Comparator.comparing(AssetTrade::getTradeDate).thenComparing(AssetTrade::getRowId);

    private List<AssetTrade> rowTrades(AssetHolding row, String holdingKey) {
        return tradeRepository.findForReplay(row.getAsset().getRowId(), row.getRowId(), holdingKey);
    }

    private static List<AssetTrade> without(List<AssetTrade> trades, AssetTrade trade) {
        return trades.stream().filter(t -> !t.getRowId().equals(trade.getRowId())).toList();
    }

    private static List<AssetTrade> inReplayOrder(List<AssetTrade> trades, AssetTrade added) {
        return java.util.stream.Stream.concat(without(trades, added).stream(), java.util.stream.Stream.of(added))
            .sorted(REPLAY_ORDER).toList();
    }

    private boolean isBackdated(Asset asset, AssetTrade trade) {
        List<AssetTrade> all = tradeRepository.findForReplay(
            asset.getRowId(), trade.getHoldingRowId(), trade.getHoldingKey());
        return !all.isEmpty() && !all.get(all.size() - 1).getRowId().equals(trade.getRowId());
    }

    @Override
    public AssetTradeServiceDto.TradePreview previewTrade(AssetTradeServiceDto.CreateTradeCommand command) {
        Asset asset = findInvestmentAsset(command.assetRowId(), command.userRowId());
        // 저장과 같은 규칙으로 막는다 — 미리보기만 통과시키면 저장에서야 막힌다. 통과하면 그 하한을 실어 준다.
        LocalDateTime tradeAt = resolveTradeAt(command);
        LocalDateTime earliest = earliestTradeAt(asset, command.tradeType());
        requireNotBeforeAssetCreated(earliest, tradeAt);
        // 달러 결제 — 저장과 같은 계산이되 폼을 막지 않는다(입력이 덜 찼으면 원화 칸만 비운다).
        FxSettlement fx = command.fxSettled() ? resolveFxSettlement(asset, command, false) : null;
        long amount = fx != null && fx.amountKrw() != null ? fx.amountKrw()
            : (command.amount() != null && fx == null ? command.amount() : 0L);
        long fee = fx != null && fx.feeKrw() != null ? fx.feeKrw()
            : (command.fee() != null && fx == null ? command.fee() : 0L);
        BigDecimal quantity = command.quantity() != null ? command.quantity() : BigDecimal.ZERO;

        // 저장 때와 같은 식 — 예수금 증감 · 거래 후 예수금은 자산 통화다. 달러 결제면 원화 예수금은 그대로(0).
        long cashDelta = fx != null ? 0L : AssetTrade.cashDeltaOf(asset, command.tradeType(), amount, fee);
        long cashNow = balanceHistoryService.balanceAt(asset, tradeAt).cash();

        long soldCost = 0L;
        Long realized = null;
        if (command.tradeType() == TradeType.SELL) {
            // 미리보기는 다듬지 않은 값을 그대로 넘긴다 — findHolding 이 콜레이션과 같은 판정으로
            // 비교하므로 결과는 같고, 아직 종목을 안 고른 폼에 400 을 돌려주지 않는다.
            AssetHolding holding = findHolding(asset.getRowId(), command.holdingRowId(), command.holdingKey());
            BigDecimal held = holding != null && holding.getQuantity() != null
                ? holding.getQuantity() : BigDecimal.ZERO;
            soldCost = proportionalCost(holding != null ? holding.getTotalCost() : 0L, quantity, held);
            realized = (amount - fee) - soldCost;
        }

        // 결제 계좌를 골랐으면 부족분만 끌어온다 — 저장 때와 같은 계산이다.
        // shortfall 은 예수금(자산 통화)에 들어오는 몫, fundingAmount 는 결제 계좌(그 계좌 통화)에서
        // 나가는 몫이다. 원화 결제 계좌면 원화라 화면의 "…원을 옮겨요" 와 맞는다.
        long shortfall = 0L;
        long funding = 0L;
        String fundingCurrency = null;
        if (command.tradeType() == TradeType.BUY && command.settlementAssetRowId() != null) {
            // 없는(지운) 결제 계좌는 저장과 같이 404 다 — 미리보기만 통과시키면 저장에서야 막힌다(결정 E 보강).
            // findById 는 지운 자산을 돌려주지 않으므로 "지움" 과 "없음" 이 같은 길로 온다.
            // 남의 계좌는 종전대로 폼을 막지 않고 원화 계좌로 보고 계산한다(저장이 403 으로 막는다).
            Asset settlement = assetRepository.findById(command.settlementAssetRowId())
                .orElseThrow(() -> new EntityNotFoundException(DeskErrorCode.ASSET_NOT_FOUND));
            if (settlement.getUser() == null
                    || !Objects.equals(settlement.getUser().getRowId(), command.userRowId())) {
                settlement = null;
            }
            fundingCurrency = settlement != null ? currencyOf(settlement) : "KRW";
            shortfall = Math.max(0L, -cashDelta - cashNow);
            if (shortfall > 0L) {
                funding = settlement != null
                    ? settlementFundingCommand(command.userRowId(), settlement, asset, shortfall, null).amount()
                    : asset.toKrw(shortfall);
            }
        }

        if (fx != null) {
            BigDecimal before = fx.line() != null && fx.line().getQuantity() != null
                ? fx.line().getQuantity() : BigDecimal.ZERO;
            BigDecimal delta = fx.delta(command.tradeType());
            return new AssetTradeServiceDto.TradePreview(
                soldCost, realized, cashDelta, cashNow + cashDelta, 0L, currencyOf(asset), null,
                fx.currency(), before, delta, delta != null ? before.add(delta) : null,
                fx.amountKrw(), fx.feeKrw(), fx.line() == null, earliest);
        }
        return new AssetTradeServiceDto.TradePreview(
            soldCost, realized, cashDelta, cashNow + shortfall + cashDelta, funding,
            currencyOf(asset), fundingCurrency).withEarliestTradeAt(earliest);
    }

    /**
     * 이 매매를 받아들이는 가장 이른 시각 — 자산의 시작 잔액(INIT) 앵커 시각([userClock], 분 단위).
     *
     * <p>시작 잔액은 "만든 시각의 잔액" 이다. 그보다 이른 매매의 예수금 flow 는 잔액 집계에서 INIT 앵커에 가려
     * 사라진다(QA 2026-12-03 — 19:13 에 만든 계좌에 같은 날 10:00 · 12:00 매매를 넣으니 예수금이 0 으로 남았다).
     * 그래서 그 앞의 매매는 저장 전에 막는다(사용자 결정).
     *
     * <p>기준은 자산의 create_at 이 아니라 INIT 앵커다 — create_at 은 [UTC] 라 [userClock] 인 매매 시각과 9시간
     * 어긋나고, 가리는 주체가 바로 INIT 앵커다(분 단위로 내려 찍혀 같은 분의 매매도 잔액에 잡힌다).
     *
     * <p>기초 보유(OPENING)는 제한하지 않는다(null) — 예수금을 움직이지 않아 가려질 flow 가 없고, 뜻 자체가
     * "앱을 쓰기 전부터 갖고 있던 보유" 다. 앵커가 없는 자산(옛 데이터)도 null.
     */
    private LocalDateTime earliestTradeAt(Asset asset, TradeType type) {
        return type == TradeType.OPENING ? null : balanceHistoryService.initAnchorAt(asset);
    }

    /**
     * 기기 시계가 이만큼 빨라도 "지금" 으로 받는다 — 넘으면 400(AST_047).
     *
     * <p>매매 시각은 기기 벽시계로 고른다. 폼은 저장 직전 지금을 넘는 시각을 지금으로 바꾸지만, 그 "지금" 은 기기
     * 시계라 서버([userClock])보다 조금 빠를 수 있다. 자동 시각 동기화를 켠 기기는 1초 안쪽이고, 끈 PC · 폰도
     * 하루 이틀이면 몇 초 · 몇 분이라 5분이면 넉넉하다. 그 이상은 시계가 틀렸거나(시간대가 다른 기기 포함) 정말
     * 나중 시각을 고른 것이라 받지 않는다 — 받으면 순자산이 그 시각까지 부푼다(QA 12-30 1번).
     */
    private static final Duration CLOCK_SKEW_GRACE = Duration.ofMinutes(5);

    /**
     * 매매 시각을 정한다 — 생략하면 지금, 지금 이하면 그대로, 지금 뒤 {@link #CLOCK_SKEW_GRACE} 안이면 지금,
     * 그보다 늦으면 400(AST_047). 매매는 일어난 일만 적는다(QA 12-25 결정 6 → 12-30 1번에서 "오늘까지" 를 "지금까지" 로).
     *
     * <p>날짜만 보던 때는 오늘의 나중 시각(10시에 23:06)이 들어왔다. 보유는 바로 바뀌는데 예수금은 그 시각에야 빠져
     * 그 사이 순자산이 매매 대금만큼 부풀었다. 지금 뒤를 받지 않으면 저장되는 매매는 모두 지금 이하라 그런 틈이 없다.
     * 기초 보유(OPENING)도 같다. 취소는 막지 않는다 — 규칙 전에 들어간 나중 시각 매매도 지울 수 있어야 한다.
     *
     * @return [userClock] 저장 · 미리보기에 쓸 매매 시각
     */
    private LocalDateTime resolveTradeAt(AssetTradeServiceDto.CreateTradeCommand command) {
        LocalDateTime now = userClock.now(command.userRowId());
        LocalDateTime requested = command.tradeDate();
        if (requested == null) {
            return now;
        }
        if (requested.isAfter(now.plus(CLOCK_SKEW_GRACE))) {
            throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_FUTURE_DATE);
        }
        return requested.isAfter(now) ? now : requested;
    }

    /** 매매 시각이 하한보다 이르면 400 — 문구에 자산을 만든 시각을 넣는다. 같은 시각은 된다. */
    private void requireNotBeforeAssetCreated(LocalDateTime earliest, LocalDateTime tradeAt) {
        if (earliest == null || tradeAt == null || !tradeAt.isBefore(earliest)) {
            return;
        }
        DeskErrorCode code = DeskErrorCode.ASSET_TRADE_BEFORE_ASSET_CREATED;
        throw new InvalidValueException(code,
            messageResolver.getMessage(code, earliest.format(CREATED_AT_FORMAT)));
    }

    /**
     * 달러 결제 한 건의 계산 결과.
     *
     * @param line      지금 그 통화의 외화 예수금 줄(없으면 null — 저장 때 새로 만든다)
     * @param amountKrw 원화 거래대금(수수료 제외). 미리보기에서 환율을 모르면 null
     * @param feeKrw    원화 수수료. 미리보기에서 환율을 모르면 null
     */
    private record FxSettlement(String currency, BigDecimal fxAmount, BigDecimal fxFee, BigDecimal rate,
                                AssetHolding line, Long amountKrw, Long feeKrw) {
        /** 외화 줄 증감 — {@link AssetTrade#fxDeltaOf()} 와 같은 식. 금액을 모르면 null. */
        BigDecimal delta(TradeType type) {
            if (fxAmount == null) {
                return null;
            }
            return switch (type) {
                case BUY -> fxAmount.add(fxFee).negate();
                case SELL -> fxAmount.subtract(fxFee);
                case OPENING -> BigDecimal.ZERO;
            };
        }
    }

    /**
     * 달러 결제 입력을 검증하고 원화 금액을 정한다.
     *
     * <pre>
     *   매수  costKrw     = round((금액 + 수수료) × 환율),  feeKrw = round(수수료 × 환율),  amountKrw = costKrw − feeKrw
     *   매도  proceedsKrw = round((금액 − 수수료) × 환율),  feeKrw = round(수수료 × 환율),  amountKrw = proceedsKrw + feeKrw
     * </pre>
     * 반올림은 원가(매수) · 받은 돈(매도)과 수수료에 각 1회이고, 거래대금은 그 차로 정한다 — 그래야 원가 = amount + fee,
     * 매도 대금 = amount − fee 가 반올림 없이 정확히 맞는다(실현손익 · 이동평균은 원화 그대로).
     *
     * @param strict 저장이면 true(어긋나면 400). 미리보기는 false — 통화 · 상호배제 · 자산 규칙만 400, 금액 · 환율이
     *               덜 찼으면 원화 칸을 null 로 둔다
     */
    private FxSettlement resolveFxSettlement(Asset asset, AssetTradeServiceDto.CreateTradeCommand command,
                                             boolean strict) {
        if (command.settlementAssetRowId() != null || command.tradeType() == TradeType.OPENING) {
            throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_FX_SETTLEMENT_INVALID);
        }
        FxCashRules.requireKrwInvestment(asset);
        String currency = FxCashRules.requireSupportedCurrency(command.settlementCurrency());
        BigDecimal amount = command.fxAmount();
        BigDecimal fee = command.fxFee() != null ? command.fxFee() : BigDecimal.ZERO;
        AssetHolding line = findFxLine(asset.getRowId(), currency);
        BigDecimal rate = command.fxRate() != null ? command.fxRate() : (line != null ? line.getExchangeRate() : null);

        boolean amountOk = amount != null && amount.signum() > 0 && fee.signum() >= 0;
        if (strict) {
            if (!amountOk) {
                throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_INVALID_AMOUNT);
            }
            FxCashRules.requireAmountScale(currency, amount);
            FxCashRules.requireAmountScale(currency, fee);
            FxCashRules.requireValidRate(rate);
        } else if (!amountOk || rate == null || rate.signum() <= 0) {
            return new FxSettlement(currency, amountOk ? amount : null, fee, rate, line, null, null);
        }

        long feeKrw = FxCashRules.toKrw(fee, rate);
        long amountKrw = command.tradeType() == TradeType.SELL
            ? FxCashRules.toKrw(amount.subtract(fee), rate) + feeKrw
            : FxCashRules.toKrw(amount.add(fee), rate) - feeKrw;
        return new FxSettlement(currency, amount, fee, rate, line, amountKrw, feeKrw);
    }

    /** 자산의 그 통화 외화 예수금 줄(활성). 없으면 null. */
    private AssetHolding findFxLine(Long assetRowId, String currency) {
        String key = AssetHolding.fxUniquenessKey(currency);
        if (key == null) {
            return null;
        }
        return holdingRepository.findActiveByAsset(assetRowId).stream()
            .filter(h -> h.getIsDeleted() == YNType.N && h.isFxCash())
            .filter(h -> key.equals(h.uniquenessKey()))
            .findFirst()
            .orElse(null);
    }

    /** 외화 예수금 줄을 금액 0 으로 새로 만든다 — 자리는 외화 줄들의 맨 뒤. */
    private AssetHolding createFxLine(Asset asset, String currency, BigDecimal rate) {
        int order = holdingRepository.findActiveByAsset(asset.getRowId()).stream()
            .filter(h -> h.getIsDeleted() == YNType.N && h.isFxCash())
            .mapToInt(h -> h.getSortOrder() != null ? h.getSortOrder() : 0)
            .max().orElse(-1) + 1;
        AssetHolding line = AssetHolding.createFxCash(asset, currency, BigDecimal.ZERO, rate, order);
        holdingRepository.save(line);
        return line;
    }

    private static String currencyOf(Asset a) {
        return a.getCurrency() == null || a.getCurrency().isBlank() ? "KRW" : a.getCurrency().toUpperCase();
    }

    /**
     * 매수 충당 이체 — 예수금에 {@code shortfall}(자산 통화)이 정확히 들어오게 만든다.
     *
     * <p>이체 금액(amount)은 <b>보내는 계좌 통화</b>다.
     * <ul>
     *   <li>두 계좌 통화가 같으면 부족분 그대로 보낸다(환산 없음 — 환율이 1 보다 작은 통화도 1단위 새지 않는다).</li>
     *   <li>다르면 부족분을 원화를 거쳐 결제 계좌 통화로 바꿔 보내고({@code round(부족분 × 투자 계좌 환율
     *       ÷ 결제 계좌 환율)}), 받는 금액(to_amount)을 부족분으로 못 박는다 — 왕복 반올림이 끼지 않는다.</li>
     * </ul>
     * 원화 → 원화는 shortfall 그대로다(지금과 같다).
     */
    private static AssetServiceDto.CreateTransferCommand settlementFundingCommand(
            Long userRowId, Asset settlement, Asset asset, long shortfall, LocalDateTime at) {
        boolean same = settlement.sameCurrencyAs(asset);
        long amount = same ? shortfall : asset.convertTo(shortfall, settlement);
        return new AssetServiceDto.CreateTransferCommand(
            userRowId, settlement.getRowId(), asset.getRowId(),
            amount, 0L, 0L, SETTLEMENT_TRANSFER_DESC, at,
            "TRADE_SETTLEMENT", same ? null : shortfall);
    }

    // === 내부 ===================================================================

    private Asset findInvestmentAsset(Long assetRowId, Long userRowId) {
        Asset asset = assetRepository.findById(assetRowId)
            .orElseThrow(() -> new EntityNotFoundException(DeskErrorCode.ASSET_NOT_FOUND));
        if (!Objects.equals(asset.getUser().getRowId(), userRowId)) {
            throw new InvalidValueException(DeskErrorCode.ASSET_ACCESS_DENIED);
        }
        // 지운 자산은 없는 자산이다(결정 E 보강) — 매매를 받으면 지운 자산에 보유 · 외화 줄이 다시 생긴다.
        requireNotDeleted(asset);
        if (asset.getAssetType() != AssetType.INVESTMENT) {
            throw new InvalidValueException(DeskErrorCode.ASSET_TRADE_NOT_INVESTMENT);
        }
        return asset;
    }

    private static void requireNotDeleted(Asset asset) {
        if (asset.getIsDeleted() == YNType.Y) {
            throw new EntityNotFoundException(DeskErrorCode.ASSET_NOT_FOUND);
        }
    }

    /**
     * 전량 매도로 지워진 원래 보유 행 — 되살릴 줄이 종목코드 · 별칭 · 자리를 잇는다.
     * 같은 자산의 종목 줄일 때만(외화 줄 · 다른 자산 행은 무시). 아이디가 없으면 조회하지 않는다.
     */
    private AssetHolding deletedOrigin(Asset asset, Long holdingRowId) {
        if (holdingRowId == null) {
            return null;
        }
        return holdingRepository.findById(holdingRowId)
            .filter(h -> h.getAsset() != null && Objects.equals(h.getAsset().getRowId(), asset.getRowId()))
            .filter(h -> !h.isFxCash())
            .orElse(null);
    }

    /** 결제 계좌 — 본인 자산이어야 한다. 유형은 가리지 않는다(통장·현금 어디서든 낼 수 있다). */
    private Asset resolveSettlementAsset(Long settlementAssetRowId, Long userRowId) {
        if (settlementAssetRowId == null) {
            return null;
        }
        Asset settlement = assetRepository.findById(settlementAssetRowId)
            .orElseThrow(() -> new EntityNotFoundException(DeskErrorCode.ASSET_NOT_FOUND));
        if (!Objects.equals(settlement.getUser().getRowId(), userRowId)) {
            throw new InvalidValueException(DeskErrorCode.ASSET_ACCESS_DENIED);
        }
        // 지운 계좌에서 돈이 나가게 두면 충당 이체가 지운 자산에 쌓인다(결정 E 보강). findById 가 이미 지운 자산을
        // 빼지만(위 404), 저장소 구현에 기대지 않고 한 번 더 본다.
        requireNotDeleted(settlement);
        return settlement;
    }

    /**
     * 보유를 찾는다 — <b>row_id 가 우선</b>이고 없으면 이름으로 떨어진다.
     *
     * <p>미연동 종목의 holdingKey 는 항목명이라, 이름을 고치면 거래와 보유가 끊긴다.
     * 보유가 제자리 수정되도록 바뀌면서 row_id 가 안정됐으므로 id 로 묶는다.
     * 이름 경로는 id 가 없는 기존 거래와, 아직 보유가 없는 첫 매수를 위해 남긴다.
     */
    private AssetHolding findHolding(Long assetRowId, Long holdingRowId, String holdingKey) {
        // 외화 예수금 줄은 종목이 아니다 — 빼 두지 않으면 holdingKey "USD" 매매가 달러 예수금 줄에 붙는다.
        List<AssetHolding> active = holdingRepository.findActiveByAsset(assetRowId).stream()
            .filter(h -> h.getIsDeleted() == YNType.N && !h.isFxCash())
            .toList();
        if (holdingRowId != null) {
            AssetHolding byId = active.stream()
                .filter(h -> holdingRowId.equals(h.getRowId()))
                .findFirst().orElse(null);
            if (byId != null) {
                return byId;
            }
        }
        String key = AssetHolding.normalizeKey(holdingKey);
        if (key == null) {
            return null;
        }
        // 대소문자·앞뒤공백을 무시하고 비교한다 — DB 의 utf8mb4_unicode_ci 와 같은 판정이어야
        // "코드는 없다고 하는데 DB 는 있다고 하는" 상태가 안 생긴다. 연동 여부는 여기서 보지 않는다:
        // 손으로 넣어 둔 항목을 나중에 종목으로 연동하는 경로가 이 매칭에 기대고 있다.
        return active.stream()
            .filter(h -> key.equals(AssetHolding.normalizeKey(h.holdingKey())))
            .findFirst()
            .orElse(null);
    }

    /**
     * 거래가 가리키는 종목 식별자를 저장 전에 다듬는다 — 보유 편집({@code AssetServiceImpl}) 과 같은 규칙.
     *
     * <p>연동 매매인데 종목코드가 비어 있으면 거절한다. 그대로 두면 종목코드가 NULL 인 보유가
     * 생기는데, 그런 행은 유일성 키가 통째로 비어(DB 도 NULL 은 서로 다른 값으로 본다) 같은 종목이
     * 몇 줄이든 쌓이고 다음 매수·매도가 어느 행에 붙을지 알 수 없게 된다.
     */
    private static String normalizeHoldingKey(Boolean linked, String rawKey) {
        if (Boolean.TRUE.equals(linked)) {
            String symbol = AssetHolding.normalizeKey(rawKey);
            if (symbol == null) {
                throw new InvalidValueException(DeskErrorCode.INVALID_INPUT);
            }
            return symbol;
        }
        // 미연동은 사용자가 붙인 이름이라 친 대소문자를 살린다(비교할 때만 대문자로 올린다).
        return rawKey == null || rawKey.isBlank() ? null : rawKey.trim();
    }

    /** 판 만큼의 원가 — 총원가 × (판 수량 / 보유 수량). 마지막 한 주까지 팔면 잔여 원가가 0 이 된다. */
    private static long proportionalCost(Long totalCost, BigDecimal sellQty, BigDecimal heldQty) {
        long cost = totalCost != null ? totalCost : 0L;
        if (cost == 0L || heldQty.signum() == 0) {
            return 0L;
        }
        if (sellQty.compareTo(heldQty) == 0) {
            return cost; // 전량 매도는 비율 계산의 반올림을 타지 않게 통째로
        }
        return BigDecimal.valueOf(cost)
            .multiply(sellQty)
            .divide(heldQty, 0, RoundingMode.HALF_UP)
            .longValueExact();
    }

    private AssetHolding applyToHolding(Asset asset, AssetTradeServiceDto.CreateTradeCommand command,
                                        String holdingKey, AssetHolding holding,
                                        BigDecimal quantityDelta, long costDelta) {
        if (holding == null) {
            // 식별자 없이 보유를 만들면 어떤 조회에도 안 잡히고 유일성 키도 비어 같은 종목이 계속 쌓인다.
            if (holdingKey == null) {
                throw new InvalidValueException(DeskErrorCode.INVALID_INPUT);
            }
            boolean linked = Boolean.TRUE.equals(command.linked());
            HoldingType holdingType = command.holdingType() != null ? command.holdingType() : HoldingType.STOCK;
            String marketCode = linked ? stockMasterResolver.confirmMarketCode(null, holdingKey) : null;
            // 자산 편집과 같은 짝 규칙 — 코인은 연동 없음, 금 연동은 KRX 금시장 종목만, 주식은 금 종목이면 안 된다.
            HoldingInstrumentRules.requireCodeAllowed(holdingType, linked, linked);
            HoldingInstrumentRules.requireMarketMatches(holdingType, linked, marketCode);
            AssetHolding created = AssetHolding.create(asset,
                holdingType,
                linked ? YNType.Y : YNType.N,
                marketCode,
                linked ? holdingKey : null,
                quantityDelta,
                linked ? null : holdingKey,
                null, costDelta, nextSortOrder(asset.getRowId()));
            holdingRepository.save(created);
            return created;
        }
        holding.applyTrade(quantityDelta, costDelta, command.tradeType() == TradeType.SELL);
        // 다 팔면 보유가 사라진다 — 0 주를 들고 있는 행은 목록만 어지럽힌다.
        if (holding.getQuantity() == null || holding.getQuantity().signum() <= 0) {
            holding.deleteHolding();
        }
        return holding;
    }

    private int nextSortOrder(Long assetRowId) {
        return holdingRepository.findActiveByAsset(assetRowId).stream()
            .filter(h -> h.getIsDeleted() == YNType.N && !h.isFxCash())
            .mapToInt(h -> h.getSortOrder() != null ? h.getSortOrder() : 0)
            .max().orElse(-1) + 1;
    }

    /**
     * 실현손익을 가계부 거래로 남긴다 — 이익은 수입, 손실은 지출.
     *
     * <p>잔액 이력은 남기지 않는다. 매도 대금이 이미 예수금 flow 로 들어왔으므로 여기서 또
     * 반영하면 이중 계상이 된다(대출 이자 지출과 같은 취급).
     */
    private Expense createRealizedExpense(User user, Asset asset, AssetTrade trade, long realized) {
        Expense pl = Expense.createExpense(
            user, null, asset,
            realized > 0 ? ExpenseType.INCOME : ExpenseType.EXPENSE,
            Math.abs(realized),
            trade.getHoldingKey(), trade.getTradeDate(),
            null, "TRADE", null, null, null, null);
        pl.markAutoGenerated("TRADE_REALIZED");
        expenseRepository.save(pl);
        return pl;
    }
}
