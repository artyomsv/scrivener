package docvault.stack;

import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * One locked or sealed value of a stolen copy, and the way to open it with a key.
 *
 * @param name table, row and column, for a message
 * @param method the kind of the unlock method, only for a sealed vault key
 */
record LockedRecord(Kind kind, String name, UUID vault, Optional<String> method, Opener opener) {

    enum Kind {
        VAULT_KEY,
        DATA_KEY,
        SESSION,
        CONTENT,
        /** In the file storage. */
        FILE;

        /** What comes out is a key again. */
        boolean isKey() {
            return this != CONTENT && this != FILE;
        }
    }

    @FunctionalInterface
    interface Opener {
        byte[] open(KeyBytes key) throws NotOpened, IOException;
    }

    /** The name without the number of the row, for example "vault.data_key.locked_key". */
    String column() {
        return name.replaceFirst(" \\d+ ", ".");
    }

    @Override
    public String toString() {
        return name;
    }
}
