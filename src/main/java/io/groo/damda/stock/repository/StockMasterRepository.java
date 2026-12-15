package io.groo.damda.stock.repository;

import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.type.StockMarket;
import io.groo.damda.stock.type.StockSecurityType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockMasterRepository {
    /** 유효 종목 검색 (is_active=Y). 검색어가 없으면 시장·심볼 순 전체 페이징 */
    Page<StockMaster> search(StockMasterSearchCondition condition, Pageable pageable);

    /**
     * 해당 시장 전체를 비활성·삭제분까지 포함해 조회한다.
     *
     * <p>동기화 대조용. 삭제·비활성 행을 빼고 보면 (market, symbol) 유니크 제약에 걸려 재적재가 실패한다.
     */
    List<StockMaster> findAllByMarketIncludingInactive(StockMarket market);

    /**
     * 마스터파일이 만드는 행의 수 — 마이그레이션이 넣는 KRX 금시장 행은 세지 않는다.
     *
     * <p>기동 백필이 "비었나" 를 이걸로 본다. 전체를 세면 새 DB 에 금 두 행만 먼저 들어간 경우 백필이 건너뛰어
     * 다음 날 아침 동기화까지 종목 검색이 빈다.
     */
    long countFileSourced();

    /**
     * 주어진 시장의 행이 하나라도 있는가 — 비활성 · 삭제분 포함. 동기화가 옛 경로 / 새 경로를 고를 때 옛 미국 시장코드로 묻는다.
     */
    boolean existsByMarketIn(Collection<StockMarket> markets);

    /** (시장, 심볼) 정확 일치 유효 종목 1건 */
    Optional<StockMaster> findActiveByMarketAndSymbol(StockMarket market, String symbol);

    /** 심볼 정확 일치 유효 종목 전부 — 국내 005930·상해 600519 처럼 시장 간 충돌 가능 */
    List<StockMaster> findAllActiveBySymbol(String symbol);

    /**
     * 심볼 여러 개를 <b>한 번에</b>(IN 1회) 읽는다 — 유효 종목만. 보유 목록의 종목명을 채울 때 쓴다.
     *
     * <p>보유마다 {@link #findAllActiveBySymbol} 을 부르면 보유 수만큼 질의가 나간다(N+1).
     * 시장 매칭과 우선순위는 호출하는 쪽({@code StockMasterResolver#resolveAll})이 자바에서 한다.
     */
    List<StockMaster> findAllActiveBySymbolIn(Collection<String> symbols);

    /**
     * 국가 단위로 유효 종목을 통째로 읽는다. NH 보강 대조용.
     *
     * <p>심볼 하나씩 조회하면 해외 파일 하나에 3만여 번 질의가 나간다. 그리고 시장이 아니라
     * <b>국가</b>로 묶는 이유가 있다 — 두 소스가 같은 종목을 다른 거래소로 분류해서
     * (KIS AMS ↔ NH NYY) 시장으로 대조하면 못 찾는다.
     */
    List<StockMaster> findAllActiveByCountryCodeIn(Collection<String> countryCodes);

    /**
     * 국가 단위로 유효 종목의 <b>키 칸만</b> 읽는다. 원천 대사({@code stock_master_source})용.
     *
     * <p>NH 해외 파일 하나에 3만여 행을 대조하는데 엔티티로 올리면 영속성 컨텍스트에 그만큼 쌓인다.
     * 대사에는 키만 필요하므로 투영으로 가볍게 읽는다.
     */
    List<MatchKey> findAllActiveMatchKeysByCountryCodeIn(Collection<String> countryCodes);

    StockMaster save(StockMaster stockMaster);

    /** 원천 대사에 쓰는 종목 마스터 행의 키. {@code source} 는 행을 만든 소스(KIS · NH) — 심볼 표기가 그 소스를 따른다. */
    record MatchKey(Long rowId, String countryCode, StockMarket market, String symbol,
                    StockSecurityType securityType, String source) {
    }
}
