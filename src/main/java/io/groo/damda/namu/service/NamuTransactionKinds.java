package io.groo.damda.namu.service;

import io.groo.damda.securities.type.SecuritiesTransactionKind;

import java.util.List;
import java.util.Map;

/**
 * 나무 종합거래내역({@code /common/inquiry/v1/totalTransaction})의 적요명({@code sps_cd_krl_anm}) → 공통 거래 종류.
 *
 * <h2>왜 코드가 아니라 낱말인가</h2>
 * 나무 문서(llms-full · common)에 <b>거래유형 코드표가 없다</b>. 응답에 유형을 가르는 칸은 적요코드 <i>한글약명</i> 하나뿐이고
 * 코드값 칸은 내려오지 않는다(요청의 {@code act_trd_dtl_cd} 01 입출금 · 02 입출고 · 03 매매 는 거르는 조건이지 응답 칸이
 * 아니다). 그래서 적요명에 든 낱말로 가른다.
 *
 * <h2>순서가 뜻이다</h2>
 * 위에서부터 처음 맞는 규칙을 쓴다. "주식배당입고" 는 배당이 아니라 입고(토스도 주식배당을 증권 입고로 준다),
 * "배당금입금" 은 입금이 아니라 배당, "배당소득세" 는 배당이 아니라 세금이다 — 그래서 취소 → 환전 → 입고/출고 → 세금 →
 * 배당 → 이자 → 수수료 → 매수/매도 → 입금/출금 순이다. <b>취소 줄은 OTHER</b> 다 — 원거래를 되돌리는 줄을 매수 · 매도로 두면 손익을 두 번 센다.
 *
 * <p><b>실측 전이다.</b> 맞는 규칙이 없으면 {@link SecuritiesTransactionKind#OTHER} 이고 원문은 {@code kindName} 에 남는다
 * — 추측으로 매수 · 매도에 넣지 않는다. 실계좌 적요명을 보고 표를 늘린다.
 */
final class NamuTransactionKinds {

    private record Rule(List<String> words, SecuritiesTransactionKind kind) {
        boolean matches(String name) {
            return words.stream().anyMatch(name::contains);
        }
    }

    /** 환전 줄 — 방향은 입금 · 출금 낱말로 가른다. 방향 낱말이 없으면 OTHER. */
    private static final Map<String, SecuritiesTransactionKind> FX_DIRECTION = Map.of(
        "입금", SecuritiesTransactionKind.FX_IN,
        "출금", SecuritiesTransactionKind.FX_OUT);

    private static final List<Rule> RULES = List.of(
        new Rule(List.of("입고"), SecuritiesTransactionKind.TRANSFER_IN),
        new Rule(List.of("출고"), SecuritiesTransactionKind.TRANSFER_OUT),
        new Rule(List.of("세금", "소득세", "양도세", "원천징수"), SecuritiesTransactionKind.TAX),
        new Rule(List.of("배당"), SecuritiesTransactionKind.DIVIDEND),
        new Rule(List.of("이자", "이용료"), SecuritiesTransactionKind.INTEREST),
        new Rule(List.of("수수료"), SecuritiesTransactionKind.FEE),
        new Rule(List.of("매수"), SecuritiesTransactionKind.BUY),
        new Rule(List.of("매도"), SecuritiesTransactionKind.SELL),
        new Rule(List.of("입금"), SecuritiesTransactionKind.DEPOSIT),
        new Rule(List.of("출금"), SecuritiesTransactionKind.WITHDRAWAL));

    private NamuTransactionKinds() {
    }

    static SecuritiesTransactionKind of(String summaryName) {
        if (summaryName == null || summaryName.isBlank()) {
            return SecuritiesTransactionKind.OTHER;
        }
        String name = summaryName.replace(" ", "");
        if (name.contains("취소") || name.contains("정정")) {
            return SecuritiesTransactionKind.OTHER;
        }
        if (name.contains("환전")) {
            return FX_DIRECTION.entrySet().stream()
                .filter(e -> name.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(SecuritiesTransactionKind.OTHER);
        }
        return RULES.stream()
            .filter(r -> r.matches(name))
            .map(Rule::kind)
            .findFirst()
            .orElse(SecuritiesTransactionKind.OTHER);
    }
}
