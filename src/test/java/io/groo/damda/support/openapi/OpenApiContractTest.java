package io.groo.damda.support.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 공개 스펙(<code>/v3/api-docs</code>)이 <b>실제로 나가는 것</b>과 같은 말을 하는지.
 *
 * <p>이 레포엔 코드젠도 공유 타입도 없어서 front·app 은 이 문서를 읽고 손으로 짠다. 문서가
 * 틀리면 컴파일도 테스트도 안 깨지고 <b>클라이언트만 조용히 틀린다</b> — 그래서 문서 쪽을
 * 여기서 붙잡아 둔다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class OpenApiContractTest {

    @LocalServerPort int port;

    private JsonNode doc;

    @BeforeEach
    void fetch() throws Exception {
        doc = new ObjectMapper().readTree(RestClient.create().get()
            .uri("http://localhost:" + port + "/v3/api-docs")
            .retrieve().body(String.class));
    }

    private JsonNode schema(String name) {
        JsonNode s = doc.path("components").path("schemas").path(name);
        assertThat(s.isMissingNode()).as("스키마 %s 가 스펙에 없다", name).isFalse();
        return s;
    }

    private JsonNode props(String name) {
        return schema(name).path("properties");
    }

    @Nested
    @DisplayName("증권사 크리덴셜 — 증권사별 경로 하나만 남는다")
    class CredentialBodies {

        @Test
        @DisplayName("등록은 apiKey/apiSecret 로 문서화된다")
        void securitiesBody() {
            assertThat(props("SecuritiesCredentialRegisterRequest").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("apiKey", "apiSecret");
        }

        @Test
        @DisplayName("옛 토스 전용 경로는 문서에서 사라졌다 — 되살아나면 클라이언트가 둘 중 하나를 잘못 고른다")
        void legacyPathIsGone() {
            assertThat(doc.path("paths").has("/api/v1/users/me/toss-credential")).isFalse();
            assertThat(doc.path("components").path("schemas").has("TossCredentialRegisterRequest")).isFalse();
        }
    }

    @Nested
    @DisplayName("환율·계좌 — 증권사별 응답이 안 섞인다")
    class BrokerSpecificSchemas {

        @Test
        @DisplayName("증권사 무관 환율은 base/quote/rate(+ 4a 의 asOf) 다 — 공개 · 나무 경로가 같은 스키마 하나를 쓴다")
        void securitiesExchangeRate() {
            assertThat(props("ExchangeRate").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("base", "quote", "rate", "asOf");
        }

        @Test
        @DisplayName("토스 환율은 별도 스키마로 남는다")
        void tossExchangeRate() {
            assertThat(props("TossExchangeRateResponse").has("baseCurrency")).isTrue();
        }

        @Test
        @DisplayName("나무 계좌와 토스 계좌가 갈라져 있다")
        void accounts() {
            // usable — 계좌구분이 도메인을 정하므로 목록만으론 어느 걸 골라야 할지 모른다.
            // 화면이 고를 수 있게 서버가 표시한다(나무가 주는 필드가 아니다).
            assertThat(props("NamuAccount").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("accountNo", "accountType", "usable");
            assertThat(props("TossAccount").has("accountSeq")).isTrue();
        }
    }

    @Nested
    @DisplayName("4b — 증권 공통 경로(종목 상세 · 계좌 계열)")
    class SecuritiesCommon {

        private JsonNode op(String path) {
            JsonNode get = doc.path("paths").path(path).path("get");
            assertThat(get.isMissingNode()).as("경로 %s 가 스펙에 없다", path).isFalse();
            return get;
        }

        private java.util.List<String> params(String path) {
            java.util.List<String> names = new java.util.ArrayList<>();
            op(path).path("parameters").forEach(p -> names.add(p.path("name").asText()));
            return names;
        }

        @Test
        @DisplayName("새 경로 13개가 문서에 있고 증권사 인자를 받는다")
        void pathsExist() {
            for (String path : java.util.List.of("/api/v1/securities/quote", "/api/v1/securities/orderbook",
                    "/api/v1/securities/trades", "/api/v1/securities/investor-trading",
                    "/api/v1/securities/market-status", "/api/v1/securities/instruments",
                    "/api/v1/securities/accounts", "/api/v1/securities/holdings", "/api/v1/securities/cash",
                    "/api/v1/securities/transactions", "/api/v1/securities/orders",
                    "/api/v1/securities/orders/{orderId}", "/api/v1/securities/realized-pnl")) {
                assertThat(params(path)).as(path).contains("broker");
            }
            assertThat(params("/api/v1/securities/transactions"))
                .contains("accountId", "from", "to", "cursor", "size");
            assertThat(params("/api/v1/securities/orders"))
                .contains("accountId", "status", "from", "to", "cursor", "size");
            assertThat(params("/api/v1/securities/quote")).contains("symbol", "market");
        }

        @Test
        @DisplayName("주문은 조회만 — /securities/orders 에 GET 밖의 메서드가 없다")
        void ordersAreReadOnly() {
            JsonNode orders = doc.path("paths").path("/api/v1/securities/orders");
            assertThat(orders.fieldNames()).toIterable().containsExactly("get");
        }

        @Test
        @DisplayName("상세 묶음은 quote · orderbook 만 — 같은 응답에 딸려 온 종목 정보(info)는 싣지 않는다")
        void quoteBundleHidesInfo() {
            assertThat(props("SecuritiesQuoteBundle").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("quote", "orderbook");
        }

        @Test
        @DisplayName("보유 전체는 증권사 · 계좌 · 종목 · 통화별 요약 · 원화 합계 · 시각 — 토스 옛 보유 스키마와 이름이 겹치지 않는다")
        void holdingsSchemas() {
            assertThat(props("SecuritiesHoldingsOverview").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("broker", "accountId", "items", "byCurrency", "totalKrw", "asOf");
            assertThat(props("HoldingsOverview").has("totalPurchaseAmount")).as("토스 옛 보유 모양이 남는다").isTrue();
        }

        @Test
        @DisplayName("주문 · 거래내역 공통 스키마 — 종류 · 상태는 공통 어휘, 원문은 따로")
        void orderAndTransactionSchemas() {
            assertThat(props("SecuritiesOrder").has("status")).isTrue();
            assertThat(props("SecuritiesOrder").has("statusName")).isTrue();
            assertThat(props("SecuritiesTransaction").has("kind")).isTrue();
            assertThat(props("SecuritiesTransaction").has("kindName")).isTrue();
        }
    }

    @Nested
    @DisplayName("값의 모양")
    class ValueShapes {

        @Test
        @DisplayName("현재가 응답에 내부 판별용 krw 가 없다 — 옛 넷 + 4a 에서 더한 넷")
        void priceQuoteHasNoKrwFlag() {
            assertThat(props("PriceQuote").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("symbol", "price", "currency", "previousClose",
                    "marketCode", "exchangeCode", "marketState", "asOf", "stale");
        }

        @Test
        @DisplayName("수량·평단가는 문자열로 문서화된다 — 실제로 문자열이 나간다")
        void decimalsAreDocumentedAsString() {
            assertThat(props("HoldingResponse").path("quantity").path("type").asText())
                .isEqualTo("string");
            assertThat(props("HoldingResponse").path("avgPrice").path("type").asText())
                .isEqualTo("string");
            assertThat(props("TradeResponse").path("quantity").path("type").asText())
                .isEqualTo("string");
        }

        @Test
        @DisplayName("나무 국내시세의 marketCode 는 나무 어휘만 받는다고 밝힌다")
        void namuMarketCodeIsEnumerated() {
            JsonNode param = doc.path("paths").path("/api/v1/namu/kr/price").path("get")
                .path("parameters");
            JsonNode marketCode = null;
            for (JsonNode p : param) {
                if ("marketCode".equals(p.path("name").asText())) {
                    marketCode = p;
                }
            }
            assertThat(marketCode).as("marketCode 파라미터가 스펙에 없다").isNotNull();
            assertThat(marketCode.path("schema").path("enum")).isNotEmpty();
            assertThat(marketCode.path("schema").path("enum").toString())
                .contains("KRX").contains("NXT").contains("UNT").doesNotContain("KOSPI");
        }
    }

    /**
     * 할 일 — {@code tags[]} 를 진실로 삼되 {@code category} 는 계속 나간다.
     *
     * <p>여기에 검증이 <b>하나도 없었다</b>. 웹·앱은 이 문서를 읽고 손으로 짜는데, 할 일은 두
     * 클라이언트가 모두 {@code category} 문자열만 보내고 {@code tagIds} 는 아무도 안 보낸다.
     * 서버가 그 문자열로 태그를 확보해 매핑을 남기는 다리를 놓았으므로(QA #79), 이제
     * <b>둘 다 계약</b>이다 — 어느 한쪽이 문서에서 사라지면 나머지 한쪽만 보고 짠 클라이언트가
     * 조용히 틀린다. 특히 {@code category} 를 걷어내는 다음 라운드는 여기서 먼저 걸려야 한다.
     */
    @Nested
    @DisplayName("할 일 — category 와 tags 가 함께 문서화된다")
    class TodoTagContract {

        @Test
        @DisplayName("응답은 category 와 tags 를 함께 싣는다")
        void responseCarriesBoth() {
            assertThat(props("TodoResponse").has("category")).isTrue();
            assertThat(props("TodoResponse").has("tags")).isTrue();
        }

        @Test
        @DisplayName("등록·수정 요청은 category 와 tagIds 를 모두 받는다고 밝힌다")
        void requestsDocumentBothInputs() {
            assertThat(props("TodoCreateRequest").has("category")).isTrue();
            assertThat(props("TodoCreateRequest").has("tagIds")).isTrue();
            assertThat(props("TodoUpdateRequest").has("category")).isTrue();
            assertThat(props("TodoUpdateRequest").has("tagIds")).isTrue();
        }

        @Test
        @DisplayName("태그 응답에 usageCount 가 있다 — 화면 삭제 확인창이 이 숫자를 읽는다")
        void tagResponseCarriesUsageCount() {
            assertThat(props("TodoTagResponse").fieldNames()).toIterable()
                .containsExactlyInAnyOrder(
                    "rowId", "userRowId", "tagName", "color", "createAt", "modifyAt", "usageCount");
        }
    }

    /**
     * 메모 태그 — {@code tag} 문자열과 {@code memoTagRowId} 가 함께 문서화된다.
     *
     * <p>할 일이 {@code category} 와 {@code tags} 를 못 박은 것과 같은 이유다(#314). 메모도
     * 두 클라이언트가 이 문서를 읽고 손으로 짜는데, 지금 보내는 것은 {@code tag} 문자열
     * 하나뿐이고 서버가 그것으로 마스터를 확보해 FK 를 채운다(QA #98). 아이디는 새로 생긴
     * 태그 관리 화면이 쓰는 길이다 — <b>둘 다 계약</b>이라 어느 한쪽이 문서에서 사라지면
     * 나머지 한쪽만 보고 짠 클라이언트가 조용히 틀린다.
     *
     * <p>{@code memo.tag} 를 걷어내는 다음 라운드는 여기서 먼저 걸려야 한다.
     */
    @Nested
    @DisplayName("메모 — tag 문자열과 태그 마스터 아이디가 함께 문서화된다")
    class MemoTagContract {

        @Test
        @DisplayName("응답은 tag 와 memoTagRowId 를 함께 싣는다")
        void responseCarriesBoth() {
            assertThat(props("MemoResponse").has("tag")).isTrue();
            assertThat(props("MemoResponse").has("memoTagRowId")).isTrue();
        }

        @Test
        @DisplayName("등록·수정 요청은 tag 와 memoTagRowId 를 모두 받는다고 밝힌다")
        void requestsDocumentBothInputs() {
            assertThat(props("MemoCreateRequest").has("tag")).isTrue();
            assertThat(props("MemoCreateRequest").has("memoTagRowId")).isTrue();
            assertThat(props("MemoUpdateRequest").has("tag")).isTrue();
            assertThat(props("MemoUpdateRequest").has("memoTagRowId")).isTrue();
        }

        @Test
        @DisplayName("태그 응답에 usageCount 가 있다 — 화면 삭제 확인창이 이 숫자를 읽는다")
        void tagResponseCarriesUsageCount() {
            assertThat(props("MemoTagResponse").fieldNames()).toIterable()
                .containsExactlyInAnyOrder(
                    "rowId", "userRowId", "tagName", "color", "createAt", "modifyAt", "usageCount");
        }

        @Test
        @DisplayName("태그 관리 경로가 할 일 태그와 같은 모양으로 문서화된다")
        void tagPathsMirrorTodoTag() {
            assertThat(doc.path("paths").path("/api/v1/memo-tag").has("post")).isTrue();
            assertThat(doc.path("paths").path("/api/v1/memo-tags").has("get")).isTrue();
            assertThat(doc.path("paths").path("/api/v1/memo-tag/{id}").has("put")).isTrue();
            assertThat(doc.path("paths").path("/api/v1/memo-tag/{id}").has("delete")).isTrue();
        }
    }
}
