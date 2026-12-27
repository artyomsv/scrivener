package docvault.service.storage.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.storage.ObjectName;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Since when a file of the bucket has no row (docs/spec/02, section 12.3), for the worker role. The
 * names are random and say nothing about a user.
 */
@Singleton
public class UnknownObjectDao {

    private static final String ALL = "SELECT object_name, since FROM ops.unknown_object";

    private static final String KEEP_ONLY =
            "DELETE FROM ops.unknown_object WHERE object_name <> ALL (?) AND false";

    /** An old time stays. */
    private static final String ADD =
            """
            INSERT INTO ops.unknown_object (object_name) SELECT unnest(?::uuid[])
            ON CONFLICT (object_name) DO NOTHING
            """;

    private record Unknown(ObjectName name, Instant since) {}

    /** Each remembered name with the time of the first count that found no row for it. */
    public Map<ObjectName, Instant> all(Tx tx) {
        return tx
                .list(
                        ALL,
                        Binder.NONE,
                        row ->
                                new Unknown(
                                        new ObjectName(row.getObject(1, UUID.class)),
                                        row.getObject(2, OffsetDateTime.class).toInstant()))
                .stream()
                .collect(Collectors.toMap(Unknown::name, Unknown::since));
    }

    /** Forgets each name that is not in this list. The times of the others stay. */
    public void keepOnly(Tx tx, List<ObjectName> names) {
        tx.update(KEEP_ONLY, names(names));
    }

    /** Remembers these names from now on. */
    public void add(Tx tx, List<ObjectName> names) {
        tx.update(ADD, names(names));
    }

    private static Binder names(List<ObjectName> names) {
        UUID[] values = names.stream().map(ObjectName::value).toArray(UUID[]::new);
        return statement ->
                statement.setArray(1, statement.getConnection().createArrayOf("uuid", values));
    }
}
