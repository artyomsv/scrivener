package docvault.service.storage;

import java.time.LocalDate;
import java.util.UUID;

/**
 * The delete list in the bucket "control" (docs/spec/02, section 14.3). It is not in the normal
 * backup, so after a restore it says what must go again.
 */
public interface DeleteList {

    /**
     * Writes one small file. The same day and name again replace it.
     *
     * @throws ObjectStoreException when S3 did not confirm the file, or the bucket is not ours
     */
    void add(LocalDate day, UUID name, byte[] entry);
}
