package io.groo.damda.stock.client.dto;

import java.util.List;

/**
 * 마스터파일 하나를 파싱한 결과 — 원천 레코드와, 파서가 건너뛴 행 집계.
 *
 * @param records        중복을 걷어 낸 원천 레코드
 * @param brokenCount    못 읽어 건너뛴 행(잘린 행 · 코드 없음)
 * @param duplicateCount (원천 시장, 원천 심볼)이 겹쳐 버린 행
 */
public record ParsedMasterFile(List<SourceRecord> records, int brokenCount, int duplicateCount) {
}
