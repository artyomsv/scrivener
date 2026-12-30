package docvault.service.storage.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.storage.ObjectName;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Compares the list of the bucket with vault.stored_object, for the worker role (docs/spec/02,
 * section 12.3). It changes nothing.
 */
@Singleton
public class FileCheckDao {

    /**
     * The only table with names of files. A version that keeps names in another table must change
     * this question first, in a release of its own. Else a file of that table looks like garbage.
     */
    private static final String KNOWN =
            "SELECT object_name FROM vault.stored_object WHERE object_name = ANY (?)";

    private static final String NOW = "SELECT now()";

    private static final String HAS_STORED =
            "SELECT EXISTS (SELECT 1 FROM vault.stored_object WHERE state = 'STORED')";

    /** Those of these names that a row has, in any state and in any vault. */
    public Set<ObjectName> known(Tx tx, List<ObjectName> names) {
        UUID[] values = names.stream().map(ObjectName::value).toArray(UUID[]::new);
        return Set.copyOf(
                tx.list(
                        KNOWN,
                        statement ->
                                statement.setArray(
                                        1, statement.getConnection().createArrayOf("uuid", values)),
                        row -> new ObjectName(row.getObject(1, UUID.class))));
    }

    /** True when any vault has a complete file. */
    public boolean hasStored(Tx tx) {
        return tx.one(HAS_STORED, Binder.NONE, row -> row.getBoolean(1)).orElseThrow();
    }

    /** The clock of the database. */
    public Instant now(Tx tx) {
        return tx.one(NOW, Binder.NONE, row -> row.getObject(1, OffsetDateTime.class).toInstant())
                .orElseThrow();
    }
}
