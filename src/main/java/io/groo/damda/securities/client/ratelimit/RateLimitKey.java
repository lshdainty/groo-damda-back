package io.groo.damda.securities.client.ratelimit;

import io.groo.damda.securities.type.SecuritiesBroker;

import java.util.Objects;

/**
 * 유량을 세는 단위 — <b>증권사 × 사용자</b>(필요하면 그룹 문자열).
 *
 * <p>사용자가 들어가는 이유: 증권사 한도는 서버 전체가 아니라 <b>AppKey</b> 기준이고, 담다는 사용자마다
 * 본인 키로 부른다(나무: AppKey 하나당 모든 API 합산 초당 5건). 한 사용자가 한도를 다 써도 다른
 * 사용자의 호출을 막을 이유가 없다.
 *
 * <p>{@code group} 은 같은 키 안에서 한도를 따로 세는 API 묶음이 있는 증권사용이다(나무는 전 API 합산이라
 * 쓰지 않는다 — null).
 */
public record RateLimitKey(SecuritiesBroker broker, Long userRowId, String group) {

    public RateLimitKey {
        Objects.requireNonNull(broker, "broker");
    }

    public static RateLimitKey of(SecuritiesBroker broker, Long userRowId) {
        return new RateLimitKey(broker, userRowId, null);
    }
}
