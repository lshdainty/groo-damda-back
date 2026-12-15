package io.groo.damda.stock.service;

import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.client.dto.ParsedMasterFile;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.client.parser.InstrumentMasterParsers;
import io.groo.damda.stock.client.parser.KisDomesticIndexParser;
import io.groo.damda.stock.client.parser.KisDomesticStockParser;
import io.groo.damda.stock.client.parser.KisOverseasParser;
import io.groo.damda.stock.client.parser.NhDomesticStockParser;
import io.groo.damda.stock.client.parser.NhOverseasParser;
import io.groo.damda.stock.repository.StockMasterRepository.MatchKey;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 새 대사 규칙(그림자) — 원천 레코드가 지금의 종목 마스터 어느 행에 대응하는가.
 *
 * <p>규칙이 막으려는 실제 사고를 하나씩 본다: BTQ 가 KIS AMS 와 겹친 중복, 상해지수 000001 과 심천 주식 000001 의
 * 충돌, NH 와 KIS 의 티커 표기 차이, 종목 마스터에 시장이 없는 TXQ.
 */
class SourceMatcherTest {

    private static final AtomicLong IDS = new AtomicLong(1);

    private static MatchKey kis(StockMarket market, String symbol) {
        return key(market, symbol, StockSecurityType.STOCK, MasterSource.KIS);
    }

    private static MatchKey key(StockMarket market, String symbol, StockSecurityType type, MasterSource source) {
        return new MatchKey(IDS.getAndIncrement(), market.getCountryCode(), market, symbol, type, source.name());
    }

    private static SourceRecord src(String market, String symbol) {
        return src(market, symbol, null);
    }

    private static SourceRecord src(String market, String symbol, String type) {
        return new SourceRecord(market, symbol, null, null, null, type, null, Map.of());
    }

    private static SourceMatcher.Result match(SourceMatcher matcher, MasterFile file, SourceRecord record) {
        return matcher.match(file, record, SourceMatcher.matchSymbol(file, record));
    }

    @Nested
    @DisplayName("미국 — 거래소와 상관없이 KIS 표기 심볼로")
    class Us {

        @Test
        @DisplayName("BTQ 와 AMS 에 같은 심볼이 있으면 BTQ 가 아닌 쪽(AMS)이다 — BTQ 행은 겹친 중복")
        void prefersNonBtqOverBtq() {
            MatchKey ams = kis(StockMarket.AMS, "AAAA");
            MatchKey btq = key(StockMarket.BTQ, "AAAA", StockSecurityType.ETF, MasterSource.NH);
            SourceMatcher matcher = SourceMatcher.of(List.of(btq, ams));

            assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("BTQ", "AAAA")))
                .isEqualTo(new SourceMatcher.Result(ams.rowId(), SourceMatchStatus.MATCHED));
            assertThat(match(matcher, MasterFile.KIS_AMS, src("AMS", "AAAA", "3")).stockMasterRowId())
                .isEqualTo(ams.rowId());
        }

        @Test
        @DisplayName("BTQ 행만 있으면 그 행이다")
        void btqOnly() {
            MatchKey btq = key(StockMarket.BTQ, "AAPW", StockSecurityType.STOCK, MasterSource.NH);

            assertThat(match(SourceMatcher.of(List.of(btq)), MasterFile.NH_OVERSEAS, src("BTQ", "AAPW")))
                .isEqualTo(new SourceMatcher.Result(btq.rowId(), SourceMatchStatus.MATCHED));
        }

        @Test
        @DisplayName("NH 표기(BRK_B · BRK.B · ABR_PD · AAC.U)가 KIS 표기(BRK/B · ABR/D · AAC/UN) 행에 맞는다")
        void nhNotation() {
            MatchKey brk = kis(StockMarket.NYS, "BRK/B");
            MatchKey abr = kis(StockMarket.NYS, "ABR/D");
            MatchKey aac = kis(StockMarket.NYS, "AAC/UN");
            SourceMatcher matcher = SourceMatcher.of(List.of(brk, abr, aac));

            assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("NYY", "BRK_B")).stockMasterRowId()).isEqualTo(brk.rowId());
            assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("NYY", "BRK.B")).stockMasterRowId()).isEqualTo(brk.rowId());
            assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("NYY", "ABR_PD")).stockMasterRowId()).isEqualTo(abr.rowId());
            assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("NYY", "AAC.U")).stockMasterRowId()).isEqualTo(aac.rowId());
        }

        @Test
        @DisplayName("NH 가 만든 미국 행(PNK)은 NH 표기라 KIS 표기로 바꿔 색인한다")
        void nhCreatedRowIsNormalized() {
            MatchKey pnk = key(StockMarket.PNK, "XYZ.WS", StockSecurityType.STOCK, MasterSource.NH);

            assertThat(match(SourceMatcher.of(List.of(pnk)), MasterFile.NH_OVERSEAS, src("PNK", "XYZ.WS")).stockMasterRowId())
                .isEqualTo(pnk.rowId());
        }

        @Test
        @DisplayName("TXQ 는 종목 마스터 시장이 없지만 미국이라 AMS 행에 맞는다 — IGNORED 가 아니다")
        void txqMatchesUs() {
            MatchKey aeco = kis(StockMarket.AMS, "AECO");

            assertThat(match(SourceMatcher.of(List.of(aeco)), MasterFile.NH_OVERSEAS, src("TXQ", "AECO")))
                .isEqualTo(new SourceMatcher.Result(aeco.rowId(), SourceMatchStatus.MATCHED));
        }

        @Test
        @DisplayName("BTQ 아닌 활성 후보가 둘이면 AMBIGUOUS, 없으면 UNMATCHED")
        void ambiguousAndUnmatched() {
            SourceMatcher matcher = SourceMatcher.of(List.of(kis(StockMarket.NAS, "DUP"), kis(StockMarket.NYS, "DUP")));

            assertThat(match(matcher, MasterFile.KIS_NAS, src("NAS", "DUP", "2")).status())
                .isEqualTo(SourceMatchStatus.AMBIGUOUS);
            assertThat(match(matcher, MasterFile.KIS_NAS, src("NAS", "NONE", "2")))
                .isEqualTo(new SourceMatcher.Result(null, SourceMatchStatus.UNMATCHED));
        }
    }

    @Test
    @DisplayName("상해지수 SHI 000001 과 심천 주식 SZS 000001 은 서로 맞지 않는다 — 국가가 아니라 시장 · 지수로 가른다")
    void indexDoesNotCollideWithStock() {
        MatchKey shi = key(StockMarket.SHI, "000001", StockSecurityType.INDEX, MasterSource.KIS);
        MatchKey szs = kis(StockMarket.SZS, "000001");
        SourceMatcher matcher = SourceMatcher.of(List.of(shi, szs));

        assertThat(match(matcher, MasterFile.KIS_SHI, src("SHI", "000001", "1")).stockMasterRowId()).isEqualTo(shi.rowId());
        assertThat(match(matcher, MasterFile.KIS_SZS, src("SZS", "000001", "2")).stockMasterRowId()).isEqualTo(szs.rowId());
        assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("SHZ", "000001")).stockMasterRowId()).isEqualTo(szs.rowId());
        // 상해 거래소(SHC)에는 000001 주식이 없다 — 지수 행에 붙으면 안 된다
        assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("SHC", "000001")).status())
            .isEqualTo(SourceMatchStatus.UNMATCHED);
    }

    @Test
    @DisplayName("국내 — KIS ETN 접두사를 벗기고, NH 시장구분 A(ETN)도 같은 코스피 행에 맞는다")
    void domestic() {
        MatchKey etn = kis(StockMarket.KOSPI, "500067");
        MatchKey idx = key(StockMarket.KRX_IDX, "0001", StockSecurityType.INDEX, MasterSource.KIS);
        SourceMatcher matcher = SourceMatcher.of(List.of(etn, idx));

        assertThat(match(matcher, MasterFile.KIS_KOSPI, src("KOSPI", "Q500067", "EN")).stockMasterRowId()).isEqualTo(etn.rowId());
        assertThat(match(matcher, MasterFile.NH_DOMESTIC, src("A", "500067")).stockMasterRowId()).isEqualTo(etn.rowId());
        assertThat(match(matcher, MasterFile.KIS_KRX_IDX, src("KRX_IDX", "0001")).stockMasterRowId()).isEqualTo(idx.rowId());
    }

    @Test
    @DisplayName("모르는 원천 시장 코드만 IGNORED 다")
    void unknownCodesAreIgnored() {
        SourceMatcher matcher = SourceMatcher.of(List.of());

        assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("ZZZ", "AAPL")).status()).isEqualTo(SourceMatchStatus.IGNORED);
        assertThat(match(matcher, MasterFile.NH_DOMESTIC, src("9", "005930")).status()).isEqualTo(SourceMatchStatus.IGNORED);
        assertThat(match(matcher, MasterFile.NH_OVERSEAS, src("GER", "SAP")).status()).isEqualTo(SourceMatchStatus.UNMATCHED);
    }

    @Test
    @DisplayName("파일별로 읽을 종목 마스터 국가 · 미국 범위 판정")
    void countriesAndUsScope() {
        assertThat(SourceMatcher.countriesFor(MasterFile.KIS_NAS)).containsExactly("US");
        assertThat(SourceMatcher.countriesFor(MasterFile.NH_DOMESTIC)).containsExactly("KR");
        assertThat(SourceMatcher.countriesFor(MasterFile.NH_OVERSEAS))
            .contains("US", "CN", "JP", "HK", "VN", "AU", "DE", "GB", "ID").doesNotContain("KR");

        assertThat(SourceMatcher.isUs(MasterFile.KIS_AMS, "AMS")).isTrue();
        assertThat(SourceMatcher.isUs(MasterFile.KIS_TSE, "TSE")).isFalse();
        assertThat(SourceMatcher.isUs(MasterFile.NH_OVERSEAS, "TXQ")).isTrue();
        assertThat(SourceMatcher.isUs(MasterFile.NH_OVERSEAS, "HKG")).isFalse();
        assertThat(SourceMatcher.isUs(MasterFile.NH_DOMESTIC, "1")).isFalse();
    }

    /**
     * 실제 파일 행끼리 — KIS 픽스처로 종목 마스터를 세우고(NH 소유 시장 BTQ · ASX 는 NH 가 만든다),
     * NH 해외 픽스처 13행을 대사한다.
     */
    @Test
    @DisplayName("실제 파일 행 — NH 해외 13행이 기대한 KIS 행에 맞는다")
    void realFixtures() {
        InstrumentMasterParsers parsers = new InstrumentMasterParsers(List.of(
            new KisDomesticStockParser(), new KisDomesticIndexParser(), new KisOverseasParser(),
            new NhDomesticStockParser(), new NhOverseasParser()));
        List<MatchKey> master = new ArrayList<>();
        Map<MasterFile, String> kisFixtures = Map.of(MasterFile.KIS_NAS, "nasmst.cod", MasterFile.KIS_NYS, "nysmst.cod",
            MasterFile.KIS_AMS, "amsmst.cod", MasterFile.KIS_SHI, "shimst.cod", MasterFile.KIS_SZS, "szsmst.cod");
        kisFixtures.forEach((file, name) -> {
            for (InstrumentRecord r : parsers.parse(file, fixture(name))) {
                master.add(key(r.market(), r.symbol(), r.securityType(), MasterSource.KIS));
            }
        });
        ParsedMasterFile nh = parsers.parseFull(MasterFile.NH_OVERSEAS, fixture("m_gtsstock.mst"));
        for (InstrumentRecord r : nh.instruments()) {
            if (r.market().isOwnedBy(MasterSource.NH)) {
                master.add(key(r.market(), r.symbol(), r.securityType(), MasterSource.NH));
            }
        }
        SourceMatcher matcher = SourceMatcher.of(master);

        Map<String, String> matched = new java.util.LinkedHashMap<>();
        for (SourceRecord s : nh.sources()) {
            SourceMatcher.Result result = match(matcher, MasterFile.NH_OVERSEAS, s);
            String target = result.status() != SourceMatchStatus.MATCHED ? result.status().name()
                : master.stream().filter(m -> m.rowId().equals(result.stockMasterRowId()))
                    .map(m -> m.market() + ":" + m.symbol()).findFirst().orElseThrow();
            matched.put(s.key(), target);
        }

        assertThat(matched).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
            Map.entry("NQQ:AAPL", "NAS:AAPL"),
            Map.entry("NYY:BRK.B", "NYS:BRK/B"),
            Map.entry("NYY:ABR_PD", "NYS:ABR/D"),
            Map.entry("NYY:AAC.U", "NYS:AAC/UN"),
            Map.entry("NYY:SPY", "AMS:SPY"),
            Map.entry("TXQ:AECO", "AMS:AECO"),
            Map.entry("TXQ:CFR", "AMS:CFR"),
            Map.entry("TXQ:ET_PI", "AMS:ET/I"),
            Map.entry("BTQ:AAAA", "AMS:AAAA"),
            Map.entry("SHC:600519", "UNMATCHED"),
            Map.entry("SHZ:000001", "SZS:000001"),
            Map.entry("HKG:00700", "UNMATCHED"),
            Map.entry("ASX:BRK", "ASX:BRK")));
    }

    private static byte[] fixture(String name) {
        try (InputStream in = SourceMatcherTest.class.getResourceAsStream("/stock/master/" + name)) {
            if (in == null) {
                throw new IllegalStateException("픽스처 없음: " + name);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
