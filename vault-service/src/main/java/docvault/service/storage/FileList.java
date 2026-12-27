package docvault.service.storage;

import java.time.Instant;
import java.util.List;
import java.util.function.Predicate;

/**
 * All files of the bucket "vault", also those that no row names. Each fault is an {@link
 * ObjectStoreException}. Nothing is listed while the bucket is not known as ours: in a wrong one,
 * each file would look like one without a row.
 */
interface FileList {

    /** When somebody wrote the marker of this bucket the last time, by the clock of S3. */
    Instant markedAt();

    /**
     * Gives page after page until the reader says false. A list that breaks is a fault, and never
     * looks like the end.
     *
     * @param size the most files of one page
     */
    void visit(int size, Predicate<List<ListedFile>> page);

    /** False when the file went after its page was read. */
    boolean isThere(ObjectName name);
}
