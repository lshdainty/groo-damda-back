package io.groo.damda.securities.support;

import io.groo.damda.stock.domain.StockMaster;
import io.groo.damda.stock.repository.StockMasterRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;

/**
 * 종목 마스터 저장소 목에 종목을 심는다 — 단건 조회와 <b>묶음 조회(IN 1회)</b> 둘 다. 파사드는 종목 해석을 묶음 조회
 * 한 번으로 하므로({@code StockMasterResolver#resolveAll}) 단건만 심으면 "마스터에 없는 종목" 으로 읽힌다.
 */
public final class StockMasterStubs {

    private final StockMasterRepository repository;
    private final List<StockMaster> masters = new ArrayList<>();

    public StockMasterStubs(StockMasterRepository repository) {
        this.repository = repository;
    }

    public void add(StockMaster stock) {
        masters.add(stock);
        given(repository.findAllActiveBySymbol(stock.getSymbol()))
            .willReturn(masters.stream().filter(m -> m.getSymbol().equalsIgnoreCase(stock.getSymbol())).toList());
        given(repository.findAllActiveBySymbolIn(anyCollection())).willAnswer(inv -> {
            Collection<String> wanted = inv.getArgument(0);
            return masters.stream()
                .filter(m -> wanted.stream().anyMatch(w -> w.equalsIgnoreCase(m.getSymbol())))
                .toList();
        });
    }
}
