package io.groo.damda.stock.client.dto;

import java.util.List;

/**
 * 마스터파일 하나를 파싱한 결과.
 *
 * @param instruments 종목 마스터({@code stock_master}) 동기화용 — 지금까지의 파싱 결과와 같다
 * @param sources     원천 보관({@code stock_master_source})용 — 파일의 전 행 · 전 필드. 시장을 못 정한 행도 든다
 */
public record ParsedMasterFile(List<InstrumentRecord> instruments, List<SourceRecord> sources) {
    public ParsedMasterFile {
        instruments = List.copyOf(instruments);
        sources = List.copyOf(sources);
    }
}
