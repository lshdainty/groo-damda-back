package io.groo.damda.stock.service;

import io.groo.core.type.YNType;
import io.groo.damda.stock.domain.StockMasterValues;
import io.groo.damda.stock.type.MasterFile;
import io.groo.damda.stock.type.SourceMatchStatus;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 새 동기화 경로의 대사 · 칸별 정본 — DB 없이 원천 행만으로 본다.
 */
class ListingPlannerTest {

    private static final AtomicLong IDS = new AtomicLong(1);

    private static SourceFact fact(MasterFile file, String market, String symbol, String nameKr, String nameEn,
                                   String type, String currency, Integer decimals, Boolean nxt, String isin) {
        return new SourceFact(IDS.getAndIncrement(), file, market, symbol, isin, nameKr, nameEn, type, currency,
            decimals, nxt, null, SourceMatchStatus.UNMATCHED);
    }

    private static SourceFact kisUs(MasterFile file, String symbol, String nameKr, String nameEn, String type) {
        return fact(file, file.getMarket().name(), symbol, nameKr, nameEn, type, "USD", 4, null, null);
    }

    private static SourceFact nhUs(String exchange, String symbol, String nameKr, String nameEn, String issue) {
        return fact(MasterFile.NH_OVERSEAS, exchange, symbol, nameKr, nameEn, issue, "USD", 4, null, "US" + symbol);
    }

    private static StockMasterValues only(ListingPlanner.Plan plan, StockMarket market) {
        assertThat(plan.listingsOf(market)).hasSize(1);
        return plan.listingsOf(market).get(0).values();
    }

    private static StockMasterValues of(ListingPlanner.Plan plan, StockMarket market, String symbol) {
        return plan.listingsOf(market).stream().map(ListingPlanner.Listing::values)
            .filter(v -> v.symbol().equals(symbol)).findFirst().orElseThrow();
    }

    @Nested
    @DisplayName("상장 묶기")
    class Grouping {

        @Test
        @DisplayName("미국은 거래소와 상관없이 US 하나로 — KIS AMS 와 NH NYY 가 같은 상장이다")
        void usUnion() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_AMS, "SPY", "SS SPDR", "SPDR S&P 500 ETF", "3"),
                nhUs("NYY", "SPY", "SPDR S&P500 ETF", "STATE STREET SPDR", "12")));

            ListingPlanner.Listing listing = plan.listingsOf(StockMarket.US).get(0);
            assertThat(plan.listingsOf(StockMarket.US)).hasSize(1);
            assertThat(listing.sources()).hasSize(2);
            assertThat(listing.values().symbol()).isEqualTo("SPY");
            assertThat(plan.ignored()).isEmpty();
        }

        @Test
        @DisplayName("합집합 — 한쪽 소스에만 있는 종목도 상장이 된다(나무에만 있는 미국 · 한투에만 있는 미국)")
        void unionOfBothSources() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_NYS, "AGM/A", "페더럴 애그리컬처럴 모기지 A", "FEDERAL AGRICULTURAL", "2"),
                nhUs("NQQ", "NEWCO", "", "NEW COMPANY INC", "01")));

            assertThat(plan.listingsOf(StockMarket.US)).extracting(l -> l.values().symbol())
                .containsExactlyInAnyOrder("AGM/A", "NEWCO");
        }

        @Test
        @DisplayName("심볼은 대소문자를 가리지 않는다 — DB 유니크 키가 그렇게 본다")
        void caseInsensitive() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_NAS, "abc", "에이비씨", "ABC", "2"),
                nhUs("NQQ", "ABC", "에이비씨", "ABC", "01")));

            assertThat(plan.listingsOf(StockMarket.US)).hasSize(1);
        }

        @Test
        @DisplayName("미국 밖 해외는 거래소별 — 상해지수 SHI 000001 과 심천 SZS 000001 은 다른 상장")
        void overseasByExchange() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                fact(MasterFile.KIS_SHI, "SHI", "000001", "상해종합", "SSE Composite", "1", "CNY", 3, null, null),
                fact(MasterFile.KIS_SZS, "SZS", "000001", "평안은행", "PING AN BANK", "2", "CNY", 3, null, null),
                fact(MasterFile.NH_OVERSEAS, "SHZ", "000001", "평안은행", "PING AN BANK ORD A", "01", "CNY", 2, null,
                    "CNE000000040"),
                fact(MasterFile.NH_OVERSEAS, "ASX", "BRK", "BROOKSIDE", "BROOKSIDE ENERGY", "01", "AUD", 3, null, null)));

            assertThat(only(plan, StockMarket.SHI).securityType()).isEqualTo(StockSecurityType.INDEX);
            assertThat(plan.listingsOf(StockMarket.SZS).get(0).sources()).hasSize(2);
            assertThat(only(plan, StockMarket.ASX).exchangeCode()).isEqualTo("ASX");
        }

        @Test
        @DisplayName("국내 — KIS 가 시장을 정한다. NH 시장구분이 달라도 행이 둘로 갈라지지 않는다")
        void domesticMarketFromKis() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                fact(MasterFile.KIS_KOSDAQ, "KOSDAQ", "123456", "옮긴회사", null, "ST", "KRW", null, null,
                    "KR7123456000"),
                fact(MasterFile.NH_DOMESTIC, "1", "123456", "옮긴회사", "MOVED CO", null, "KRW", null, true, null)));

            assertThat(plan.listingsOf(StockMarket.KOSPI)).isEmpty();
            assertThat(only(plan, StockMarket.KOSDAQ).nxtTradable()).isEqualTo(YNType.Y);
        }

        @Test
        @DisplayName("국내 NH 만 있는 종목은 NH 시장구분으로(1 · A → KOSPI, 4 → KOSDAQ)")
        void domesticNhOnly() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                fact(MasterFile.NH_DOMESTIC, "A", "500029", "어떤ETN", "SOME ETN", null, "KRW", null, false, null),
                fact(MasterFile.NH_DOMESTIC, "4", "0001A0", "새코스닥", null, null, "KRW", null, null, null)));

            StockMasterValues etn = only(plan, StockMarket.KOSPI);
            assertThat(etn.securityType()).isEqualTo(StockSecurityType.ETF);
            assertThat(etn.nameSource()).isEqualTo("NH");
            assertThat(etn.nxtTradable()).isEqualTo(YNType.N);
            assertThat(only(plan, StockMarket.KOSDAQ).securityType()).isEqualTo(StockSecurityType.STOCK);
        }

        @Test
        @DisplayName("모르는 원천 시장 · 이름도 통화도 못 정한 상장은 IGNORED")
        void ignored() {
            SourceFact unknownExchange = fact(MasterFile.NH_OVERSEAS, "XXX", "ZZZ", "이름", "NAME", "01", "USD", 2,
                null, null);
            SourceFact unknownDomestic = fact(MasterFile.NH_DOMESTIC, "9", "999999", "이름", null, null, "KRW", null,
                null, null);
            SourceFact nameless = fact(MasterFile.NH_OVERSEAS, "LSE", "NONAME", null, null, "01", "GBP", 2, null, null);
            SourceFact noCurrency = fact(MasterFile.NH_OVERSEAS, "GER", "NOCUR", "이름", "NAME", "01", null, 2, null, null);

            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(unknownExchange, unknownDomestic, nameless, noCurrency));

            assertThat(plan.listings()).isEmpty();
            assertThat(plan.ignored()).containsExactlyInAnyOrder(unknownExchange, unknownDomestic, nameless, noCurrency);
        }
    }

    @Nested
    @DisplayName("한투 파일 교차 중복 — 나무 분류로 판정")
    class KisCrossFileDuplicates {

        private SourceFact kisVn(MasterFile file, String symbol) {
            return fact(file, file.getMarket().name(), symbol, "하노이종목", "HANOI CO", "2", "VND", 0, null, null);
        }

        private SourceFact nhVn(String exchange, String symbol) {
            return fact(MasterFile.NH_OVERSEAS, exchange, symbol, "하노이종목", "HANOI CO ORD", "01", "VND", 0, null,
                "VN000000" + symbol);
        }

        @Test
        @DisplayName("호치민 · 하노이 파일에 같은 심볼, 나무는 아직 HNX(거래소를 옮기기 전) → HNX 상장 하나만, 호치민 원천은 IGNORED")
        void nhPicksHnx() {
            SourceFact hsx = kisVn(MasterFile.KIS_HSX, "PVS");
            SourceFact hnx = kisVn(MasterFile.KIS_HNX, "PVS");
            SourceFact nh = nhVn("HNX", "PVS");

            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(hsx, hnx, nh));

            assertThat(plan.listingsOf(StockMarket.HSX)).isEmpty();
            assertThat(plan.listingsOf(StockMarket.HNX)).hasSize(1);
            assertThat(plan.listingsOf(StockMarket.HNX).get(0).sources()).containsExactly(hnx, nh);
            assertThat(plan.ignored()).containsExactly(hsx);
        }

        @Test
        @DisplayName("거래소를 옮긴 뒤 나무가 HSX 를 가리키면 → HSX 상장 하나만, 한투 하노이 파일에 남은 원천은 IGNORED")
        void nhPicksHsxAfterMove() {
            SourceFact hsx = kisVn(MasterFile.KIS_HSX, "PVS");
            SourceFact hnx = kisVn(MasterFile.KIS_HNX, "PVS");
            SourceFact nh = nhVn("HSX", "PVS");

            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(hsx, hnx, nh));

            assertThat(plan.listingsOf(StockMarket.HNX)).isEmpty();
            assertThat(plan.listingsOf(StockMarket.HSX)).hasSize(1);
            assertThat(plan.listingsOf(StockMarket.HSX).get(0).sources()).containsExactly(hsx, nh);
            assertThat(plan.ignored()).containsExactly(hnx);
        }

        @Test
        @DisplayName("나무 원천이 없으면 판단 근거가 없어 두 시장 모두 유지(현행)")
        void withoutNhKeepsBoth() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                kisVn(MasterFile.KIS_HSX, "PVS"),
                kisVn(MasterFile.KIS_HNX, "PVS")));

            assertThat(plan.listingsOf(StockMarket.HSX)).hasSize(1);
            assertThat(plan.listingsOf(StockMarket.HNX)).hasSize(1);
            assertThat(plan.ignored()).isEmpty();
        }

        @Test
        @DisplayName("나무가 후보 밖 시장을 가리키거나 후보 둘을 다 가리키면 그대로 둔다")
        void ambiguousNhKeepsBoth() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                kisVn(MasterFile.KIS_HSX, "PVS"),
                kisVn(MasterFile.KIS_HNX, "PVS"),
                nhVn("HSX", "PVS"),
                nhVn("HNX", "PVS"),
                kisVn(MasterFile.KIS_HSX, "ABC"),
                kisVn(MasterFile.KIS_HNX, "ABC"),
                fact(MasterFile.NH_OVERSEAS, "HKG", "ABC", "홍콩", "HK CO", "01", "HKD", 3, null, null)));

            assertThat(plan.listingsOf(StockMarket.HSX)).extracting(l -> l.values().symbol())
                .containsExactlyInAnyOrder("PVS", "ABC");
            assertThat(plan.listingsOf(StockMarket.HNX)).extracting(l -> l.values().symbol())
                .containsExactlyInAnyOrder("PVS", "ABC");
            assertThat(plan.ignored()).isEmpty();
        }

        @Test
        @DisplayName("상해지수(SHI) · 선전(SZS) 000001 은 나무가 SZS 를 가리켜도 둘 다 유지 — 지수 시장은 대상이 아니다")
        void indexMarketNotTarget() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                fact(MasterFile.KIS_SHI, "SHI", "000001", "상해종합", "SSE Composite", "1", "CNY", 3, null, null),
                fact(MasterFile.KIS_SZS, "SZS", "000001", "평안은행", "PING AN BANK", "2", "CNY", 3, null, null),
                fact(MasterFile.NH_OVERSEAS, "SHZ", "000001", "평안은행", "PING AN BANK ORD A", "01", "CNY", 2, null,
                    "CNE000000040")));

            assertThat(only(plan, StockMarket.SHI).securityType()).isEqualTo(StockSecurityType.INDEX);
            assertThat(plan.listingsOf(StockMarket.SZS).get(0).sources()).hasSize(2);
            assertThat(plan.ignored()).isEmpty();
        }

        @Test
        @DisplayName("대소문자만 다른 심볼도 같은 것으로 본다")
        void caseInsensitive() {
            SourceFact hsx = kisVn(MasterFile.KIS_HSX, "pvs");
            SourceFact hnx = kisVn(MasterFile.KIS_HNX, "PVS");
            SourceFact nh = nhVn("HNX", "Pvs");

            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(hsx, hnx, nh));

            assertThat(plan.listingsOf(StockMarket.HSX)).isEmpty();
            assertThat(plan.listingsOf(StockMarket.HNX).get(0).sources()).containsExactly(hnx, nh);
            assertThat(plan.ignored()).containsExactly(hsx);
        }

        @Test
        @DisplayName("한쪽 파일에만 있는 종목은 나무가 다른 시장을 가리켜도 건드리지 않는다")
        void singleFileUntouched() {
            ListingPlanner.Plan plan = ListingPlanner.plan(List.of(
                kisVn(MasterFile.KIS_HSX, "VNM"),
                nhVn("HSX", "VNM"),
                kisVn(MasterFile.KIS_HSX, "ONLY"),
                nhVn("HNX", "ONLY")));

            assertThat(plan.listingsOf(StockMarket.HSX)).extracting(l -> l.values().symbol())
                .containsExactlyInAnyOrder("VNM", "ONLY");
            assertThat(plan.listingsOf(StockMarket.HNX)).hasSize(1);
            assertThat(plan.ignored()).isEmpty();
        }
    }

    @Nested
    @DisplayName("한글명 — 해외는 나무 기본, 3단계")
    class Names {

        @Test
        @DisplayName("① 나무 한글명에 한글이 있으면 나무")
        void nhHangul() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_AMS, "CFR", "컬런 프로스트 뱅커스", "CULLEN FROST BANKERS", "2"),
                nhUs("TXQ", "CFR", "컬런/프로스트 뱅커스", "CULLEN FROST ORD", "01"))), StockMarket.US);

            assertThat(v.nameKr()).isEqualTo("컬런/프로스트 뱅커스");
            assertThat(v.nameSource()).isEqualTo("NH");
            assertThat(v.nameEn()).isEqualTo("CULLEN FROST BANKERS");
        }

        @Test
        @DisplayName("② 나무에 한글이 없으면 한투 한글명(한글이 있을 때)")
        void kisHangul() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_NYS, "ABR/D", "아버 리얼티 트러스트 우선주 D", "ARBOR REALTY TRUST INC", "2"),
                nhUs("NYY", "ABR/D", "ARBOR REALTY TRUST 6 375 SRS D PRF", "ARBOR REALTY PRF", "02"))),
                StockMarket.US);

            assertThat(v.nameKr()).isEqualTo("아버 리얼티 트러스트 우선주 D");
            assertThat(v.nameSource()).isEqualTo("KIS");
            assertThat(v.nameEn()).isEqualTo("ARBOR REALTY TRUST INC");
        }

        @Test
        @DisplayName("③ 둘 다 한글이 없으면 영문명(한투 → 나무) — 출처 EN")
        void english() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_AMS, "SPY", "SS SPDR S&P 500 TRUST", "STATE STREET SPDR S&P 500 ETF", "3"),
                nhUs("NYY", "SPY", "SPDR S&P500 ETF", "STATE STREET SPDR S&P 500 TRUST ETF", "12"))), StockMarket.US);

            assertThat(v.nameKr()).isEqualTo("STATE STREET SPDR S&P 500 ETF");
            assertThat(v.nameEn()).isEqualTo("STATE STREET SPDR S&P 500 ETF");
            assertThat(v.nameSource()).isEqualTo(ListingPlanner.NAME_SOURCE_EN);
        }

        @Test
        @DisplayName("③ 한투 영문명이 없으면 나무 영문명")
        void englishFromNh() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_NAS, "XYZ", "XYZ CORP", null, "2"),
                nhUs("NQQ", "XYZ", "XYZ", "XYZ CORP ORD", "01"))), StockMarket.US);

            assertThat(v.nameKr()).isEqualTo("XYZ CORP ORD");
            assertThat(v.nameEn()).isEqualTo("XYZ CORP ORD");
            assertThat(v.nameSource()).isEqualTo("EN");
        }

        @Test
        @DisplayName("영문명도 없으면 한글이 없더라도 남은 한글명 칸을 쓴다 — 행을 못 만드는 것보다 낫다")
        void lastResort() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                nhUs("NQQ", "QQQQ", "QQQQ TRUST", null, "12"))), StockMarket.US);

            assertThat(v.nameKr()).isEqualTo("QQQQ TRUST");
            assertThat(v.nameSource()).isEqualTo("NH");
        }

        @Test
        @DisplayName("국내는 한투 한글명 — 나무에 한글이 있어도")
        void domesticKis() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                fact(MasterFile.KIS_KOSPI, "KOSPI", "005930", "삼성전자", null, "ST", "KRW", null, null,
                    "KR7005930003"),
                fact(MasterFile.NH_DOMESTIC, "1", "005930", "삼성전자우선아님", "SAMSUNG ELEC", null, "KRW", null, true,
                    null))), StockMarket.KOSPI);

            assertThat(v.nameKr()).isEqualTo("삼성전자");
            assertThat(v.nameSource()).isEqualTo("KIS");
            assertThat(v.nameEn()).isEqualTo("SAMSUNG ELEC");
            assertThat(v.standardCode()).isEqualTo("KR7005930003");
            assertThat(v.exchangeCode()).isEqualTo("KOSPI");
        }

        @Test
        @DisplayName("한글 판정 — 완성형 · 자모만 한글이다")
        void hangul() {
            assertThat(ListingPlanner.hasHangul("애플")).isTrue();
            assertThat(ListingPlanner.hasHangul("ㅋ")).isTrue();
            assertThat(ListingPlanner.hasHangul("APPLE 1")).isFalse();
            assertThat(ListingPlanner.hasHangul("騰訊")).isFalse();
            assertThat(ListingPlanner.hasHangul(null)).isFalse();
        }
    }

    @Nested
    @DisplayName("영문명 — 한투 기본, 없으면 나무")
    class EnglishNames {

        @Test
        @DisplayName("두 소스 다 있으면 한투 — 나무 영문명은 모음을 뺀 약칭이다")
        void kisFirst() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_NYS, "GM", "제너럴 모터스", "GENERAL MOTORS CO", "2"),
                nhUs("NYY", "GM", "제너럴모터스", "GENERL MOTOR ORD", "01"))), StockMarket.US);

            assertThat(v.nameEn()).isEqualTo("GENERAL MOTORS CO");
            assertThat(v.nameKr()).isEqualTo("제너럴모터스");
            assertThat(v.nameSource()).isEqualTo("NH");
        }

        @Test
        @DisplayName("나무에만 있으면 나무 영문명")
        void nhOnly() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                nhUs("NYY", "HLT", "힐튼 월드와이드", "HILTN WRLDWD ORD", "01"))), StockMarket.US);

            assertThat(v.nameEn()).isEqualTo("HILTN WRLDWD ORD");
        }

        @Test
        @DisplayName("한글명이 없는 해외 상장은 한글명 칸도 한투 영문명으로 채운다 — 출처 EN")
        void nameKrFallsBackToKisEnglish() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_NYS, "BRK/B", "BERKSHIRE HATHAWAY B", "BERKSHIRE HATHAWAY INC", "2"),
                nhUs("NYY", "BRK/B", "BERKSHRE CL B", "BERKSHRE CL B", "01"))), StockMarket.US);

            assertThat(v.nameEn()).isEqualTo("BERKSHIRE HATHAWAY INC");
            assertThat(v.nameKr()).isEqualTo("BERKSHIRE HATHAWAY INC");
            assertThat(v.nameSource()).isEqualTo(ListingPlanner.NAME_SOURCE_EN);
        }
    }

    @Nested
    @DisplayName("그 밖의 칸")
    class Fields {

        @ParameterizedTest(name = "NH {0} → {1}")
        @CsvSource({"NQQ,NASDAQ", "NYY,NYSE", "ASQ,NYSE_AMERICAN", "BTQ,CBOE", "PNK,OTC", "TXQ,TXSE"})
        @DisplayName("미국 거래소 — 나무 기준")
        void nhExchange(String exchange, String expected) {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                kisUs(MasterFile.KIS_AMS, "T", "티", "T INC", "2"),
                nhUs(exchange, "T", "티", "T INC", "01"))), StockMarket.US);

            assertThat(v.exchangeCode()).isEqualTo(expected);
        }

        @ParameterizedTest(name = "KIS {0} → {1}")
        @CsvSource({"KIS_NAS,NASDAQ", "KIS_NYS,NYSE", "KIS_AMS,NYSE_AMERICAN"})
        @DisplayName("미국 거래소 — 나무가 없으면 한투 기준")
        void kisExchange(MasterFile file, String expected) {
            StockMasterValues v = only(ListingPlanner.plan(List.of(kisUs(file, "T", "티", "T INC", "2"))),
                StockMarket.US);

            assertThat(v.exchangeCode()).isEqualTo(expected);
            assertThat(v.standardCode()).isNull();
            assertThat(v.priceDecimals()).isEqualTo(4);
        }

        @Test
        @DisplayName("나무 미국 행이 둘이면 BTQ 가 아닌 쪽이 대표다")
        void btqLast() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                nhUs("BTQ", "DUP", "중복", "DUP ETF", "12"),
                nhUs("NYY", "DUP", "중복", "DUP ETF", "12"))), StockMarket.US);

            assertThat(v.exchangeCode()).isEqualTo("NYSE");
        }

        @Test
        @DisplayName("유형은 한투, 통화는 한투, ISIN · 자릿수는 나무")
        void canonical() {
            StockMasterValues v = only(ListingPlanner.plan(List.of(
                fact(MasterFile.KIS_SZS, "SZS", "000001", "평안은행", "PING AN BANK", "3", "CNY", 3, null, null),
                fact(MasterFile.NH_OVERSEAS, "SHZ", "000001", "평안은행", "PING AN", "01", "XXX", 2, null,
                    "CNE000000040"))), StockMarket.SZS);

            assertThat(v.securityType()).isEqualTo(StockSecurityType.ETF);
            assertThat(v.currency()).isEqualTo("CNY");
            assertThat(v.standardCode()).isEqualTo("CNE000000040");
            assertThat(v.priceDecimals()).isEqualTo(2);
            assertThat(v.exchangeCode()).isEqualTo("SZS");
        }

        @ParameterizedTest(name = "gIssue {0} → {1}")
        @CsvSource({"12,ETF", "13,ETF", "14,ETF", "09,WARRANT", "01,STOCK", "02,STOCK", ",STOCK"})
        @DisplayName("나무 전용 상장은 gIssue 를 4종으로 접는다")
        void nhFold(String issue, StockSecurityType expected) {
            StockMasterValues v = only(ListingPlanner.plan(List.of(nhUs("NQQ", "ONLY", "온리", "ONLY", issue))),
                StockMarket.US);

            assertThat(v.securityType()).isEqualTo(expected);
            assertThat(v.currency()).isEqualTo("USD");
        }

        @Test
        @DisplayName("같은 입력이면 같은 결과 — 원천 순서가 바뀌어도 대표 행이 같다")
        void deterministic() {
            List<SourceFact> facts = new ArrayList<>(List.of(
                nhUs("NYY", "SPY", "SPDR", "SPDR NH", "12"),
                kisUs(MasterFile.KIS_AMS, "SPY", "SS SPDR", "SPDR KIS", "3")));
            StockMasterValues a = only(ListingPlanner.plan(facts), StockMarket.US);
            java.util.Collections.reverse(facts);
            StockMasterValues b = only(ListingPlanner.plan(facts), StockMarket.US);

            assertThat(a).isEqualTo(b);
            assertThat(of(ListingPlanner.plan(facts), StockMarket.US, "SPY").nameEn()).isEqualTo("SPDR KIS");
        }
    }
}
