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
     * @throws ObjectStoreException when S3 did not confirm the file
     */
    void add(LocalDate day, UUID name, byte[] entry);

    /**
     * Asks for one name. A good answer shows that the address, the key and the bucket are right.
     *
     * @throws ObjectStoreException when the list cannot be used
     */
    void check();
}
