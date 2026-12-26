package docvault.service.web;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.util.Objects;
import java.util.Optional;

/**
 * A field of a PATCH that can take a value away (docs/spec/03, section 1). The component of the
 * record is null when the field is not in the body, so nothing changes. A field with {@code null}
 * comes as {@link #nothing}.
 *
 * @param value empty when the stored value goes away
 */
// holds content
@JsonDeserialize(using = SentReader.class)
public record Sent<T>(Optional<T> value) {

    public Sent {
        Objects.requireNonNull(value);
    }

    public static <T> Sent<T> of(T value) {
        return new Sent<>(Optional.of(value));
    }

    public static <T> Sent<T> nothing() {
        return new Sent<>(Optional.empty());
    }

    @Override
    public String toString() {
        return "Sent[]";
    }
}
