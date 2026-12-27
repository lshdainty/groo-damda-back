package io.groo.damda.stock.client.dto;

import java.util.List;

/**
 * 마스터파일 하나를 받아 파싱한 결과. 동기화 회차 기록이 파일별 수치를 여기서 읽는다.
 *
 * @param records        원천 레코드
 * @param fileBytes      받은 본문 크기(압축 파일이면 압축된 크기)
 * @param brokenCount    파서가 못 읽어 건너뛴 행
 * @param duplicateCount 원천 키가 겹쳐 버린 행
 */
public record FetchedMasterFile(List<SourceRecord> records, long fileBytes, int brokenCount, int duplicateCount) {

    public static FetchedMasterFile of(ParsedMasterFile parsed, long fileBytes) {
        return new FetchedMasterFile(parsed.records(), fileBytes, parsed.brokenCount(), parsed.duplicateCount());
    }
}
