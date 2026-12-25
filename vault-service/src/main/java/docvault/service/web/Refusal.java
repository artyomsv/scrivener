package docvault.service.web;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Our code refuses a request. It holds only codes and names of our fields, so no text of a user can
 * come into an answer or into the log. ErrorMapper makes the answer.
 */
public final class Refusal extends RuntimeException {

    private static final long serialVersionUID = 1;

    private final ErrorCode code;
    private final Duration retryAfter;
    private final transient List<FieldFault> fields;

    public Refusal(ErrorCode code) {
        this(code, null, List.of());
    }

    /** With the time until a new try can work. Only a code with "Retry-After" takes one. */
    public Refusal(ErrorCode code, Duration retryAfter) {
        this(code, retryAfter, List.of());
        if (code.usualWait().isEmpty()) {
            throw new IllegalArgumentException(code + " has no Retry-After");
        }
    }

    private Refusal(ErrorCode code, Duration retryAfter, List<FieldFault> fields) {
        super(code.toString());
        this.code = code;
        // The header has whole seconds. A part of a second must not become 0.
        this.retryAfter =
                retryAfter == null
                        ? null
                        : retryAfter.plusNanos(999_999_999).truncatedTo(ChronoUnit.SECONDS);
        this.fields = List.copyOf(fields);
    }

    /** invalid_field for one field. */
    public static Refusal ofField(String name, FieldCode fault) {
        return ofFields(List.of(new FieldFault(name, fault)));
    }

    /** invalid_field for all fields that are wrong. */
    public static Refusal ofFields(List<FieldFault> fields) {
        if (fields.isEmpty()) {
            throw new IllegalArgumentException("No field is wrong");
        }
        return new Refusal(ErrorCode.INVALID_FIELD, null, fields);
    }

    public ErrorCode code() {
        return code;
    }

    /** Only with invalid_field. */
    public List<FieldFault> fields() {
        return fields;
    }

    public Optional<Duration> retryAfter() {
        return retryAfter == null ? code.usualWait() : Optional.of(retryAfter);
    }
}
