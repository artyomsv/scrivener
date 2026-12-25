package docvault.service.content;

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
