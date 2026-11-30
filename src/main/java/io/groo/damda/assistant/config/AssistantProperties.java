package io.groo.damda.assistant.config;

import io.groo.damda.assistant.type.AssistantAudience;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * 담다 챗봇 중계 설정 — {@code app.assistant.*}(담다 챗봇 13-②).
 *
 * <p><b>기본은 꺼짐이고, 값이 하나도 없어도 서버는 지금처럼 뜬다.</b> 이 코드는 운영 태그에도 실린다. 꺼져 있거나
 * 챗봇 주소 · 서비스 비밀 · 사람 표 비밀 · 암호화 키 중 하나라도 빠지면 새 문들은 {@code ASSIST_001} 하나로 답한다
 * ({@link #isUsable()}). 기동을 막지 않는 것은 일부러다 — 켜지 않은 환경에 값을 강요하지 않는다.
 *
 * <p>비밀 둘(서비스 비밀 · 사람 표 비밀)은 env 로만 받고, 이 클래스에 {@code toString} 을 두지 않는다
 * (Lombok {@code @Data} 금지 — 설정 덤프 · 예외 문장에 실리지 않게).
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.assistant")
public class AssistantProperties {

    /** 비밀값의 최소 길이. 챗봇의 {@code API_SERVICE_SECRET_MIN_CHARS}(32) 와 같다 — 더 짧으면 챗봇이 뜨지 않는다. */
    public static final int MIN_SECRET_CHARS = 32;

    /** 하루 요금 상한의 위 끝(달러). 챗봇의 {@code API_DAILY_COST_MAX} 와 같다 — 챗봇도 이 값으로 묶는다. */
    public static final BigDecimal DAILY_COST_MAX = new BigDecimal("1.00");

    /** 기본 상한이 설정에서 빠지거나 범위 밖일 때 쓰는 값. 챗봇의 기본({@code API_DAILY_COST})과 같다. */
    public static final BigDecimal DAILY_COST_FALLBACK = new BigDecimal("0.30");

    /** 기능 전체 스위치. 기본 꺼짐. */
    private boolean enabled = false;

    /** 챗봇 주소(안쪽 망). 예: {@code http://damda-agent-dev:8712}. 뒤의 {@code /chat} 등은 코드가 붙인다. */
    private String agentUrl;

    /** 백엔드 ↔ 챗봇 서비스 비밀. 챗봇 쪽 이름은 {@code DAMDA_AGENT_SERVICE_SECRET} — 같은 값을 넣는다. */
    private String serviceSecret;

    /** 사람 표({@code X-Damda-Caller})를 만드는 HMAC 비밀. 백엔드만 안다. 바꾸면 모든 사람의 표가 바뀐다(대화 · 한도가 끊긴다). */
    private String callerSecret;

    /** 누구에게 여는지. 기본 {@link AssistantAudience#NONE}. */
    private AssistantAudience audience = AssistantAudience.NONE;

    /** 사람이 상한을 고르지 않았을 때의 하루 요금 상한(달러). 0 초과 ~ {@link #DAILY_COST_MAX}. */
    private BigDecimal dailyCostDefault = DAILY_COST_FALLBACK;

    /** 챗봇 연결 시간 한도. */
    private Duration connectTimeout = Duration.ofSeconds(2);

    /**
     * 중계 한 번의 시간 한도 — 챗봇의 요청 한도(60초)보다 길고 엣지보다 짧게(13-contract §4: 엣지 > 백엔드 > 챗봇).
     * 흘려보내기는 이 시각이 지나면 위쪽 연결을 닫는다.
     */
    private Duration requestTimeout = Duration.ofSeconds(90);

    /** 사람당 동시에 열린 중계(묻기 + 흘려보내기) 수. */
    private int maxRelaysPerUser = 2;

    /** 서버 전체의 동시 중계 수 — 중계 하나가 요청 스레드 하나를 끝까지 쥔다(톰캣 기본 200 중 이만큼). */
    private int maxRelaysTotal = 20;

    /**
     * 사용자 키를 확인할 때 부르는 Anthropic 모델 목록 주소. <b>application.yml 에 고정값으로 적고 env 로 열지 않는다</b>
     * (키를 다른 곳으로 보내게 바꿀 수 없게). 검사만 가짜 서버로 돌린다.
     */
    private String modelCheckUrl = "https://api.anthropic.com/v1/models?limit=1";

    /** 키 확인 한 번의 시간 한도. */
    private Duration modelCheckTimeout = Duration.ofSeconds(5);

    /** 켜져 있고 필요한 값이 다 있는가. 암호화 키({@code APP_ENCRYPTION_KEY})는 부르는 쪽이 따로 본다. */
    public boolean isUsable() {
        return enabled
            && agentUrl != null && (agentUrl.startsWith("http://") || agentUrl.startsWith("https://"))
            && serviceSecret != null && serviceSecret.length() >= MIN_SECRET_CHARS
            && callerSecret != null && callerSecret.length() >= MIN_SECRET_CHARS;
    }

    /** 뒤의 {@code /} 를 뗀 챗봇 주소. */
    public String agentBase() {
        String url = agentUrl == null ? "" : agentUrl.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    /** 기본 상한 — 설정값이 범위 밖이면 {@link #DAILY_COST_FALLBACK}. */
    public BigDecimal effectiveDailyCostDefault() {
        BigDecimal value = dailyCostDefault;
        if (value == null || value.signum() <= 0 || value.compareTo(DAILY_COST_MAX) > 0 || value.scale() > 2) {
            return DAILY_COST_FALLBACK;
        }
        return value;
    }
}
