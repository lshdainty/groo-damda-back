package io.groo.damda.stock.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 종목 마스터 동기화 보류 기준. {@code app.stock.sync.hold.*} 를 바인딩한다.
 *
 * <p>정기 회차(SCHEDULE)만 본다 — 빈 DB 첫 적재(BACKFILL)와 승인 반영(APPROVAL)은 기준을 보지 않는다.
 * <ul>
 *   <li>시장 추가 기준 = max({@code insertMin}, floor(활성 × {@code insertRatio})). 추가가 이 값을 넘으면 보류</li>
 *   <li>시장 비활성 기준 = max({@code deactivateMin}, floor(활성 × {@code deactivateRatio})). 비활성이 이 값을 넘으면 보류</li>
 *   <li>회차 전체 비활성 합이 {@code runDeactivateMax} 를 넘으면 비활성이 하나라도 있는 시장을 모두 보류</li>
 * </ul>
 * 상장 목록이 빈 시장은 기준을 보지 않는다 — 활성 행이 남아 있으면 항상 보류하고, 회차 전체 비활성 합에는 넣지 않는다.
 * 수정만으로는 보류하지 않는다. 비율은 BigDecimal 이다(소수점은 BigDecimal 규칙).
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.stock.sync.hold")
public class StockMasterSyncHoldProperties {

    /** 꺼 두면 아무 시장도 보류하지 않는다(예전처럼 전부 반영). 상장 목록이 빈 시장은 손대지 않는다. */
    private boolean enabled = true;

    private int insertMin = 50;

    private BigDecimal insertRatio = new BigDecimal("0.05");

    private int deactivateMin = 30;

    private BigDecimal deactivateRatio = new BigDecimal("0.01");

    private int runDeactivateMax = 200;
}
