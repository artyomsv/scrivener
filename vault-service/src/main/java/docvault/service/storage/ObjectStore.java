package docvault.service.storage;

import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The locked files in S3 (docs/spec/05, section 4). Each fault is an {@link ObjectStoreException}
 * with a fixed name. No call is repeated here. A write or a deletion sends nothing while the bucket
 * is not known as ours (docs/spec/02, section 12.4).
 */
public interface ObjectStore {

    /** Has the fault that each write has now. It asks nobody, so a caller can do it early. */
    void requireOpen();

    /**
     * The time limit of one whole {@link #put}. The browser sends the bytes at the same time, so a
     * slow line counts too. L18 is at least two times longer (docs/spec/09, section 13). So nobody
     * deletes an object that is still written.
     */
    Duration LONGEST_WRITE = Duration.ofMinutes(30);

    /**
     * Writes one new file. The stream is read once and stays open. When it breaks, or is shorter or
     * longer than the length, no file is made and the fault is {@link StoreFault#SOURCE_BROKEN}.
     * When the storage takes no part for L83, the fault is {@link StoreFault#UNREACHABLE}. The wait
     * for the stream does not count.
     */
    void put(ObjectName name, long length, InputStream locked);

    /**
     * Opens a file. One with more than maxBytes is refused before the first byte. The caller closes
     * the stream; an early close does not load the rest. A fault while reading is an {@link
     * ObjectStoreException} too and no IOException, so nobody takes it for a damaged file.
     */
    InputStream open(ObjectName name, long maxBytes);

    /** Returns when S3 confirmed that no version is left. A file that is not there is no fault. */
    void deleteAllVersions(ObjectName name);

    /** The next names in the order of their text, not more than max. An empty list is the end. */
    List<ObjectName> list(Optional<ObjectName> after, int max);
}
