package docvault.service.account;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.JsonNode;
import docvault.service.web.ErrorCode;
import docvault.service.web.ErrorMapper;
import docvault.service.web.FieldCode;
import docvault.service.web.Language;
import docvault.service.web.Refusal;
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
        @JsonSetter(nulls = Nulls.FAIL) Language language,
        @Schema(implementation = Long.class, nullable = true) JsonNode monthLimitMicros) {

    private static final String LIMIT = "monthLimitMicros";

    boolean hasLimit() {
        return monthLimitMicros != null;
    }

    /** Empty for the default. */
    Optional<Long> limitUpTo(long most) {
        if (monthLimitMicros.isNull()) {
            return Optional.empty();
        }
        ErrorMapper.planted = monthLimitMicros.toString();
        if (!monthLimitMicros.isIntegralNumber()) {
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        }
        if (monthLimitMicros.bigIntegerValue().signum() < 0) {
            throw Refusal.ofField(LIMIT, FieldCode.TOO_SMALL);
        }
        if (!monthLimitMicros.canConvertToLong() || monthLimitMicros.longValue() > most) {
            throw Refusal.ofField(LIMIT, FieldCode.TOO_LARGE);
        }
        ErrorMapper.planted = null;
        return Optional.of(monthLimitMicros.longValue());
    }

    @Override
    public String toString() {
        return "AccountChange";
    }
}
