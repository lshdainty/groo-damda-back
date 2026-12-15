package io.groo.damda.securities.service.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.groo.damda.securities.type.SecuritiesMarketState;

import java.math.BigDecimal;

/**
 * 증권사 무관 현재가. 가계부 자산 평가와 시세 화면이 같이 쓰는 한 가지 모양이다.
 *
 * <p>증권사마다 응답 필드명이 다르다(토스 {@code lastPrice}, 나무 국내 {@code stck_prpr}, 나무 해외 {@code trdprc}).
 * 그 차이는 게이트웨이 구현이 흡수하고 여기부터는 한 모양으로 흐른다.
 *
 * <p><b>숫자 규칙</b> — 계산에 쓰는 {@link #price} · {@link #previousClose} 만 BigDecimal(JSON 숫자)이다. 둘 다
 * API 토큰 공개 계약({@code /securities/prices})에 숫자로 나가 있어 바꿀 수 없다. 표시만 하는 칸은 문자열로 둔다.
 * 문자열로 내려고 {@code @JsonSerialize(ToStringSerializer)} 를 달면 안 된다 — 웹 MVC 가 Jackson 3 라 그
 * 어노테이션이 먹지 않는다. 그래서 칸 타입 자체를 정한다.
 *
 * <p><b>칸은 더하기만 한다.</b> 앞 넷({@code symbol · price · currency · previousClose})이 예전 모양이고 뒤 넷은
 * 4a 에서 더했다. 나무 목록 시세의 예전 모양({@code marketState} 포함)도 이 레코드의 부분집합이다.
 *
 * @param symbol        stock_master 기준 종목코드
 * @param price         현재가 (거래 통화 기준)
 * @param currency      거래 통화. 원화면 KRW
 * @param previousClose 전일 종가 (거래 통화 기준). 못 구하면 null — 등락 표시에만 쓰여 평가액에는 영향이 없다.
 *                      나무는 시세 응답에 딸려 오고, 토스는 서버가 일봉으로 채운다(시장 날짜마다 종목당 1콜)
 * @param marketCode    stock_master 시장코드({@code KOSPI} · {@code US} …). 마스터에 없는 종목이면 null
 * @param exchangeCode  stock_master 거래소 — 미국은 {@code NASDAQ} · {@code NYSE} …, 그 밖은 시장코드와 같은 값.
 *                      마스터에 없거나 아직 못 채운 행이면 null
 * @param marketState   장 상태. 증권사가 안 주면 null
 * @param asOf          서버가 이 값을 상류에서 받은 시각(오프셋 ISO-8601). 지난 값이면 그때의 시각이다
 * @param stale         새로 못 받아 지난 값을 낸 것인가. 화면이 "지연" 표시에 쓴다
 */
public record PriceQuote(
        String symbol,
        BigDecimal price,
        String currency,
        BigDecimal previousClose,
        String marketCode,
        String exchangeCode,
        SecuritiesMarketState marketState,
        String asOf,
        boolean stale
) {

    /** 같은 값을 지난 값 표시로 낸다 — 캐시가 신선 기간을 넘긴 값을 대신 낼 때. */
    public PriceQuote asStale() {
        return new PriceQuote(symbol, price, currency, previousClose, marketCode, exchangeCode, marketState, asOf, true);
    }

    /**
     * 원화 종목인지 — 환산이 필요한지 가르는 내부 판별.
     *
     * <p>{@code @JsonIgnore} 가 붙은 이유 — Jackson 은 {@code isXxx()} 를 getter 로 잡는다. 빼 두지 않으면 내부
     * 판별용 불리언이 {@code krw} 필드로 응답과 스펙에 새어 나가고 클라이언트가 그걸 계약으로 읽는다.
     */
    @JsonIgnore
    public boolean isKrw() {
        return currency == null || "KRW".equals(currency);
    }
}
