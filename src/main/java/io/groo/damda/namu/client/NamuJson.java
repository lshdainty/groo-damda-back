package io.groo.damda.namu.client;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.deser.std.StdScalarDeserializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;

/**
 * 나무 응답을 읽는 Jackson 설정 — {@code namuRestTemplate} 의 JSON 변환기가 쓴다.
 *
 * <p>L1 원본 봉투는 문서의 블록 · 필드를 <b>전부</b> 선언한다. 예전처럼 쓰는 칸만 골라 읽지 않으니, 문서와
 * 실제 응답이 조금만 어긋나도 응답 하나가 통째로 역직렬화 실패("증권사 API 오류")가 된다. 이 레포는 정확히 그 자리에서
 * 크게 당했다(#254: 기간별시세 {@code Output_0} 을 문서대로 배열로 받았는데 실제는 객체라 나무 조회가 전부 실패).
 * 그래서 나무 응답에만 두 가지를 너그럽게 둔다.
 *
 * <ol>
 *   <li><b>객체 ↔ 배열</b> — 배열 블록에 객체 하나가 오면 한 줄 목록으로({@code ACCEPT_SINGLE_VALUE_AS_ARRAY}),
 *       객체 블록에 원소 하나짜리 배열이 오면 그 원소로({@code UNWRAP_SINGLE_VALUE_ARRAYS}), 빈 배열이 오면 null 로
 *       ({@code ACCEPT_EMPTY_ARRAY_AS_NULL_OBJECT}) 읽는다. 문서(llms.txt)도 "Output_0 은 배열이 아닐 수 있다" 고 경고한다.</li>
 *   <li><b>숫자 칸</b>({@link LenientDecimalDeserializer}) — 문서가 숫자라고 적은 칸을 나무는 문자열로도 보낸다.
 *       공백은 걷고, 비었거나 숫자로 못 읽으면 <b>그 칸만</b> null 이다. 한 칸 때문에 잔고 · 시세 응답 전체를 버리지 않는다
 *       (예전엔 모든 칸을 문자열로 받아 이상한 값이 와도 응답은 살았다 — 그 성질을 잃지 않으려는 것이다).</li>
 * </ol>
 */
public final class NamuJson {

    private NamuJson() {
    }

    /** 나무 응답용 매퍼 설정 — 스프링 기본(모르는 칸 무시 등) 위에 위 두 가지를 더한다. */
    public static JsonMapper.Builder configure(JsonMapper.Builder builder) {
        return builder
            .enable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY,
                DeserializationFeature.UNWRAP_SINGLE_VALUE_ARRAYS,
                DeserializationFeature.ACCEPT_EMPTY_ARRAY_AS_NULL_OBJECT)
            .addModule(new SimpleModule("namu-lenient-decimal")
                .addDeserializer(BigDecimal.class, new LenientDecimalDeserializer()));
    }

    /**
     * 나무 숫자 칸 — 숫자 토큰은 그대로, 문자열은 앞뒤 공백을 걷어 읽는다. 비었거나 숫자가 아니면 null.
     */
    static final class LenientDecimalDeserializer extends StdScalarDeserializer<BigDecimal> {

        LenientDecimalDeserializer() {
            super(BigDecimal.class);
        }

        @Override
        public BigDecimal deserialize(JsonParser p, DeserializationContext ctxt) {
            JsonToken t = p.currentToken();
            if (t == JsonToken.VALUE_NUMBER_INT || t == JsonToken.VALUE_NUMBER_FLOAT) {
                return p.getDecimalValue();
            }
            if (t == JsonToken.VALUE_STRING) {
                return parse(p.getString());
            }
            if (t == JsonToken.VALUE_NULL) {
                return null;
            }
            return (BigDecimal) ctxt.handleUnexpectedToken(BigDecimal.class, p);
        }

        static BigDecimal parse(String raw) {
            String s = raw == null ? "" : raw.trim();
            if (s.isEmpty()) {
                return null;
            }
            try {
                return new BigDecimal(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }
}
