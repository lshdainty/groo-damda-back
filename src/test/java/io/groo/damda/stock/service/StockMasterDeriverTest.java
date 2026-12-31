package io.groo.damda.stock.service;

import io.groo.core.time.ServiceClock;
import io.groo.core.type.YNType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.client.parser.InstrumentMasterParsers;
import io.groo.damda.stock.client.parser.KisDomesticIndexParser;
import io.groo.damda.stock.client.parser.KisDomesticStockParser;
import io.groo.damda.stock.client.parser.KisOverseasParser;
import io.groo.damda.stock.client.parser.NhDomesticStockParser;
import io.groo.damda.stock.client.parser.NhOverseasParser;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.domain.StockMasterSource;
import io.groo.damda.stock.repository.StockMasterQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterRepository;
import io.groo.damda.stock.repository.StockMasterSourceQueryDslRepository;
import io.groo.damda.stock.repository.StockMasterSourceRepository;
import io.groo.damda.stock.repository.StockMasterSyncHoldQueryDslRepository;
import io.groo.damda.stock.config.StockMasterSyncHoldProperties;
import io.groo.damda.support.time.UtcClockTestConfig;
import io.groo.damda.stock.service.dto.StockMasterSyncContext;
import io.groo.damda.stock.type.StockMasterSyncTrigger;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult;
import io.groo.damda.stock.service.dto.StockMasterDeriveResult.MarketResult;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockMasterSyncMarketStatus;
import io.groo.damda.stock.type.StockSecurityType;
import io.groo.damda.support.stock.StockMasterFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 새 동기화 경로 통합 — PR-A 의 실제 파일 픽스처를 원천으로 적재(그림자 대사 없이)하고 파생을 돌려 H2 의 종목 마스터 · 원천을 본다.
 *
 * <p>픽스처 미국 10종목은 전부 두 소스에 겹치거나(AAPL · SPY …) 한투에만 있다(AGM/A). 나무에만 있는 미국 종목은
 * 원천 한 행을 직접 넣어 본다. 상해 600519 · 홍콩 00700 · 호주 BRK 는 나무에만 있다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        StockMasterSourceQueryDslRepository.class, StockMasterQueryDslRepository.class,
        StockMasterDerivationWriter.class, StockMasterDeriver.class, StockMasterHoldJudge.class,
        StockMasterSyncHoldService.class, StockMasterSyncHoldQueryDslRepository.class, StockMasterSyncHoldProperties.class,
        UtcClockTestConfig.class})
@ActiveProfiles("test")
class StockMasterDeriverTest {

    private static final Map<MasterFile, String> FIXTURES = Map.ofEntries(
        Map.entry(MasterFile.KIS_KOSPI, "kospi_code.mst"),
        Map.entry(MasterFile.KIS_KOSDAQ, "kosdaq_code.mst"),
        Map.entry(MasterFile.KIS_KONEX, "konex_code.mst"),
        Map.entry(MasterFile.KIS_KRX_IDX, "idxcode.mst"),
        Map.entry(MasterFile.KIS_NAS, "nasmst.cod"),
        Map.entry(MasterFile.KIS_NYS, "nysmst.cod"),
        Map.entry(MasterFile.KIS_AMS, "amsmst.cod"),
        Map.entry(MasterFile.KIS_SHI, "shimst.cod"),
        Map.entry(MasterFile.KIS_SZS, "szsmst.cod"),
        Map.entry(MasterFile.NH_DOMESTIC, "m_new_stock.mst"),
        Map.entry(MasterFile.NH_OVERSEAS, "m_gtsstock.mst"));

    private final InstrumentMasterParsers parsers = new InstrumentMasterParsers(List.of(
        new KisDomesticStockParser(), new KisDomesticIndexParser(), new KisOverseasParser(),
        new NhDomesticStockParser(), new NhOverseasParser()));

    @Autowired private TestEntityManager em;
    @Autowired private StockMasterRepository stockMasterRepository;
    @Autowired private StockMasterSourceRepository sourceRepository;
    @Autowired private StockMasterDeriver deriver;

    private StockMasterSourceSynchronizer sourceSynchronizer;

    @BeforeEach
    void setUp() {
        sourceSynchronizer = new StockMasterSourceSynchronizer(sourceRepository, new ServiceClock("Asia/Seoul"));
    }

    private static byte[] fixture(String name) {
        try (InputStream in = StockMasterDeriverTest.class.getResourceAsStream("/stock/master/" + name)) {
            if (in == null) {
                throw new IllegalStateException("픽스처 없음: " + name);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 픽스처 파일을 전부 원천으로 적재한다. {@code extraNh} 는 나무 해외 파일에 덧붙인다. */
    private void loadSources(SourceRecord... extraNh) {
        FIXTURES.forEach((file, name) -> {
            List<SourceRecord> sources = new java.util.ArrayList<>(parsers.parse(file, fixture(name)).records());
            if (file == MasterFile.NH_OVERSEAS) {
                sources.addAll(List.of(extraNh));
            }
            sourceSynchronizer.sync(file, sources);
        });
        em.flush();
    }

    private StockMaster persistOld(StockMarket market, String symbol, String nameKr) {
        StockMaster stock = StockMasterFixtures.stock(market, symbol, null,
            nameKr, null, StockSecurityType.STOCK, "USD");
        return stockMasterRepository.save(stock);
    }

    private StockMaster master(StockMarket market, String symbol) {
        return stockMasterRepository.findAllByMarketIncludingInactive(market).stream()
            .filter(s -> s.getSymbol().equals(symbol)).findFirst().orElseThrow();
    }

    private StockMasterSource source(MasterFile file, String symbol) {
        return sources(file).stream()
            .filter(s -> s.getSourceSymbol().equals(symbol)).findFirst().orElseThrow();
    }

    private List<StockMasterSource> sources(MasterFile file) {
        return em.getEntityManager()
            .createQuery("select s from StockMasterSource s where s.masterFile = :file", StockMasterSource.class)
            .setParameter("file", file)
            .getResultList();
    }

    private StockMasterDeriveResult derive() {
        StockMasterDeriveResult result = deriver.derive(new StockMasterSyncContext(StockMasterSyncTrigger.BACKFILL, null));
        em.flush();
        em.clear();
        return result;
    }

    private static MarketResult marketResult(StockMasterDeriveResult result, StockMarket market) {
        return result.markets().stream().filter(m -> m.market() == market).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("원천이 비면 아무것도 하지 않는다")
    void skipsWithoutSources() {
        StockMaster kept = persistOld(StockMarket.US, "KEEP", "남는다");
        em.flush();

        StockMasterDeriveResult result = derive();

        assertThat(result.skipped()).isTrue();
        assertThat(result.sourceCount()).isZero();
        assertThat(result.markets()).isEmpty();
        assertThat(master(StockMarket.US, "KEEP").isActive()).isTrue();
        assertThat(kept.getRowId()).isNotNull();
    }

    @Test
    @DisplayName("합집합으로 만들고 칸별 정본을 채운다 — 미국은 US 하나, 거래소는 나무 기준")
    void createsUnionWithCanonicalFields() {
        loadSources();

        StockMasterDeriveResult result = derive();

        assertThat(result.skipped()).isFalse();
        assertThat(result.failedMarkets()).isZero();
        assertThat(stockMasterRepository.findAllByMarketIncludingInactive(StockMarket.US))
            .extracting(StockMaster::getSymbol)
            .containsExactlyInAnyOrder("AAPL", "BRK/B", "ABR/D", "AAC/UN", "AGM/A", "SPY", "CFR", "ET/I", "AECO", "AAAA");

        StockMaster aapl = master(StockMarket.US, "AAPL");
        assertThat(aapl.getCountryCode()).isEqualTo("US");
        assertThat(aapl.getNameKr()).isEqualTo("애플");
        assertThat(aapl.getNameSource()).isEqualTo("NH");
        assertThat(aapl.getNameEn()).isEqualTo("APPLE INC");
        assertThat(aapl.getExchangeCode()).isEqualTo("NASDAQ");
        assertThat(aapl.getStandardCode()).isEqualTo("US0378331005");
        assertThat(aapl.getCurrency()).isEqualTo("USD");
        assertThat(aapl.getPriceDecimals()).isEqualTo(4);
        assertThat(aapl.getSecurityType()).isEqualTo(StockSecurityType.STOCK);

        // 한글명 3단계 — 나무에 한글 없음 → 한투 / 둘 다 없음 → 영문
        assertThat(master(StockMarket.US, "ABR/D").getNameSource()).isEqualTo("KIS");
        StockMaster spy = master(StockMarket.US, "SPY");
        assertThat(spy.getNameSource()).isEqualTo("EN");
        assertThat(spy.getNameKr()).isEqualTo("STATE STREET SPDR S&P 500 ETF");   // 영문명은 한투가 이긴다
        assertThat(spy.getNameEn()).isEqualTo("STATE STREET SPDR S&P 500 ETF");
        assertThat(spy.getExchangeCode()).isEqualTo("NYSE");     // KIS 는 AMS 지만 나무 NYY 가 이긴다
        assertThat(spy.getSecurityType()).isEqualTo(StockSecurityType.ETF);
        assertThat(master(StockMarket.US, "CFR").getExchangeCode()).isEqualTo("TXSE");
        assertThat(master(StockMarket.US, "AAAA").getExchangeCode()).isEqualTo("CBOE");
        StockMaster agm = master(StockMarket.US, "AGM/A");        // 한투에만 있다
        assertThat(agm.getExchangeCode()).isEqualTo("NYSE");
        assertThat(agm.getStandardCode()).isNull();
        assertThat(agm.getPriceDecimals()).isEqualTo(4);

        // 나무에만 있는 해외 시장 · 종목
        StockMaster moutai = master(StockMarket.SHS, "600519");
        assertThat(moutai.getNameKr()).isEqualTo("귀주모태주");
        assertThat(moutai.getCurrency()).isEqualTo("CNY");
        assertThat(moutai.getExchangeCode()).isEqualTo("SHS");
        assertThat(master(StockMarket.HKS, "00700").getPriceDecimals()).isEqualTo(3);
        assertThat(master(StockMarket.ASX, "BRK").getCurrency()).isEqualTo("AUD");
        // 상해지수와 심천 주식은 따로
        assertThat(master(StockMarket.SHI, "000001").getSecurityType()).isEqualTo(StockSecurityType.INDEX);
        StockMaster pingAn = master(StockMarket.SZS, "000001");
        assertThat(pingAn.getPriceDecimals()).isEqualTo(2);       // 나무 2 가 한투 3 을 이긴다
        assertThat(pingAn.getStandardCode()).isEqualTo("CNE000000040");

        // 국내 — 한글명 · ISIN 은 한투, 영문명 · NXT 는 나무(한투 국내 파일엔 영문명이 없다)
        StockMaster samsung = master(StockMarket.KOSPI, "005930");
        assertThat(samsung.getNameKr()).isEqualTo("삼성전자");
        assertThat(samsung.getNameSource()).isEqualTo("KIS");
        assertThat(samsung.getStandardCode()).isEqualTo("KR7005930003");
        assertThat(samsung.getNxtTradable()).isEqualTo(YNType.Y);
        assertThat(samsung.getNameEn()).isNotBlank();
        assertThat(samsung.getExchangeCode()).isEqualTo("KOSPI");
        assertThat(master(StockMarket.KOSPI, "500067").getSecurityType()).isNotNull();   // Q 접두사를 뗀 ETN
        assertThat(master(StockMarket.KRX_IDX, "0001").getExchangeCode()).isEqualTo("KRX_IDX");

        // 원천에 실제 대사 결과 — 만든 행이면 CREATED
        StockMasterSource kisAapl = source(MasterFile.KIS_NAS, "AAPL");
        StockMasterSource nhAapl = source(MasterFile.NH_OVERSEAS, "AAPL");
        assertThat(kisAapl.getMatchStatus()).isEqualTo(SourceMatchStatus.CREATED);
        assertThat(kisAapl.getStockMasterRowId()).isEqualTo(aapl.getRowId());
        assertThat(nhAapl.getStockMasterRowId()).isEqualTo(aapl.getRowId());
        assertThat(source(MasterFile.NH_OVERSEAS, "BRK.B").getStockMasterRowId())
            .isEqualTo(master(StockMarket.US, "BRK/B").getRowId());
        assertThat(sources(MasterFile.NH_OVERSEAS))
            .allSatisfy(s -> assertThat(s.getMatchStatus()).isEqualTo(SourceMatchStatus.CREATED));
    }

    @Test
    @DisplayName("기존 행은 달라진 칸만 고치고 MATCHED · 활성 원천이 없는 행은 비활성 · KRX 금시장은 그대로")
    void updatesDeactivatesAndKeepsGold() {
        StockMaster aapl = persistOld(StockMarket.US, "AAPL", "애플");
        StockMaster gone = persistOld(StockMarket.US, "GONE", "상장폐지");
        // 예전 규칙(나무 먼저)으로 채워진 영문명 — 다음 파생에서 한투 영문명으로 바뀌어야 한다
        StockMaster oldSpy = stockMasterRepository.save(StockMasterFixtures.stock(StockMarket.US, "SPY", null, "STATE STREET SPDR S&P 500 TRUST ETF",
            "STATE STREET SPDR S&P 500 TRUST ETF", StockSecurityType.ETF, "USD"));
        StockMaster gold = stockMasterRepository.save(StockMasterFixtures.stock(StockMarket.KRX_GOLD, "M04020000", null, "금 99.99_1Kg", null, StockSecurityType.COMMODITY, "KRW"));
        em.flush();
        loadSources();

        StockMasterDeriveResult result = derive();

        StockMaster updated = master(StockMarket.US, "AAPL");
        assertThat(updated.getRowId()).isEqualTo(aapl.getRowId());
        assertThat(updated.getExchangeCode()).isEqualTo("NASDAQ");
        assertThat(updated.getNameEn()).isEqualTo("APPLE INC");
        StockMaster spy = master(StockMarket.US, "SPY");
        assertThat(spy.getRowId()).isEqualTo(oldSpy.getRowId());
        assertThat(spy.getNameEn()).isEqualTo("STATE STREET SPDR S&P 500 ETF");
        assertThat(spy.getNameKr()).isEqualTo("STATE STREET SPDR S&P 500 ETF");
        assertThat(master(StockMarket.US, "GONE").isActive()).isFalse();
        StockMaster goldAfter = master(StockMarket.KRX_GOLD, "M04020000");
        assertThat(goldAfter.isActive()).isTrue();
        assertThat(goldAfter.getExchangeCode()).isNull();
        assertThat(goldAfter.getRowId()).isEqualTo(gold.getRowId());
        assertThat(result.deactivated()).isEqualTo(1);
        assertThat(source(MasterFile.KIS_NAS, "AAPL").getMatchStatus()).isEqualTo(SourceMatchStatus.MATCHED);
        assertThat(gone.getRowId()).isNotNull();

        // 시장 결과 — 파일 출처 시장마다 한 줄(변경 없는 · 빈 시장 포함), KRX 금시장은 없다
        assertThat(result.sourceCount()).isPositive();
        assertThat(result.markets()).extracting(MarketResult::market)
            .containsExactlyInAnyOrder(Arrays.stream(StockMarket.values()).filter(StockMarket::isFileSourced)
                .toArray(StockMarket[]::new));
        MarketResult us = marketResult(result, StockMarket.US);
        assertThat(us.status()).isEqualTo(StockMasterSyncMarketStatus.APPLIED);
        assertThat(us.activeBefore()).isEqualTo(3);       // AAPL · GONE · SPY — 금시장은 다른 시장
        assertThat(us.deactivated()).isEqualTo(1);
        assertThat(us.updated()).isEqualTo(2);            // AAPL · SPY
        assertThat(us.rematched()).isPositive();
        assertThat(result.markets()).filteredOn(m -> m.status() == StockMasterSyncMarketStatus.SKIPPED_EMPTY)
            .allSatisfy(m -> assertThat(m.activeBefore()).isNull());

        // 두 번째 — 바뀐 게 없으면 손대지 않는다. 만든 행을 가리키는 CREATED 는 지킨다
        StockMasterDeriveResult again = derive();

        assertThat(again.inserted()).isZero();
        assertThat(again.updated()).isZero();
        assertThat(again.deactivated()).isZero();
        assertThat(again.markets()).extracting(MarketResult::status)
            .containsOnly(StockMasterSyncMarketStatus.UNCHANGED, StockMasterSyncMarketStatus.SKIPPED_EMPTY);
        assertThat(marketResult(again, StockMarket.US).activeBefore())
            .isEqualTo(Math.toIntExact(stockMasterRepository.findAllByMarketIncludingInactive(StockMarket.US).stream()
                .filter(StockMaster::isActive).count()));
        assertThat(source(MasterFile.KIS_NYS, "AGM/A").getMatchStatus()).isEqualTo(SourceMatchStatus.CREATED);
        assertThat(source(MasterFile.KIS_NAS, "AAPL").getMatchStatus()).isEqualTo(SourceMatchStatus.MATCHED);
    }

    @Test
    @DisplayName("나무에만 있는 미국 종목도 만들고(gIssue 접기), 비활성 행은 원천에 다시 나타나면 되살린다")
    void nhOnlyUsAndRevive() {
        StockMaster dormant = persistOld(StockMarket.US, "AGM/A", "옛 이름");
        dormant.deactivate();
        em.flush();
        loadSources(new SourceRecord("NQQ", "NEWX", "US0000000001", "", "NEW X ETF", "13", "USD",
            Map.of("sDecimalPoint", "4")));

        derive();

        StockMaster newx = master(StockMarket.US, "NEWX");
        assertThat(newx.getSecurityType()).isEqualTo(StockSecurityType.ETF);
        assertThat(newx.getNameKr()).isEqualTo("NEW X ETF");
        assertThat(newx.getNameSource()).isEqualTo("EN");
        assertThat(newx.getExchangeCode()).isEqualTo("NASDAQ");
        assertThat(newx.getPriceDecimals()).isEqualTo(4);
        StockMaster revived = master(StockMarket.US, "AGM/A");
        assertThat(revived.isActive()).isTrue();
        assertThat(revived.getNameKr()).isEqualTo("페더럴 애그리컬처럴 모기지 A");
        assertThat(revived.getRowId()).isEqualTo(dormant.getRowId());
    }

    @Test
    @DisplayName("거래소를 옮길 종목이 한투 호치민 파일에 먼저 실린 동안 — 나무가 아직 HNX 면 활성 HSX 행은 비활성, 호치민 원천은 IGNORED")
    void kisCrossFileDuplicateDeactivatesEarlyHsx() {
        StockMaster earlyHsx = stockMasterRepository.save(StockMasterFixtures.stock(StockMarket.HSX, "PVS", null,
            "하노이종목", "HANOI CO", StockSecurityType.STOCK, "VND"));
        em.flush();
        loadSources(
            new SourceRecord("HSX", "VNM", "VN000000VNM0", "비나밀크", "VINAMILK", "01", "VND", Map.of()),
            new SourceRecord("HNX", "PVS", "VN000000PVS0", "하노이종목", "HANOI CO ORD", "01", "VND", Map.of()));
        sourceSynchronizer.sync(MasterFile.KIS_HSX, List.of(
            new SourceRecord("HSX", "VNM", null, "비나밀크", "VINAMILK", "2", "VND", Map.of()),
            new SourceRecord("HSX", "PVS", null, "하노이종목", "HANOI CO", "2", "VND", Map.of())));
        sourceSynchronizer.sync(MasterFile.KIS_HNX, List.of(
            new SourceRecord("HNX", "PVS", null, "하노이종목", "HANOI CO", "2", "VND", Map.of())));
        em.flush();

        derive();

        StockMaster hsxPvs = master(StockMarket.HSX, "PVS");
        assertThat(hsxPvs.getRowId()).isEqualTo(earlyHsx.getRowId());
        assertThat(hsxPvs.isActive()).isFalse();
        assertThat(hsxPvs.isDeleted()).isFalse();
        assertThat(master(StockMarket.HSX, "VNM").isActive()).isTrue();
        assertThat(master(StockMarket.HNX, "PVS").isActive()).isTrue();
        StockMasterSource kisHsxPvs = source(MasterFile.KIS_HSX, "PVS");
        assertThat(kisHsxPvs.getMatchStatus()).isEqualTo(SourceMatchStatus.IGNORED);
        assertThat(kisHsxPvs.getStockMasterRowId()).isNull();
        assertThat(source(MasterFile.KIS_HNX, "PVS").getMatchStatus()).isNotEqualTo(SourceMatchStatus.IGNORED);
    }

    @Test
    @DisplayName("운영자가 지운 행은 되살리지 않고 그 원천을 IGNORED 로 둔다 · 모르는 거래소 원천도 IGNORED")
    void deletedRowAndUnknownExchange() {
        StockMaster deleted = persistOld(StockMarket.US, "AAPL", "애플");
        em.getEntityManager().createQuery("update StockMaster s set s.isDeleted = :y where s.rowId = :id")
            .setParameter("y", YNType.Y).setParameter("id", deleted.getRowId()).executeUpdate();
        em.clear();
        loadSources(new SourceRecord("XXX", "ZZZ", null, "모름", "UNKNOWN", "01", "USD", Map.of()));

        derive();

        assertThat(master(StockMarket.US, "AAPL").isDeleted()).isTrue();
        StockMasterSource kisAapl = source(MasterFile.KIS_NAS, "AAPL");
        assertThat(kisAapl.getMatchStatus()).isEqualTo(SourceMatchStatus.IGNORED);
        assertThat(kisAapl.getStockMasterRowId()).isNull();
        assertThat(source(MasterFile.NH_OVERSEAS, "ZZZ").getMatchStatus()).isEqualTo(SourceMatchStatus.IGNORED);
    }
}
