package io.groo.damda.stock.repository;

import io.groo.core.type.YNType;
import io.groo.damda.common.config.QueryDslConfig;
import io.groo.damda.common.config.database.JpaAuditingConfig;
import io.groo.damda.common.config.database.LoginUserAuditorAware;
import io.groo.damda.stock.client.dto.InstrumentRecord;
import io.groo.damda.stock.type.MasterSource;
import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * StockMaster QueryDsl 리포 슬라이스 테스트.
 *
 * <p>search 의 키워드(한글명·영문명·심볼)·국가/유형 필터·일치 강도 정렬·비활성/삭제 제외와,
 * 동기화 대조용 전체 조회가 비활성 행을 포함하는지를 H2 실제 SQL 로 검증한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, LoginUserAuditorAware.class,
        StockMasterQueryDslRepository.class})
@ActiveProfiles("test")
class StockMasterRepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private StockMasterRepository repository;

    private StockMaster persist(StockMarket market, String symbol, String nameKr, String nameEn,
                                StockSecurityType type, String currency) {
        StockMaster stock = StockMaster.create(MasterSource.KIS,
            InstrumentRecord.kis(market, symbol, null, market.name() + symbol, nameKr, nameEn, type, currency));
        return em.persist(stock);
    }

    private StockMasterSearchCondition keyword(String kw) {
        return new StockMasterSearchCondition(kw, null, null);
    }

    @Test
    @DisplayName("한글명·영문명·심볼 어느 쪽으로도 부분 일치 검색된다")
    void searchesByNameKrNameEnAndSymbol() {
        persist(StockMarket.NAS, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        persist(StockMarket.KOSPI, "005930", "삼성전자", null, StockSecurityType.STOCK, "KRW");
        em.flush();
        em.clear();

        assertThat(repository.search(keyword("애플"), PageRequest.of(0, 10)).getContent())
            .singleElement().extracting(StockMaster::getSymbol).isEqualTo("AAPL");
        assertThat(repository.search(keyword("apple"), PageRequest.of(0, 10)).getContent())
            .singleElement().extracting(StockMaster::getSymbol).isEqualTo("AAPL");
        assertThat(repository.search(keyword("aapl"), PageRequest.of(0, 10)).getContent())
            .singleElement().extracting(StockMaster::getSymbol).isEqualTo("AAPL");
        assertThat(repository.search(keyword("005930"), PageRequest.of(0, 10)).getContent())
            .singleElement().extracting(StockMaster::getNameKr).isEqualTo("삼성전자");
    }

    @Test
    @DisplayName("검색어의 공백 · 대소문자는 무시한다 — '삼성 전자' 로 '삼성전자' 를, 'A APL' 로 AAPL 을 찾는다")
    void ignoresWhitespaceAndCase() {
        persist(StockMarket.NAS, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        persist(StockMarket.KOSPI, "005930", "삼성전자", null, StockSecurityType.STOCK, "KRW");
        persist(StockMarket.NAS, "BRKB", "버크셔 해서웨이", "BERKSHIRE HATHAWAY", StockSecurityType.STOCK, "USD");
        em.flush();
        em.clear();

        assertThat(repository.search(keyword("삼성 전자"), PageRequest.of(0, 10)).getContent())
            .singleElement().extracting(StockMaster::getNameKr).isEqualTo("삼성전자");
        assertThat(repository.search(keyword("A APL"), PageRequest.of(0, 10)).getContent())
            .singleElement().extracting(StockMaster::getSymbol).isEqualTo("AAPL");
        assertThat(repository.search(keyword("버크셔해서웨이"), PageRequest.of(0, 10)).getContent())
            .singleElement().extracting(StockMaster::getSymbol).isEqualTo("BRKB");
    }

    @Test
    @DisplayName("정확 일치가 부분 일치보다 먼저 온다 — '애플' 검색 시 애플(AAPL)이 최상단")
    void ranksExactMatchFirst() {
        persist(StockMarket.NYS, "APLE", "애플 하스피탤리티 리츠", "APPLE HOSPITALITY REIT", StockSecurityType.STOCK, "USD");
        persist(StockMarket.NAS, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        em.flush();
        em.clear();

        Page<StockMaster> page = repository.search(keyword("애플"), PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(StockMaster::getSymbol)
            .containsExactly("AAPL", "APLE");
    }

    @Test
    @DisplayName("국가·종목유형 필터가 함께 적용된다")
    void filtersByCountryAndSecurityType() {
        persist(StockMarket.NAS, "QQQ", "인베스코 QQQ", "INVESCO QQQ", StockSecurityType.ETF, "USD");
        persist(StockMarket.KOSPI, "069500", "KODEX 200", null, StockSecurityType.ETF, "KRW");
        persist(StockMarket.NAS, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        em.flush();
        em.clear();

        Page<StockMaster> page = repository.search(
            new StockMasterSearchCondition(null, "us", StockSecurityType.ETF), PageRequest.of(0, 10));

        assertThat(page.getContent()).singleElement()
            .extracting(StockMaster::getSymbol).isEqualTo("QQQ");
    }

    @Test
    @DisplayName("비활성(상장폐지)·삭제 종목은 검색에서 빠진다")
    void excludesInactiveAndDeleted() {
        StockMaster delisted = persist(StockMarket.NAS, "GONE", "상장폐지종목", "GONE INC", StockSecurityType.STOCK, "USD");
        delisted.deactivate();
        StockMaster deleted = persist(StockMarket.NAS, "DEL", "삭제종목", "DEL INC", StockSecurityType.STOCK, "USD");
        ReflectionTestUtils.setField(deleted, "isDeleted", YNType.Y);
        persist(StockMarket.NAS, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        em.flush();
        em.clear();

        Page<StockMaster> page = repository.search(keyword(null), PageRequest.of(0, 10));

        assertThat(page.getContent()).singleElement()
            .extracting(StockMaster::getSymbol).isEqualTo("AAPL");
    }

    @Test
    @DisplayName("동기화 대조 조회는 비활성 행까지 포함하고, countFileSourced 는 마스터파일 시장 행만 센다(금 행 제외)")
    void findAllByMarketIncludesInactive() {
        StockMaster delisted = persist(StockMarket.NAS, "GONE", "상장폐지종목", "GONE INC", StockSecurityType.STOCK, "USD");
        delisted.deactivate();
        persist(StockMarket.NAS, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        persist(StockMarket.KOSPI, "005930", "삼성전자", null, StockSecurityType.STOCK, "KRW");
        persist(StockMarket.KRX_GOLD, "M04020000", "금 99.99_1Kg", "Gold 99.99 1kg", StockSecurityType.COMMODITY, "KRW");
        em.flush();
        em.clear();

        assertThat(repository.findAllByMarketIncludingInactive(StockMarket.NAS))
            .extracting(StockMaster::getSymbol)
            .containsExactlyInAnyOrder("GONE", "AAPL");
        // 금 두 행만 먼저 들어간 새 DB 에서도 기동 백필이 "비었다" 고 판단해야 한다.
        assertThat(repository.countFileSourced()).isEqualTo(3);
    }

    @Test
    @DisplayName("금현물 — 시장을 안 주면 검색에서 빠지고(주식 검색 오염 방지), marketCode=KRX_GOLD 면 두 상품만 나온다")
    void krxGoldOnlyWhenAsked() {
        persist(StockMarket.KRX_GOLD, "M04020000", "금 99.99_1Kg", "Gold 99.99 1kg", StockSecurityType.COMMODITY, "KRW");
        persist(StockMarket.KRX_GOLD, "M04020100", "미니금 99.99_100g", "Mini Gold 99.99 100g",
            StockSecurityType.COMMODITY, "KRW");
        persist(StockMarket.KOSPI, "001510", "금호석유", null, StockSecurityType.STOCK, "KRW");
        em.flush();
        em.clear();

        assertThat(repository.search(keyword("금"), PageRequest.of(0, 10)).getContent())
            .extracting(StockMaster::getSymbol).containsExactly("001510");
        assertThat(repository.search(new StockMasterSearchCondition(null, "KR", null), PageRequest.of(0, 10))
            .getContent()).extracting(StockMaster::getSymbol).containsExactly("001510");

        Page<StockMaster> gold = repository.search(
            new StockMasterSearchCondition(null, null, null, StockMarket.KRX_GOLD), PageRequest.of(0, 10));
        assertThat(gold.getContent()).extracting(StockMaster::getSymbol)
            .containsExactlyInAnyOrder("M04020000", "M04020100");
        assertThat(gold.getTotalElements()).isEqualTo(2);
    }

    @Test
    @DisplayName("같은 심볼이라도 시장이 다르면 함께 저장된다 — (market, symbol) 복합 키")
    void allowsSameSymbolAcrossMarkets() {
        persist(StockMarket.KOSPI, "000001", "국내종목", null, StockSecurityType.STOCK, "KRW");
        persist(StockMarket.SHS, "000001", "평안은행", "PING AN BANK", StockSecurityType.STOCK, "CNY");
        em.flush();
        em.clear();

        Page<StockMaster> page = repository.search(keyword("000001"), PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(2);
    }
    @Test
    @DisplayName("findAllActiveBySymbolIn — 여러 심볼을 한 번에, 비활성 · 삭제는 빼고, 빈 목록은 빈 결과")
    void findAllActiveBySymbolIn() {
        persist(StockMarket.NAS, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        persist(StockMarket.KOSPI, "005930", "삼성전자", null, StockSecurityType.STOCK, "KRW");
        persist(StockMarket.NYS, "SPY", "SPDR", "SPDR", StockSecurityType.ETF, "USD");
        StockMaster inactive = persist(StockMarket.AMS, "SPY", "옛 SPY", "OLD SPY", StockSecurityType.ETF, "USD");
        ReflectionTestUtils.setField(inactive, "isActive", YNType.N);
        persist(StockMarket.NAS, "MSFT", "마이크로소프트", "MICROSOFT", StockSecurityType.STOCK, "USD");
        em.flush();
        em.clear();

        assertThat(repository.findAllActiveBySymbolIn(java.util.Set.of("AAPL", "005930", "SPY", "NOPE")))
            .extracting(s -> s.getMarketCode().name() + ":" + s.getSymbol())
            .containsExactlyInAnyOrder("NAS:AAPL", "KOSPI:005930", "NYS:SPY");
        assertThat(repository.findAllActiveBySymbolIn(java.util.List.of())).isEmpty();
    }

    @Test
    @DisplayName("existsByMarketIn — 비활성 · 삭제 행도 센다(옛 미국 시장코드 행이 남았는지 동기화 경로 판정용)")
    void existsByMarketIn() {
        persist(StockMarket.US, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        em.flush();
        em.clear();

        assertThat(repository.existsByMarketIn(StockMarket.LEGACY_US)).isFalse();
        assertThat(repository.existsByMarketIn(java.util.List.of())).isFalse();

        StockMaster pnk = persist(StockMarket.PNK, "OLD", "옛 장외", null, StockSecurityType.STOCK, "USD");
        ReflectionTestUtils.setField(pnk, "isActive", YNType.N);
        em.flush();
        em.clear();

        assertThat(repository.existsByMarketIn(StockMarket.LEGACY_US)).isTrue();
        assertThat(repository.existsByMarketIn(java.util.List.of(StockMarket.US))).isTrue();
    }

    @Test
    @DisplayName("시장 필터 US — 미국 통합 시장만 나온다")
    void searchesByUsMarket() {
        persist(StockMarket.US, "AAPL", "애플", "APPLE INC", StockSecurityType.STOCK, "USD");
        persist(StockMarket.LSE, "AAPL", "애플 런던", "APPLE LSE", StockSecurityType.STOCK, "GBP");
        em.flush();
        em.clear();

        Page<StockMaster> page = repository.search(
            new StockMasterSearchCondition("AAPL", null, null, StockMarket.US), PageRequest.of(0, 10));

        assertThat(page.getContent()).singleElement()
            .satisfies(s -> assertThat(s.getMarketCode()).isEqualTo(StockMarket.US));
    }
}
