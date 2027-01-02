package docvault.service.deletion;

import docvault.service.log.ListHash;
import docvault.service.storage.DeleteList;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.DeleteListNames;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * The whole delete list of one moment (docs/spec/02, section 14.3). The hash and the entries come
 * from the same bytes, so what a person confirmed is what the service does.
 */
record StoredDeleteList(List<StoredEntry> entries, ListHash hash) {

    /** A year with its papers has more than the 1,000 names of one answer of S3. */
    static final int MOST_FILES = 20_000;

    /**
     * @throws DeleteListException when any file cannot be used. Then no entry counts
     * @throws ObjectStoreException when S3 gave no clear answer
     */
    static StoredDeleteList read(DeleteList list) {
        DeleteListNames names = list.names(MOST_FILES + 1);
        if (names.unknownNames() > 0) {
            throw new DeleteListException(DeleteListFault.KEY_UNKNOWN);
        }
        if (names.files().size() > MOST_FILES) {
            throw new DeleteListException(DeleteListFault.TOO_MANY_FILES);
        }
        MessageDigest hash = sha256();
        List<StoredEntry> entries = new ArrayList<>();
        for (DeleteListFile file : names.files()) {
            byte[] entry =
                    bytes(list, file)
                            .orElseThrow(
                                    () -> new DeleteListException(DeleteListFault.LIST_CHANGED));
            String head = file.day() + "/" + file.name() + " " + entry.length + "\n";
            hash.update(head.getBytes(StandardCharsets.UTF_8));
            hash.update(entry);
            entries.add(StoredEntry.parse(file.name(), entry));
        }
        return new StoredDeleteList(
                List.copyOf(entries), new ListHash(HexFormat.of().formatHex(hash.digest())));
    }

    /**
     * Empty when the file is gone since its name was read.
     *
     * @throws DeleteListException when it has more bytes than an entry can have
     */
    static Optional<byte[]> bytes(DeleteList list, DeleteListFile file) {
        try {
            return list.read(file.day(), file.name());
        } catch (ObjectStoreException e) {
            if (e.fault() == StoreFault.TOO_LARGE) {
                throw new DeleteListException(DeleteListFault.ENTRY_TOO_LARGE, file.name());
            }
            throw e;
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
