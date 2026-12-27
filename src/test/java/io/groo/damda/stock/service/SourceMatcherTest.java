package io.groo.damda.stock.service;

import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.client.parser.InstrumentMasterParsers;
import io.groo.damda.stock.client.parser.KisDomesticIndexParser;
import io.groo.damda.stock.client.parser.KisDomesticStockParser;
import io.groo.damda.stock.client.parser.KisOverseasParser;
import io.groo.damda.stock.client.parser.NhDomesticStockParser;
import io.groo.damda.stock.client.parser.NhOverseasParser;
import io.groo.damda.stock.type.MasterFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 대사 심볼 — 원천 레코드를 KIS 표기로 맞춘다. 상장으로 묶는 대사 자체는 {@link ListingPlannerTest} 가 본다.
 */
class SourceMatcherTest {

    private static SourceRecord src(String market, String symbol) {
        return new SourceRecord(market, symbol, null, null, null, null, null, Map.of());
    }

    private static String matchSymbol(MasterFile file, String market, String symbol) {
        return SourceMatcher.matchSymbol(file, src(market, symbol));
    }

    @Test
    @DisplayName("NH 미국 표기(BRK_B · BRK.B · ABR_PD · AAC.U)를 KIS 표기(BRK/B · ABR/D · AAC/UN)로 바꾼다")
    void nhUsNotation() {
        assertThat(matchSymbol(MasterFile.NH_OVERSEAS, "NYY", "BRK_B")).isEqualTo("BRK/B");
        assertThat(matchSymbol(MasterFile.NH_OVERSEAS, "NYY", "BRK.B")).isEqualTo("BRK/B");
        assertThat(matchSymbol(MasterFile.NH_OVERSEAS, "NYY", "ABR_PD")).isEqualTo("ABR/D");
        assertThat(matchSymbol(MasterFile.NH_OVERSEAS, "NYY", "AAC.U")).isEqualTo("AAC/UN");
        assertThat(matchSymbol(MasterFile.NH_OVERSEAS, "PNK", "XYZ.WS")).isEqualTo(matchSymbol(MasterFile.NH_OVERSEAS, "NQQ", "XYZ.WS"));
    }

    @Test
    @DisplayName("미국 밖 NH 해외 · KIS 해외는 그대로, KIS 국내는 ETN 접두사를 벗긴다")
    void otherFormats() {
        assertThat(matchSymbol(MasterFile.NH_OVERSEAS, "LSE", "BRK.B")).isEqualTo("BRK.B");
        assertThat(matchSymbol(MasterFile.KIS_NYS, "NYS", "BRK/B")).isEqualTo("BRK/B");
        assertThat(matchSymbol(MasterFile.KIS_KOSPI, "KOSPI", "Q500067")).isEqualTo("500067");
        assertThat(matchSymbol(MasterFile.NH_DOMESTIC, "A", "500067")).isEqualTo("500067");
        assertThat(matchSymbol(MasterFile.KIS_KRX_IDX, "KRX_IDX", "0001")).isEqualTo("0001");
    }

    @Test
    @DisplayName("미국 범위 — KIS 미국 세 파일과 NH 미국 거래소(TXQ 포함)")
    void usScope() {
        assertThat(SourceMatcher.isUs(MasterFile.KIS_NAS, "NAS")).isTrue();
        assertThat(SourceMatcher.isUs(MasterFile.KIS_AMS, "AMS")).isTrue();
        assertThat(SourceMatcher.isUs(MasterFile.KIS_TSE, "TSE")).isFalse();
        assertThat(SourceMatcher.isUs(MasterFile.NH_OVERSEAS, "TXQ")).isTrue();
        assertThat(SourceMatcher.isUs(MasterFile.NH_OVERSEAS, "BTQ")).isTrue();
        assertThat(SourceMatcher.isUs(MasterFile.NH_OVERSEAS, "HKG")).isFalse();
        assertThat(SourceMatcher.isUs(MasterFile.NH_DOMESTIC, "1")).isFalse();
    }

    /** 실제 파일 행끼리 — NH 해외 픽스처의 미국 행 대사 심볼이 KIS 미국 픽스처 심볼과 맞는다(표기 차이가 남지 않는다). */
    @Test
    @DisplayName("실제 파일 행 — NH 미국 행의 대사 심볼이 KIS 미국 행 심볼에 있다")
    void realFixtures() {
        InstrumentMasterParsers parsers = new InstrumentMasterParsers(List.of(
            new KisDomesticStockParser(), new KisDomesticIndexParser(), new KisOverseasParser(),
            new NhDomesticStockParser(), new NhOverseasParser()));
        Set<String> kisUs = new HashSet<>();
        Map<MasterFile, String> kisFixtures = Map.of(MasterFile.KIS_NAS, "nasmst.cod", MasterFile.KIS_NYS, "nysmst.cod",
            MasterFile.KIS_AMS, "amsmst.cod");
        kisFixtures.forEach((file, name) -> {
            for (SourceRecord r : parsers.parse(file, fixture(name)).records()) {
                kisUs.add(SourceMatcher.matchSymbol(file, r));
            }
        });

        Map<String, String> nhUs = new LinkedHashMap<>();
        for (SourceRecord s : parsers.parse(MasterFile.NH_OVERSEAS, fixture("m_gtsstock.mst")).records()) {
            if (SourceMatcher.isUs(MasterFile.NH_OVERSEAS, s.sourceMarket())) {
                nhUs.put(s.key(), SourceMatcher.matchSymbol(MasterFile.NH_OVERSEAS, s));
            }
        }

        assertThat(nhUs).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
            Map.entry("NQQ:AAPL", "AAPL"),
            Map.entry("NYY:BRK.B", "BRK/B"),
            Map.entry("NYY:ABR_PD", "ABR/D"),
            Map.entry("NYY:AAC.U", "AAC/UN"),
            Map.entry("NYY:SPY", "SPY"),
            Map.entry("TXQ:AECO", "AECO"),
            Map.entry("TXQ:CFR", "CFR"),
            Map.entry("TXQ:ET_PI", "ET/I"),
            Map.entry("BTQ:AAAA", "AAAA")));
        assertThat(kisUs).containsAll(nhUs.values());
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
