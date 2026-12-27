package docvault.service.content;

import docvault.crypto.ContentPart;
import java.util.Optional;
import java.util.UUID;

/**
 * The form of one kind of locked record (part 02, section 10). One class per type knows its
 * versions. The version covers the suite, the padding and the JSON together, so both methods work
 * with what stands inside of the lock, with its padding.
 *
 * @param <T> the newest form
 */
public interface RecordFormat<T> {

    /** The table without the schema, as in the check data. */
    String recordType();

    /** The part in the data key and in the check data (part 02, rule K3). */
    default ContentPart part() {
        return ContentPart.CONTENT;
    }

    /**
     * True for a type of which each version is a row of its own that stays with its data key (part
     * 02, rule K4). All others lose the data key of the version before.
     */
    default boolean keepsVersions() {
        return false;
    }

    /**
     * The ID of the row above this record, as the content names it (part 02, section 10.1). It
     * stands inside of the lock, so nobody can move the record to another row. Empty when only the
     * vault is above it.
     */
    Optional<UUID> parentOf(T content);

    /** The version that {@link #write} makes. */
    int newest();

    /**
     * Reads any known version. Old forms go through the steps v1 -> v2 -> v3.
     *
     * @throws ContentRefusedException when the version is not known or the content is damaged
     */
    T read(int formatVersion, byte[] openedContent);

    byte[] write(T content);
}
