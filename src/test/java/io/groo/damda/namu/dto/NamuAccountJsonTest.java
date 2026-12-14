package io.groo.damda.namu.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link NamuAccountDto.Account} 는 우리 API({@code GET /api/v1/namu/accounts})로 <b>front · app 이 읽는 이름</b>
 * ({@code accountNo} · {@code accountType})으로 나가야 한다 — 자바 객체를 비교해서는 못 잡는 자리라 JSON 을 본다.
 *
 * <p>나무 계좌목록({@code acct_no} · {@code acct_type})은 L1 원본 DTO({@code NamuCommonApiDto.AcctInfoOutput0})가 읽고
 * 서비스가 옮긴다 — 그 파싱은 {@code NamuL1ApiTest} 가 본다.
 */
class NamuAccountJsonTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("usable 은 나가는 쪽에만 있다 — 화면이 어느 계좌를 고를지 여기서 안다")
    void usableIsAnOutboundOnlyFlag() throws Exception {
        JsonNode node = mapper.readTree(mapper.writeValueAsString(
            NamuAccountDto.Account.of("12345678-01", "01").withUsable(true)));

        assertThat(node.get("usable").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("우리 응답은 accountNo 로 나간다 — 클라이언트가 읽는 이름이다")
    void writesOurFieldNames() throws Exception {
        JsonNode node = mapper.readTree(mapper.writeValueAsString(
            NamuAccountDto.Account.of("12345678-01", "01")));

        assertThat(node.fieldNames()).toIterable()
            .containsExactlyInAnyOrder("accountNo", "accountType", "usable");
    }
}
