package docvault.service.content;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Optional;

/** JSON in its padding frame, the inside of each locked record (part 02, sections 9 and 11). */
public final class PaddedJson {

    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .addModules(new Jdk8Module(), new JavaTimeModule())
                    .addMixIn(Money.class, MoneyForm.class)
                    .addMixIn(Operand.class, OperandForm.class)
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .defaultPropertyInclusion(
                            JsonInclude.Value.construct(
                                    JsonInclude.Include.NON_ABSENT, JsonInclude.Include.ALWAYS))
                    .build();

    /** An amount is a decimal text and never a number (README, section 6). */
    interface MoneyForm {

        @JsonSerialize(using = DecimalText.class)
        BigDecimal amount();
    }

    /** A plain number of a calculation has the same form as an amount. */
    interface OperandForm {

        @JsonSerialize(contentUsing = DecimalText.class)
        Optional<BigDecimal> number();
    }

    /** Never with an exponent. So the strict reader refuses a text with one. */
    static final class DecimalText extends JsonSerializer<BigDecimal> {

        @Override
        public void serialize(BigDecimal value, JsonGenerator json, SerializerProvider provider)
                throws IOException {
            json.writeString(value.toPlainString());
        }
    }

    private PaddedJson() {}

    public static byte[] write(Object content) {
        try {
            return PaddingFrame.wrap(JSON.writeValueAsBytes(content));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("This kind of record has no JSON form");
        }
    }

    /**
     * Reads one version of one type. The reader is strict: what it read must give the same JSON
     * again. So a missing number, a null or a text in the place of a number is refused too, which
     * Jackson alone would repair in silence.
     */
    public static <T> T read(byte[] openedContent, Class<T> form) {
        try {
            byte[] json = PaddingFrame.unwrap(openedContent);
            T content = JSON.readValue(json, form);
            JsonNode again = JSON.readTree(JSON.writeValueAsBytes(content));
            if (content != null && again.equals(JSON.readTree(json))) {
                return content;
            }
        } catch (NotOpened | IOException e) {
            throw damaged();
        }
        throw damaged();
    }

    private static ContentRefusedException damaged() {
        return new ContentRefusedException(ContentRefusedException.Reason.DAMAGED);
    }
}
