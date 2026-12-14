package io.groo.damda.namu.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 나무 <b>오류 응답</b>(HTTP 200 아님) 본문 — 게이트웨이가 만든다.
 *
 * <p>서식이 둘이다. 조회 중 거절은 업무 계층과 같은 {@code rsp_cd} · {@code rsp_msg}
 * (예: 400 {@code {"rsp_cd":"IGW40043","rsp_msg":"유효하지 않은 token 입니다."}} — 2026-12 dev 실측),
 * 키 거절은 {@code error_code} · {@code error_description}(예: 403 {@code IGW40031} — 공식 SDK
 * {@code nhplug/client.py} 의 {@code _server_message} 가 둘 다 훑는다). 그래서 둘 다 받고 앞의 것을 먼저 본다.
 *
 * <p>계좌번호 같은 다른 칸은 받지 않는다 — 진단에 필요 없고, 받지 않으면 로그로 샐 길도 없다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NamuErrorBody(
        @JsonProperty("rsp_cd") String rspCd,
        @JsonProperty("rsp_msg") String rspMsg,
        @JsonProperty("error_code") String errorCode,
        @JsonProperty("error_description") String errorDescription
) {

    /** {@code rsp_cd}, 없으면 {@code error_code}. 앞뒤 공백은 걷는다. */
    public String code() {
        String code = rspCd != null ? rspCd : errorCode;
        return code == null ? null : code.trim();
    }

    /** {@code rsp_msg}, 없으면 {@code error_description}. 로그 전용이다. */
    public String message() {
        return rspMsg != null ? rspMsg : errorDescription;
    }
}
