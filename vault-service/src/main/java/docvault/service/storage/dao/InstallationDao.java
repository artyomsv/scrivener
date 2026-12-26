package docvault.service.storage.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.storage.Installation;
import jakarta.inject.Singleton;
import java.util.UUID;

/** The table ops.installation, for the worker role (docs/spec/02, section 12.4). */
@Singleton
public class InstallationDao {

    private static final String READ = "SELECT id, marked_at IS NOT NULL FROM ops.installation";

    private static final String HAS_FILES = "SELECT EXISTS (SELECT 1 FROM vault.stored_object)";

    private static final String SET_MARKED =
            "UPDATE ops.installation SET marked_at = now() WHERE marked_at IS NULL";

    /** The migration made the one row, so a missing one is a fault. */
    public Installation read(Tx tx) {
        return tx.one(
                        READ,
                        Binder.NONE,
                        row -> new Installation(row.getObject(1, UUID.class), row.getBoolean(2)))
                .orElseThrow();
    }

    /** True when any vault has a file, also one that waits for its deletion. */
    public boolean hasFiles(Tx tx) {
        return tx.one(HAS_FILES, Binder.NONE, row -> row.getBoolean(1)).orElseThrow();
    }

    /** The first time stays. */
    public void setMarked(Tx tx) {
        tx.update(SET_MARKED, Binder.NONE);
    }
}
