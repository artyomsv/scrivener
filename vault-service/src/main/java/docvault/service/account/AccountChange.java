package docvault.service.account;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import docvault.service.web.ErrorCode;
import docvault.service.web.FieldCode;
import docvault.service.web.Language;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.util.Optional;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of PATCH /api/account (docs/spec/03, section 9). A field that is not there changes
 * nothing.
 *
 * @param monthLimitMicros as JSON, because "null" sets the default again, and a missing field does
 *     not
 */
// holds content
public record AccountChange(
        @JsonDeserialize(using = NullIsEnglish.class) Language language,
        @Schema(implementation = Long.class, nullable = true) JsonNode monthLimitMicros) {

    private static final String LIMIT = "monthLimitMicros";

    /** Planted: null sets the first language again. A missing field still changes nothing. */
    static final class NullIsEnglish extends JsonDeserializer<Language> {
        @Override
        public Language deserialize(JsonParser parser, DeserializationContext context)
                throws IOException {
            return context.readValue(parser, Language.class);
        }

        @Override
        public Language getNullValue(DeserializationContext context) {
            return Language.EN;
        }

        @Override
        public Object getAbsentValue(DeserializationContext context) {
            return null;
        }
    }

    boolean hasLimit() {
        return monthLimitMicros != null;
    }

    /** Empty for the default. */
    Optional<Long> limitUpTo(long most) {
        if (monthLimitMicros.isNull()) {
            return Optional.empty();
        }
        if (!monthLimitMicros.isIntegralNumber()) {
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        }
        if (monthLimitMicros.bigIntegerValue().signum() < 0) {
            throw Refusal.ofField(LIMIT, FieldCode.TOO_SMALL);
        }
        if (!monthLimitMicros.canConvertToLong() || monthLimitMicros.longValue() > most) {
            throw Refusal.ofField(LIMIT, FieldCode.TOO_LARGE);
        }
        return Optional.of(monthLimitMicros.longValue());
    }

    @Override
    public String toString() {
        return "AccountChange";
    }
}
