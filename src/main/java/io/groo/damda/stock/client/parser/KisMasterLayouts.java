package io.groo.damda.stock.client.parser;

import io.groo.damda.stock.type.MasterFile;

import java.util.List;

/**
 * KIS 마스터파일 필드 배치. 이름 · 길이는 KIS 공식 정제 스크립트
 * ({@code https://github.com/koreainvestment/open-trading-api/tree/main/stocks_info})를 그대로 옮겼다.
 *
 * <p><b>국내 {@code .mst} 고정영역(tail)</b> — 행 = 단축코드(9) + 표준코드(12) + 한글명(가변) + tail.
 * 스크립트는 {@code row[-228:]} 처럼 개행을 포함한 길이(228/222/185)로 자르지만 이 서버는 개행을 떼고 읽으므로
 * 1 작은 227/221/184 가 맞다. 길이 합이 그 값과 같은지는 {@link FixedWidthLayout} 이 클래스 로딩 때 검증하고,
 * 실제 파일(2026-12-15 배포본 코스피 2,583 · 코스닥 1,839 · 코넥스 109행)로 상장일자 필드가 전 행에서 8자리 날짜로
 * 떨어지는 것까지 대사했다. tail 은 전 행 ASCII 라 문자 = 바이트다.
 *
 * <p>필드 이름은 스크립트의 컬럼명 그대로다 — 시장마다 표기가 다르다(코스피 "그룹코드" / 코스닥 · 코넥스
 * "증권그룹구분코드"). 원천 보관({@code stock_master_source.payload})용이라 원문을 지킨다.
 *
 * <p><b>해외 {@code .cod}</b> — 탭 구분 24컬럼. 이름은 {@code overseas_stock_code.py} 의 {@code columns} 그대로.
 */
final class KisMasterLayouts {

    private KisMasterLayouts() {
    }

    /** 국내 {@code .mst} 앞부분 필드 이름 — 스크립트 {@code part1_columns}. 단축코드(9) + 표준코드(12) + 한글명(가변). */
    static final String DOMESTIC_SHORT_CODE = "단축코드";
    static final String DOMESTIC_STANDARD_CODE = "표준코드";
    static final String DOMESTIC_NAME = "한글명";

    /** {@code kospi_code.mst} tail — {@code kis_kospi_code_mst.py} 의 {@code field_specs} · {@code part2_columns}. 70필드. */
    static final FixedWidthLayout KOSPI_TAIL = FixedWidthLayout.of(227,
        "그룹코드", 2,
        "시가총액규모", 1,
        "지수업종대분류", 4,
        "지수업종중분류", 4,
        "지수업종소분류", 4,
        "제조업", 1,
        "저유동성", 1,
        "지배구조지수종목", 1,
        "KOSPI200섹터업종", 1,
        "KOSPI100", 1,
        "KOSPI50", 1,
        "KRX", 1,
        "ETP", 1,
        "ELW발행", 1,
        "KRX100", 1,
        "KRX자동차", 1,
        "KRX반도체", 1,
        "KRX바이오", 1,
        "KRX은행", 1,
        "SPAC", 1,
        "KRX에너지화학", 1,
        "KRX철강", 1,
        "단기과열", 1,
        "KRX미디어통신", 1,
        "KRX건설", 1,
        "Non1", 1,
        "KRX증권", 1,
        "KRX선박", 1,
        "KRX섹터_보험", 1,
        "KRX섹터_운송", 1,
        "SRI", 1,
        "기준가", 9,
        "매매수량단위", 5,
        "시간외수량단위", 5,
        "거래정지", 1,
        "정리매매", 1,
        "관리종목", 1,
        "시장경고", 2,
        "경고예고", 1,
        "불성실공시", 1,
        "우회상장", 1,
        "락구분", 2,
        "액면변경", 2,
        "증자구분", 2,
        "증거금비율", 3,
        "신용가능", 1,
        "신용기간", 3,
        "전일거래량", 12,
        "액면가", 12,
        "상장일자", 8,
        "상장주수", 15,
        "자본금", 21,
        "결산월", 2,
        "공모가", 7,
        "우선주", 1,
        "공매도과열", 1,
        "이상급등", 1,
        "KRX300", 1,
        "KOSPI", 1,
        "매출액", 9,
        "영업이익", 9,
        "경상이익", 9,
        "당기순이익", 5,
        "ROE", 9,
        "기준년월", 8,
        "시가총액", 9,
        "그룹사코드", 3,
        "회사신용한도초과", 1,
        "담보대출가능", 1,
        "대주가능", 1
    );

    /** {@code kosdaq_code.mst} tail — {@code kis_kosdaq_code_mst.py} 의 {@code field_specs} · {@code part2_columns}. 64필드. */
    static final FixedWidthLayout KOSDAQ_TAIL = FixedWidthLayout.of(221,
        "증권그룹구분코드", 2,
        "시가총액 규모 구분 코드 유가", 1,
        "지수업종 대분류 코드", 4,
        "지수 업종 중분류 코드", 4,
        "지수업종 소분류 코드", 4,
        "벤처기업 여부 (Y/N)", 1,
        "저유동성종목 여부", 1,
        "KRX 종목 여부", 1,
        "ETP 상품구분코드", 1,
        "KRX100 종목 여부 (Y/N)", 1,
        "KRX 자동차 여부", 1,
        "KRX 반도체 여부", 1,
        "KRX 바이오 여부", 1,
        "KRX 은행 여부", 1,
        "기업인수목적회사여부", 1,
        "KRX 에너지 화학 여부", 1,
        "KRX 철강 여부", 1,
        "단기과열종목구분코드", 1,
        "KRX 미디어 통신 여부", 1,
        "KRX 건설 여부", 1,
        "(코스닥)투자주의환기종목여부", 1,
        "KRX 증권 구분", 1,
        "KRX 선박 구분", 1,
        "KRX섹터지수 보험여부", 1,
        "KRX섹터지수 운송여부", 1,
        "KOSDAQ150지수여부 (Y,N)", 1,
        "주식 기준가", 9,
        "정규 시장 매매 수량 단위", 5,
        "시간외 시장 매매 수량 단위", 5,
        "거래정지 여부", 1,
        "정리매매 여부", 1,
        "관리 종목 여부", 1,
        "시장 경고 구분 코드", 2,
        "시장 경고위험 예고 여부", 1,
        "불성실 공시 여부", 1,
        "우회 상장 여부", 1,
        "락구분 코드", 2,
        "액면가 변경 구분 코드", 2,
        "증자 구분 코드", 2,
        "증거금 비율", 3,
        "신용주문 가능 여부", 1,
        "신용기간", 3,
        "전일 거래량", 12,
        "주식 액면가", 12,
        "주식 상장 일자", 8,
        "상장 주수(천)", 15,
        "자본금", 21,
        "결산 월", 2,
        "공모 가격", 7,
        "우선주 구분 코드", 1,
        "공매도과열종목여부", 1,
        "이상급등종목여부", 1,
        "KRX300 종목 여부 (Y/N)", 1,
        "매출액", 9,
        "영업이익", 9,
        "경상이익", 9,
        "단기순이익", 5,
        "ROE(자기자본이익률)", 9,
        "기준년월", 8,
        "전일기준 시가총액 (억)", 9,
        "그룹사 코드", 3,
        "회사신용한도초과여부", 1,
        "담보대출가능여부", 1,
        "대주가능여부", 1
    );

    /** {@code konex_code.mst} tail — {@code kis_konex_code_mst.py} 의 음수 슬라이스({@code row[-184:-182]} …)를 길이로 옮겼다. 38필드. */
    static final FixedWidthLayout KONEX_TAIL = FixedWidthLayout.of(184,
        "증권그룹구분코드", 2,
        "주식 기준가", 9,
        "정규 시장 매매 수량 단위", 5,
        "시간외 시장 매매 수량 단위", 5,
        "거래정지 여부", 1,
        "정리매매 여부", 1,
        "관리 종목 여부", 1,
        "시장 경고 구분 코드", 2,
        "시장 경고위험 예고 여부", 1,
        "불성실 공시 여부", 1,
        "우회 상장 여부", 1,
        "락구분 코드", 2,
        "액면가 변경 구분 코드", 2,
        "증자 구분 코드", 2,
        "증거금 비율", 3,
        "신용주문 가능 여부", 1,
        "신용기간", 3,
        "전일 거래량", 12,
        "주식 액면가", 12,
        "주식 상장 일자", 8,
        "상장 주수(천)", 15,
        "자본금", 21,
        "결산 월", 2,
        "공모 가격", 7,
        "우선주 구분 코드", 1,
        "공매도과열종목여부", 1,
        "이상급등종목여부", 1,
        "KRX300 종목 여부", 1,
        "매출액", 9,
        "영업이익", 9,
        "경상이익", 9,
        "단기순이익", 5,
        "ROE", 9,
        "기준년월", 8,
        "전일기준 시가총액(억)", 9,
        "회사신용한도초과여부", 1,
        "담보대출가능여부", 1,
        "대주가능여부", 1
    );

    /**
     * 파일의 tail 배치. {@code MasterFile.domesticTailLength} 와 길이가 다르면 둘 중 하나가 틀린 것이라
     * 조용히 자르지 않고 멈춘다.
     */
    static FixedWidthLayout domesticTailOf(MasterFile file) {
        FixedWidthLayout layout = switch (file) {
            case KIS_KOSPI -> KOSPI_TAIL;
            case KIS_KOSDAQ -> KOSDAQ_TAIL;
            case KIS_KONEX -> KONEX_TAIL;
            default -> throw new IllegalArgumentException("KIS 국내 주식 파일이 아니다: " + file);
        };
        if (layout.recordSize() != file.getDomesticTailLength()) {
            throw new IllegalStateException("tail 길이 불일치 — 배치 %d, MasterFile %d: %s"
                .formatted(layout.recordSize(), file.getDomesticTailLength(), file));
        }
        return layout;
    }

    /** 업종지수({@code idxcode.mst}) — 시장구분(1) + 업종코드(4) + 업종명(가변). KIS 정제 스크립트가 없어 자리 이름을 붙였다. */
    static final String INDEX_MARKET_FLAG = "시장구분";
    static final String INDEX_CODE = "업종코드";
    static final String INDEX_NAME = "업종명";

    /** 해외 {@code .cod} 24컬럼 — {@code overseas_stock_code.py} 의 {@code columns}. 순서가 곧 컬럼 번호다. */
    static final List<String> OVERSEAS_COLUMNS = List.of(
        "National code", "Exchange id", "Exchange code", "Exchange name", "Symbol", "realtime symbol",
        "Korea name", "English name", "Security type(1:Index,2:Stock,3:ETP(ETF),4:Warrant)", "currency",
        "float position", "data type", "base price", "Bid order size", "Ask order size",
        "market start time(HHMM)", "market end time(HHMM)", "DR 여부(Y/N)", "DR 국가코드", "업종분류코드",
        "지수구성종목 존재 여부(0:구성종목없음,1:구성종목있음)", "Tick size Type",
        "구분코드(001:ETF,002:ETN,003:ETC,004:Others,005:VIX Underlying ETF,006:VIX Underlying ETN)",
        "Tick size type 상세");
}
