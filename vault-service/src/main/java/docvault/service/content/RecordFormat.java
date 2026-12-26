package docvault.service.content;

import docvault.crypto.ContentPart;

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
