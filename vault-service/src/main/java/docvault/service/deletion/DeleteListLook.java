package docvault.service.deletion;

import docvault.service.storage.DeleteList;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reads the files of the delete list for one look of {@link DeleteListWatch}. Somebody who can
 * write a false entry can also write files that nobody can read. So such a file hides no other one,
 * and a number of them never ends the look. Only an S3 that is away does.
 */
final class DeleteListLook {

    /** After so many faults in a row, a question for the names shows if S3 is away. */
    static final int FAULTS_IN_A_ROW = 5;

    /**
     * @param entry the random name of the file
     */
    record Unread(UUID entry, Enum<?> fault) {}

    private final DeleteList list;
    private final Set<UUID> unread = new HashSet<>();
    private Optional<Unread> first = Optional.empty();
    private int faultsInARow;
    private boolean hasStoreFault;

    DeleteListLook(DeleteList list) {
        this.list = list;
    }

    /**
     * Empty when nobody can read the file, or when it is gone since its name was read.
     *
     * @throws ObjectStoreException when S3 does not give the names any more either
     */
    Optional<StoredEntry> read(DeleteListFile file) {
        try {
            Optional<byte[]> bytes = StoredDeleteList.bytes(list, file);
            faultsInARow = 0;
            return bytes.map(entry -> StoredEntry.parse(file.name(), entry));
        } catch (DeleteListException e) {
            faultsInARow = 0;
            keep(file, e.fault());
        } catch (ObjectStoreException e) {
            if (e.fault() == StoreFault.OTHER) {
                throw e;
            }
            hasStoreFault = true;
            keep(file, e.fault());
            faultsInARow++;
            if (faultsInARow % FAULTS_IN_A_ROW == 0 && e.fault() != StoreFault.UNREACHABLE) {
                throw e;
            }
        }
        return Optional.empty();
    }

    private void keep(DeleteListFile file, Enum<?> fault) {
        unread.add(file.name());
        if (first.isEmpty()) {
            first = Optional.of(new Unread(file.name(), fault));
        }
    }

    boolean isUnread(UUID entry) {
        return unread.contains(entry);
    }

    Optional<Unread> first() {
        return first;
    }

    /** It can be a short fault, so the next look comes soon. A bad entry stays bad. */
    boolean hasStoreFault() {
        return hasStoreFault;
    }
}
