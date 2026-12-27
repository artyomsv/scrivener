package docvault.service.vault;

import java.util.Optional;

/**
 * What a look at a locked record gave.
 *
 * @param content empty when the record does not open
 * @param isOldKeyMissing true when only a key that is gone could open it. Nobody may write over
 *     such a record: the operator can perhaps still save it. False for a damaged one
 */
// holds content
public record OpenedRecord<T>(Optional<T> content, boolean isOldKeyMissing) {

    static <T> OpenedRecord<T> whole(T content) {
        return new OpenedRecord<>(Optional.of(content), false);
    }

    static <T> OpenedRecord<T> damaged() {
        return new OpenedRecord<>(Optional.empty(), false);
    }

    static <T> OpenedRecord<T> withoutKey() {
        return new OpenedRecord<>(Optional.empty(), true);
    }

    @Override
    public String toString() {
        return "OpenedRecord";
    }
}
