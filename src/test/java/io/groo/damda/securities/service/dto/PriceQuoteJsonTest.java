package io.groo.damda.securities.service.dto;

import io.groo.damda.securities.type.SecuritiesMarketState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link PriceQuote} 의 <b>JSON 모양</b>. 웹 MVC 와 같은 Jackson 3 으로 직렬화해 본다 — 자바 객체를 비교해서는 못 잡는
 * 자리다(예전엔 Jackson 이 {@code isKrw()} 를 getter 로 잡아 {@code krw} 칸을 내보냈다).
 */
class PriceQuoteJsonTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    private static PriceQuote quote(String currency) {
        return new PriceQuote("005930", new BigDecimal("70000"), currency, new BigDecimal("69500"), "KOSPI",
            null,
            SecuritiesMarketState.REGULAR, "2026-12-14T10:00:00+09:00", false);
    }

    @Test
    @DisplayName("칸은 옛 넷 + 4a 에서 더한 넷 + 거래소뿐이다 — 내부 판별용 isKrw() 는 안 나간다")
    void fields() {
        JsonNode json = mapper.readTree(mapper.writeValueAsString(quote("KRW")));

        assertThat(json.propertyNames()).containsExactlyInAnyOrder(
            "symbol", "price", "currency", "previousClose", "marketCode", "exchangeCode", "marketState", "asOf",
            "stale");
    }

    @Test
    @DisplayName("계산 칸은 JSON 숫자, 장 상태는 나무 어휘 문자열, 지연 표시는 불리언")
    void types() {
        JsonNode json = mapper.readTree(mapper.writeValueAsString(quote("KRW").asStale()));

        assertThat(json.get("price").isNumber()).isTrue();
        assertThat(json.get("previousClose").isNumber()).isTrue();
        assertThat(json.get("marketState").asString()).isEqualTo("REGULAR");
        assertThat(json.get("stale").asBoolean()).isTrue();
        assertThat(json.get("asOf").asString()).isEqualTo("2026-12-14T10:00:00+09:00");
    }

    @Test
    @DisplayName("판별 자체는 그대로 — 통화가 없거나 KRW 면 원화다")
    void stillClassifies() {
        assertThat(quote(null).isKrw()).isTrue();
        assertThat(quote("KRW").isKrw()).isTrue();
        assertThat(quote("USD").isKrw()).isFalse();
    }
}
