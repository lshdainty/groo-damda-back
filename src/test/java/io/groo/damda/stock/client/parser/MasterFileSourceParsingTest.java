package io.groo.damda.stock.client.parser;

import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.client.dto.ParsedMasterFile;
import io.groo.damda.stock.client.dto.SourceRecord;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.StockMarket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 원천 레코드 파싱 — 실제 파일에서 떼어 낸 행(바이트 그대로, CP949)으로 본다.
 *
 * <p>픽스처: {@code src/test/resources/stock/master/} — 2026-12-15 배포본에서 포맷마다 몇 행씩 잘라 왔다.
 * {@code m_gtsstock.mst} 만 구조 개정(166바이트, {@code @spec v2026.12.20}) 뒤 배포본에서 같은 종목 행으로 다시 떼었다.
 * 손으로 만든 행은 필드 경계가 맞는지 증명하지 못한다. 진짜 행에서 상장일자 · 대주가능 같은 끝 필드가
 * 제자리에 떨어지면 앞 필드 길이가 전부 맞다는 뜻이다.
 */
class MasterFileSourceParsingTest {

    private final InstrumentMasterParsers parsers = new InstrumentMasterParsers(List.of(
        new KisDomesticStockParser(), new KisDomesticIndexParser(), new KisOverseasParser(),
        new NhDomesticStockParser(), new NhOverseasParser()));

    private static byte[] fixture(String name) {
        try (InputStream in = MasterFileSourceParsingTest.class.getResourceAsStream("/stock/master/" + name)) {
            if (in == null) {
                throw new IllegalStateException("픽스처 없음: " + name);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private ParsedMasterFile parse(MasterFile file, String fixture) {
        return parsers.parseFull(file, fixture(fixture));
    }

    private static SourceRecord source(ParsedMasterFile parsed, String symbol) {
        return parsed.sources().stream().filter(s -> s.sourceSymbol().equals(symbol)).findFirst().orElseThrow();
    }

    @Nested
    @DisplayName("KIS 국내 .mst — 공식 스크립트 배치로 tail 전 필드")
    class KisDomestic {

        @Test
        @DisplayName("코스피 — 앞 3필드 + tail 70필드, 끝 필드(대주가능)까지 제자리")
        void kospi() {
            ParsedMasterFile parsed = parse(MasterFile.KIS_KOSPI, "kospi_code.mst");

            SourceRecord samsung = source(parsed, "005930");
            assertThat(samsung.sourceMarket()).isEqualTo("KOSPI");
            assertThat(samsung.standardCode()).isEqualTo("KR7005930003");
            assertThat(samsung.nameKr()).isEqualTo("삼성전자");
            assertThat(samsung.sourceType()).isEqualTo("ST");
            assertThat(samsung.currency()).isEqualTo("KRW");
            assertThat(samsung.payload()).hasSize(3 + 70);
            assertThat(samsung.payload().keySet()).startsWith("단축코드", "표준코드", "한글명", "그룹코드");
            assertThat(samsung.payload()).containsEntry("상장일자", "19750611")
                .containsEntry("시가총액규모", "1")
                .containsEntry("대주가능", "Y");
            assertThat(source(parsed, "069500").sourceType()).isEqualTo("EF");
        }

        @Test
        @DisplayName("ETN — 원천은 파일 코드(Q500067) 그대로, 종목 레코드는 접두사를 벗긴다")
        void etnKeepsRawCode() {
            ParsedMasterFile parsed = parse(MasterFile.KIS_KOSPI, "kospi_code.mst");

            SourceRecord etn = source(parsed, "Q500067");
            assertThat(etn.payload()).containsEntry("단축코드", "Q500067").containsEntry("상장일자", "20220613");
            assertThat(parsed.instruments()).extracting(InstrumentRecord::symbol).contains("500067")
                .doesNotContain("Q500067");
            // 9자리 펀드코드는 접두사 규칙 대상이 아니다
            assertThat(parsed.instruments()).extracting(InstrumentRecord::symbol).contains("F70100034");
        }

        @Test
        @DisplayName("코스닥 · 코넥스 — 시장마다 다른 배치(64 · 38필드)")
        void kosdaqAndKonex() {
            SourceRecord kosdaq = parse(MasterFile.KIS_KOSDAQ, "kosdaq_code.mst").sources().get(0);
            assertThat(kosdaq.sourceSymbol()).isEqualTo("900110");
            assertThat(kosdaq.sourceType()).isEqualTo("FS");
            assertThat(kosdaq.payload()).hasSize(3 + 64)
                .containsEntry("주식 상장 일자", "20100423")
                .containsEntry("대주가능여부", "N");

            SourceRecord konex = parse(MasterFile.KIS_KONEX, "konex_code.mst").sources().get(0);
            assertThat(konex.sourceSymbol()).isEqualTo("0061P0");
            assertThat(konex.sourceMarket()).isEqualTo("KONEX");
            assertThat(konex.payload()).hasSize(3 + 38)
                .containsEntry("주식 기준가", "000002420")
                .containsEntry("주식 상장 일자", "20261127");
        }

        @ParameterizedTest
        @EnumSource(value = MasterFile.class, names = {"KIS_KOSPI", "KIS_KOSDAQ", "KIS_KONEX"})
        @DisplayName("tail 배치 길이 == MasterFile.domesticTailLength (227 · 221 · 184)")
        void tailLengthMatchesMasterFile(MasterFile file) {
            assertThat(KisMasterLayouts.domesticTailOf(file).recordSize()).isEqualTo(file.getDomesticTailLength());
        }

        @Test
        @DisplayName("국내 주식 파일이 아니면 tail 배치를 묻지 못한다")
        void tailOfOtherFileFails() {
            assertThatThrownBy(() -> KisMasterLayouts.domesticTailOf(MasterFile.KIS_NAS))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("KIS 업종지수 — 채움 행 99999 는 원천에도 넣지 않는다")
    void kisIndex() {
        ParsedMasterFile parsed = parse(MasterFile.KIS_KRX_IDX, "idxcode.mst");

        assertThat(parsed.sources()).extracting(SourceRecord::sourceSymbol).containsExactly("0001", "0002", "0003");
        assertThat(parsed.sources().get(0).payload())
            .containsExactly(Map.entry("시장구분", "0"), Map.entry("업종코드", "0001"), Map.entry("업종명", "종합"));
        assertThat(parsed.sources().get(0).sourceMarket()).isEqualTo("KRX_IDX");
        assertThat(parsed.instruments()).hasSize(3);
    }

    @Test
    @DisplayName("KIS 해외 — 24컬럼 전부를 스크립트 컬럼명으로")
    void kisOverseas() {
        ParsedMasterFile parsed = parse(MasterFile.KIS_AMS, "amsmst.cod");

        SourceRecord spy = source(parsed, "SPY");
        assertThat(spy.sourceMarket()).isEqualTo("AMS");
        assertThat(spy.sourceType()).isEqualTo("3");
        assertThat(spy.currency()).isEqualTo("USD");
        assertThat(spy.payload()).hasSize(24)
            .containsEntry("Exchange code", "AMS")
            .containsEntry("realtime symbol", "AMSSPY")
            .containsEntry("구분코드(001:ETF,002:ETN,003:ETC,004:Others,005:VIX Underlying ETF,006:VIX Underlying ETN)", "001");
        assertThat(source(parsed, "ET/I").nameKr()).isEqualTo("에너지 트랜스퍼 우선주 I 유닛");
    }

    @Test
    @DisplayName("KIS 해외 — 끝 컬럼이 비어도 컬럼 수를 지키고, 넘치는 컬럼도 버리지 않는다")
    void kisOverseasColumnCount() {
        String shortLine = "US\t22\tNAS\t나스닥\tAAPL\tNASAAPL\t애플\tAPPLE INC\t2\tUSD\t4\t\t\t\t\t\t\t\t\t\t\t\t\t";
        String longLine = "US\t22\tNAS\t나스닥\tMSFT\tNASMSFT\t\tMICROSOFT\t2\tUSD" + "\tx".repeat(15);
        ParsedMasterFile parsed = parsers.parseFull(MasterFile.KIS_NAS,
            (shortLine + "\n" + longLine).getBytes(java.nio.charset.Charset.forName("MS949")));

        assertThat(source(parsed, "AAPL").payload()).hasSize(24).containsEntry("Tick size type 상세", "");
        SourceRecord msft = source(parsed, "MSFT");
        assertThat(msft.payload()).hasSize(25).containsEntry("column25", "x");
        // 한글명이 빈 원천은 null 로 남기고, 종목 레코드만 영문명으로 채운다
        assertThat(msft.nameKr()).isNull();
        assertThat(parsed.instruments()).filteredOn(r -> r.symbol().equals("MSFT"))
            .singleElement().extracting(InstrumentRecord::nameKr).isEqualTo("MICROSOFT");
    }

    @Test
    @DisplayName("NH 국내 — .h 39필드 중 종단자만 빼고 전부, 이름의 지수 마커는 뗀다")
    void nhDomestic() {
        ParsedMasterFile parsed = parse(MasterFile.NH_DOMESTIC, "m_new_stock.mst");

        SourceRecord samsung = source(parsed, "005930");
        assertThat(samsung.sourceMarket()).isEqualTo("1");
        assertThat(samsung.nameKr()).isEqualTo("삼성전자");
        assertThat(samsung.payload()).hasSize(38)
            .containsEntry("sKorName", "*삼성전자")
            .containsEntry("nxt_yn", "Y")
            .doesNotContainKey("dummy");
        assertThat(parsed.sources()).extracting(SourceRecord::sourceMarket).contains("A", "4");
    }

    @Test
    @DisplayName("NH 해외 — 모르는 거래소(TXQ)는 종목 레코드는 안 만들지만 원천에는 남는다")
    void nhOverseasKeepsUnknownExchange() {
        ParsedMasterFile parsed = parse(MasterFile.NH_OVERSEAS, "m_gtsstock.mst");

        assertThat(parsed.sources()).hasSize(13);
        SourceRecord aeco = parsed.sources().stream()
            .filter(s -> s.sourceMarket().equals("TXQ") && s.sourceSymbol().equals("AECO")).findFirst().orElseThrow();
        assertThat(aeco.payload()).hasSize(22).containsEntry("sNationCode", "USA").doesNotContainKey("dummy");
        assertThat(parsed.instruments()).noneMatch(r -> r.symbol().equals("AECO"));

        SourceRecord brk = source(parsed, "BRK.B");
        assertThat(brk.sourceMarket()).isEqualTo("NYY");
        assertThat(brk.currency()).isEqualTo("USD");
        assertThat(brk.standardCode()).startsWith("US");
        assertThat(parsed.instruments()).filteredOn(r -> r.symbol().equals("BRK.B"))
            .singleElement().extracting(InstrumentRecord::market).isEqualTo(StockMarket.NYS);
    }

    @Test
    @DisplayName("NH 해외 166바이트 — 끝에 붙은 실시간 소수점 2필드까지 원천에 담고, 앞 필드는 개정 전과 같은 값이 나온다")
    void nhOverseas166KeepsLeadingFields() {
        ParsedMasterFile parsed = parse(MasterFile.NH_OVERSEAS, "m_gtsstock.mst");

        SourceRecord aapl = source(parsed, "AAPL");
        assertThat(aapl.sourceMarket()).isEqualTo("NQQ");
        assertThat(aapl.nameKr()).isEqualTo("애플");
        assertThat(aapl.nameEn()).isEqualTo("APPLE INC");
        assertThat(aapl.standardCode()).isEqualTo("US0378331005");
        // 끝 필드가 제자리에 떨어지면 앞 필드 길이가 전부 맞다는 뜻이다
        assertThat(aapl.payload())
            .containsEntry("sDecimalPoint", "4")
            .containsEntry("sTradePoint", "N")
            .containsEntry("sRealTradePointBuy", "Y")
            .containsEntry("sRealTradePointSell", "Y")
            .doesNotContainKey("dummy");
        assertThat(parsed.instruments()).filteredOn(r -> r.symbol().equals("AAPL"))
            .singleElement().satisfies(r -> {
                assertThat(r.market()).isEqualTo(StockMarket.NAS);
                assertThat(r.nhGic()).isEqualTo("USAAAPL");
                assertThat(r.priceDecimals()).isEqualTo(4);
                assertThat(r.standardCode()).isEqualTo("US0378331005");
            });
    }

    @Test
    @DisplayName("NH 해외 개정 전 164바이트 파일은 경계 검사에서 걸려 한 건도 만들지 않는다")
    void nhOverseasRejectsOld164Layout() {
        byte[] current = fixture("m_gtsstock.mst");
        int records = current.length / 166;
        // 개정 전 배치 = 종단자 앞 2바이트(실시간 소수점 매수·매도)가 없는 행
        byte[] old = new byte[records * 164];
        for (int i = 0; i < records; i++) {
            System.arraycopy(current, i * 166, old, i * 164, 163);
            old[i * 164 + 163] = current[i * 166 + 165];
        }

        ParsedMasterFile parsed = parsers.parseFull(MasterFile.NH_OVERSEAS, old);

        assertThat(parsed.sources()).isEmpty();
        assertThat(parsed.instruments()).isEmpty();
    }

    @Test
    @DisplayName("같은 (원천 시장, 심볼)이 두 번 오면 첫 행만 남긴다")
    void dedupesSources() {
        byte[] one = fixture("nasmst.cod");
        byte[] twice = new byte[one.length * 2];
        System.arraycopy(one, 0, twice, 0, one.length);
        System.arraycopy(one, 0, twice, one.length, one.length);

        assertThat(parsers.parseFull(MasterFile.KIS_NAS, twice).sources()).hasSize(1);
    }

    @Test
    @DisplayName("레이아웃 필드 이름이 겹치면 만들 때 멈춘다 — 앞 필드가 조용히 사라지지 않게")
    void layoutRejectsDuplicateNames() {
        assertThatThrownBy(() -> FixedWidthLayout.of(2, "a", 1, "a", 1))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("문자열 배치 읽기 — 모자란 꼬리는 빈 값으로 채운다")
    void readAllStringPadsShortText() {
        FixedWidthLayout layout = FixedWidthLayout.of(4, "a", 2, "b", 2);

        assertThat(layout.readAll(" x")).containsExactly(Map.entry("a", "x"), Map.entry("b", ""));
    }

    @Test
    @DisplayName("새 동기화 경로가 payload 에서 꺼내는 칸 이름이 레이아웃에 실제로 있다")
    void payloadKeysExist() {
        assertThat(source(parse(MasterFile.KIS_NAS, "nasmst.cod"), "AAPL").payload())
            .containsEntry(MasterPayloadKeys.KIS_OVERSEAS_FLOAT_POSITION, "4");
        assertThat(source(parse(MasterFile.NH_OVERSEAS, "m_gtsstock.mst"), "AAPL").payload())
            .containsEntry(MasterPayloadKeys.NH_OVERSEAS_DECIMAL_POINT, "4");
        assertThat(source(parse(MasterFile.NH_DOMESTIC, "m_new_stock.mst"), "005930").payload())
            .containsEntry(MasterPayloadKeys.NH_DOMESTIC_NXT, "Y");
    }
}
