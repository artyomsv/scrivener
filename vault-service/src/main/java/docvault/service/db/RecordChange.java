package docvault.service.db;

import java.util.Objects;
import java.util.UUID;

/**
 * Says that a record is another one now. It never says what is in the record.
 *
 * @param version the new one. Null for a kind without a version
 */
public record RecordChange(ChangeKind kind, UUID id, Integer version) {

    public RecordChange {
        Objects.requireNonNull(id);
        if (kind.hasVersion() != (version != null)) {
            throw new IllegalArgumentException("a wrong version for a change of " + kind);
        }
    }
}
