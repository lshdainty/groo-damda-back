package io.groo.damda.asset.service;

import io.groo.core.time.UserClock;
import io.groo.core.type.YNType;
import io.groo.damda.asset.domain.Asset;
import io.groo.damda.asset.domain.AssetHolding;
import io.groo.damda.asset.domain.AssetTrade;
import io.groo.damda.asset.repository.AssetHoldingRepository;
import io.groo.damda.asset.repository.AssetRepository;
import io.groo.damda.asset.repository.AssetTradeRepository;
import io.groo.damda.asset.service.dto.AssetTradeServiceDto;
import io.groo.damda.asset.type.AssetType;
import io.groo.damda.asset.type.HoldingType;
import io.groo.damda.asset.type.TradeType;
import io.groo.damda.expense.repository.ExpenseRepository;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.service.StockMasterResolver;
import io.groo.damda.stock.service.StockMasterResolver.MarketSymbol;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.user.domain.User;
import io.groo.damda.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 거래 응답의 종목명 — 거래 수와 무관하게 보유 1회 · 마스터 1회로 채운다(2026-12-03, 웹 요청 반영).
 *
 * <p>거래에는 시장코드가 없어 같은 자산의 보유가 확정한 시장을 쓰고, 다 판 종목은 시장 미지정으로 푼다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TradeMasterNamesTest {

    @Mock private AssetTradeRepository tradeRepository;
    @Mock private AssetHoldingRepository holdingRepository;
    @Mock private AssetRepository assetRepository;
    @Mock private UserRepository userRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private AssetBalanceHistoryService balanceHistoryService;
    @Mock private UserClock userClock;
    @Mock private AssetService assetService;
    @Mock private StockMasterResolver stockMasterResolver;
    @InjectMocks private AssetTradeServiceImpl sut;

    private static final long USER_ID = 1L;
    private static final long ASSET_ID = 11L;
    private User user;
    private Asset asset;

    @BeforeEach
    void setUp() {
        user = User.createUser(1L, "tester", "테스터", "tester@hangroo.io");
        ReflectionTestUtils.setField(user, "rowId", USER_ID);
        asset = Asset.createAsset(user, "증권", AssetType.INVESTMENT, 0L, "KRW",
            null, null, null, null, 0, YNType.Y, null, null, null, null);
        ReflectionTestUtils.setField(asset, "rowId", ASSET_ID);
        given(assetRepository.findById(ASSET_ID)).willReturn(Optional.of(asset));
    }

    private AssetTrade trade(String key, boolean linked, Long holdingRowId) {
        AssetTrade t = AssetTrade.create(user, asset, null, TradeType.BUY, HoldingType.STOCK, key,
            linked ? YNType.Y : YNType.N, new BigDecimal("1.5"), 100_000L, 0L,
            new BigDecimal("1.5"), 100_000L, LocalDateTime.of(2026, 12, 1, 10, 0), null);
        if (holdingRowId != null) {
            t.linkHolding(holdingRowId);
        }
        return t;
    }

    private static StockMaster master(StockMarket market, String symbol, String nameKr, String nameEn) {
        return StockMaster.create(MasterSource.KIS, InstrumentRecord.kis(
            market, symbol, null, market.name() + symbol, nameKr, nameEn, StockSecurityType.STOCK, "KRW"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("거래 12건 — 보유 1회 · 마스터 1회, 시장은 보유 행에서, 다 판 종목은 시장 미지정, 미연동은 null")
    void namesTradesWithFixedLookups() {
        AssetHolding spy = AssetHolding.create(asset, HoldingType.STOCK, YNType.Y, "LSE", "SPY",
            BigDecimal.ONE, null, null, 0L, 0);
        ReflectionTestUtils.setField(spy, "rowId", 501L);
        given(holdingRepository.findAllByAssetIncludingDeleted(ASSET_ID)).willReturn(List.of(spy));

        List<AssetTrade> trades = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            trades.add(trade("SPY", true, 501L));
        }
        trades.add(trade("AAPL", true, 777L));      // 다 판 종목 — 보유가 없다
        trades.add(trade("금괴", false, null));     // 미연동
        given(tradeRepository.findActiveByAsset(ASSET_ID, YNType.N)).willReturn(trades);
        given(stockMasterResolver.resolveAll(any())).willReturn(Map.of(
            new MarketSymbol("LSE", "SPY"), master(StockMarket.LSE, "SPY", "런던 SPY", "SPY LONDON"),
            new MarketSymbol(null, "AAPL"), master(StockMarket.NAS, "AAPL", "애플", "APPLE INC")));

        List<AssetTradeServiceDto.TradeInfo> infos = sut.getTrades(ASSET_ID, USER_ID);

        verify(holdingRepository, times(1)).findAllByAssetIncludingDeleted(ASSET_ID);
        verify(holdingRepository, never()).findActiveByAsset(any());
        ArgumentCaptor<Collection<MarketSymbol>> keys = ArgumentCaptor.forClass(Collection.class);
        verify(stockMasterResolver, times(1)).resolveAll(keys.capture());
        // 같은 종목 10건은 키 하나로 접힌다.
        assertThat(keys.getValue()).containsExactlyInAnyOrder(
            new MarketSymbol("LSE", "SPY"), new MarketSymbol(null, "AAPL"));

        assertThat(infos).hasSize(12);
        assertThat(infos.get(0).nameKr()).isEqualTo("런던 SPY");
        assertThat(infos.get(0).nameEn()).isEqualTo("SPY LONDON");
        assertThat(infos.get(0).quantity().toPlainString()).isEqualTo("1.5");
        assertThat(infos.get(10).nameKr()).isEqualTo("애플");
        assertThat(infos.get(11).nameKr()).isNull();
        assertThat(infos.get(11).holdingKey()).isEqualTo("금괴");
    }

    @Test
    @DisplayName("코드 없는 수동 거래만 있으면 보유는 1회 읽고 마스터는 읽지 않는다")
    void codelessOnlySkipsMaster() {
        given(tradeRepository.findActiveByAsset(ASSET_ID, YNType.N))
            .willReturn(List.of(trade("금괴", false, null)));

        List<AssetTradeServiceDto.TradeInfo> infos = sut.getTrades(ASSET_ID, USER_ID);

        assertThat(infos).singleElement().satisfies(t -> {
            assertThat(t.nameKr()).isNull();
            assertThat(t.symbol()).isNull();
        });
        verify(holdingRepository, times(1)).findAllByAssetIncludingDeleted(eq(ASSET_ID));
        verify(stockMasterResolver, never()).resolveAll(any());
    }

    @Test
    @DisplayName("거래가 없으면 보유 · 마스터를 읽지 않는다")
    void noTradesSkipsLookups() {
        given(tradeRepository.findActiveByAsset(ASSET_ID, YNType.N)).willReturn(List.of());

        assertThat(sut.getTrades(ASSET_ID, USER_ID)).isEmpty();
        verify(holdingRepository, never()).findAllByAssetIncludingDeleted(any());
        verify(stockMasterResolver, never()).resolveAll(any());
    }

    @Test
    @DisplayName("수동 거래 — 지워진 보유 행의 코드 · 시장 · 별칭을 읽고, 아이디 없는 옛 거래는 같은 이름의 활성 행을 본다")
    void manualTradeReadsHoldingRow() {
        AssetHolding gone = AssetHolding.create(asset, HoldingType.STOCK, YNType.N, "NAS", "AAPL",
            BigDecimal.ZERO, "APPLE INC", null, 0L, 0);
        ReflectionTestUtils.setField(gone, "rowId", 601L);
        gone.changeAlias("내 애플");
        gone.deleteHolding();
        AssetHolding live = AssetHolding.create(asset, HoldingType.STOCK, YNType.N, "KOSPI", "005930",
            BigDecimal.ONE, "삼전", null, 0L, 1);
        ReflectionTestUtils.setField(live, "rowId", 602L);
        given(holdingRepository.findAllByAssetIncludingDeleted(ASSET_ID)).willReturn(List.of(gone, live));
        given(tradeRepository.findActiveByAsset(ASSET_ID, YNType.N))
            .willReturn(List.of(trade("APPLE INC", false, 601L), trade("삼전", false, null)));
        given(stockMasterResolver.resolveAll(any())).willReturn(Map.of(
            new MarketSymbol("NAS", "AAPL"), master(StockMarket.NAS, "AAPL", "애플", "APPLE INC"),
            new MarketSymbol("KOSPI", "005930"), master(StockMarket.KOSPI, "005930", "삼성전자", null)));

        List<AssetTradeServiceDto.TradeInfo> infos = sut.getTrades(ASSET_ID, USER_ID);

        assertThat(infos.get(0).symbol()).isEqualTo("AAPL");
        assertThat(infos.get(0).marketCode()).isEqualTo("NAS");
        assertThat(infos.get(0).holdingAlias()).isEqualTo("내 애플");
        assertThat(infos.get(0).nameKr()).isEqualTo("애플");
        assertThat(infos.get(1).symbol()).isEqualTo("005930");
        assertThat(infos.get(1).nameKr()).isEqualTo("삼성전자");
        assertThat(infos.get(1).holdingAlias()).isNull();
    }
}
