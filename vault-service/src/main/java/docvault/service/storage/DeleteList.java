package docvault.service.storage;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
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

    /**
     * The entry as S3 has it now. Empty when the file is not there.
     *
     * @throws ObjectStoreException when S3 gave no clear answer
     */
    Optional<byte[]> read(LocalDate day, UUID name);

    /**
     * The next files of the days before this one, the oldest ones first and not more than max. A
     * file whose name has another form is never in the answer. An empty list is the end.
     */
    List<DeleteListFile> before(LocalDate day, Optional<DeleteListFile> after, int max);

    /**
     * All files of the list, as S3 has them now. It asks until max names are there.
     *
     * @throws ObjectStoreException when S3 gave no clear answer
     */
    DeleteListNames names(int max);

    /**
     * Returns when S3 confirmed that no version is left. A file that is not there is no fault.
     *
     * @throws ObjectStoreException when S3 did not confirm it, or the bucket is not ours
     */
    void delete(DeleteListFile file);
}
