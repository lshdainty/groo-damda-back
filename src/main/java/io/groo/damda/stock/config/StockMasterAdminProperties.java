package io.groo.damda.stock.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 종목 마스터 관리자 요청 처리 설정. {@code app.stock.admin.*} 를 바인딩한다.
 *
 * <p>요청은 카드 수집기가 {@code stock_master_admin_request} 에 넣고, 백엔드가 주기적으로 집어 처리한다.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.stock.admin")
public class StockMasterAdminProperties {

    /**
     * 요청을 받아 주는 관리자 — SSO 토큰의 {@code userNo}(desk {@code users.sso_user_row_id} 와 같은 체계) 목록.
     * 비어 있으면 모든 요청을 REJECTED 로 닫는다.
     */
    private List<Long> ssoUserIds = new ArrayList<>();

    private Request request = new Request();

    public boolean isAllowed(Long ssoUserNo) {
        return ssoUserNo != null && ssoUserIds != null && ssoUserIds.contains(ssoUserNo);
    }

    /** 요청 처리 주기. */
    @Getter
    @Setter
    public static class Request {
        private boolean enabled = true;

        /** 처리가 끝난 뒤 다음 처리까지 쉬는 시간(fixedDelay). 스케줄러 애너테이션이 같은 키를 읽는다. */
        private Duration pollDelay = Duration.ofSeconds(30);

        /** PROCESSING 인 채로 이만큼 지나면 멈춘 것으로 보고 FAILED 로 닫는다. */
        private Duration stuckAfter = Duration.ofMinutes(10);
    }
}
