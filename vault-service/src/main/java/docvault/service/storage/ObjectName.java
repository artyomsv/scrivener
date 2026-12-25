package docvault.service.storage;

import java.util.Objects;
import java.util.UUID;

/**
 * The name of a file in S3. It is random and never the ID of a record (docs/spec/README.md, section
 * 6). So the name says nothing about the vault, the type or the size.
 */
public record ObjectName(UUID value) {

    public ObjectName {
        Objects.requireNonNull(value, "value");
    }

    public static ObjectName random() {
        return new ObjectName(UUID.randomUUID());
    }

    /** The lower-case text form. */
    @Override
    public String toString() {
        return value.toString();
    }
}
