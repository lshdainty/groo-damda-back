package io.groo.damda.securities.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import io.groo.damda.securities.type.MarketRegion;
import io.groo.damda.securities.type.SecuritiesMarketState;

/**
 * 한 시장의 지금 장 상태.
 *
 * <p>토스는 장 일정(세션 시각)을 주고 상태는 안 준다 — 서버가 지금 시각으로 상태를 계산하고 세션 칸도 채운다.
 * 나무는 대표 종목 시세에 상태 코드가 딸려 온다 — 상태만 채운다.
 *
 * @param market          시장
 * @param state           장 상태. 모르면 null
 * @param date            상태를 정한 거래일({@code yyyy-MM-dd}). 모르면 null
 * @param regularOpen     그 거래일 정규장 시작(오프셋 ISO-8601). 모르면 null
 * @param regularClose    그 거래일 정규장 끝. 모르면 null
 * @param nextBusinessDay 다음 거래일({@code yyyy-MM-dd}). 모르면 null
 * @param asOf            서버가 판정한 시각
 */
@Schema(name = "SecuritiesMarketStatus")
public record MarketStatus(
        MarketRegion market,
        SecuritiesMarketState state,
        String date,
        String regularOpen,
        String regularClose,
        String nextBusinessDay,
        String asOf
) {
}
