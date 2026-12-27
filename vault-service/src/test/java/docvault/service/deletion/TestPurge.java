package docvault.service.deletion;

import docvault.service.db.OneConnection;
import docvault.service.db.Sql;
import docvault.service.db.TestDatabase.Role;
import docvault.service.db.TestSql;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.DeleteList;
import docvault.service.storage.MemoryList;
import docvault.service.storage.MemoryStore;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.OldFiles;
import docvault.service.storage.dao.ObjectPurgeDao;
import docvault.service.vault.dao.TestVaults;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** {@link ObjectPurge} over the shared database, with made-up users and a storage in memory. */
final class TestPurge implements AutoCloseable {

    /** The limits of the product. */
    static final ObjectPurge.Ages AGES =
            new ObjectPurge.Ages(Duration.ofHours(1), Duration.ofDays(40));

    private static final String MARK =
            """
            UPDATE vault.stored_object
               SET state = 'DELETE_PENDING', delete_after = now() + make_interval(mins => ?)
             WHERE id = ?
            """;

    private static final String STATE = "SELECT state FROM vault.stored_object WHERE id = ?";

    private final OneConnection connections = new OneConnection(4);
    private final TestDeletions deletions = new TestDeletions(connections);

    final TestVaults users = deletions.users;
    final MemoryStore store = deletions.store;
    final MemoryList list = deletions.list;

    /** A file that another test left would change the numbers. */
    TestPurge() {
        purge(new MemoryStore(), new MemoryList(), () -> true).round();
    }

    Sql sql() {
        return connections.of(() -> "");
    }

    ObjectPurge purge() {
        return purge(store, list, () -> true);
    }

    ObjectPurge purge(ObjectStore files, DeleteList entries, BooleanSupplier mayWork) {
        return purge(sql(), files, entries, mayWork);
    }

    static ObjectPurge purge(
            Sql sql, ObjectStore files, DeleteList entries, BooleanSupplier mayWork) {
        return new ObjectPurge(
                sql,
                new OldFiles(new ObjectPurgeDao()),
                () -> files,
                () -> entries,
                AGES,
                lock -> true,
                mayWork);
    }

    /** A write that began so many minutes ago. Its file is in the storage, but not its end. */
    Rows unfinished(String user, int minutes) {
        Rows upload = TestUploads.addUnfinished(users, user, minutes);
        store.files.put(upload.name(), new byte[1]);
        return upload;
    }

    /** A complete file. */
    Rows stored(String user) {
        return deletions.upload(user, 1);
    }

    /** A write that failed. The purge may take its file in so many minutes. */
    Rows failed(String user, int minutes) {
        return mark(user, unfinished(user, 0), minutes);
    }

    /** A file that somebody marked, and whose time comes in so many minutes. */
    Rows marked(String user, int minutes) {
        return mark(user, stored(user), minutes);
    }

    private Rows mark(String user, Rows upload, int minutes) {
        users.asUser(
                user,
                tx ->
                        tx.update(
                                MARK,
                                statement -> {
                                    statement.setInt(1, minutes);
                                    statement.setObject(2, upload.file());
                                }));
        return upload;
    }

    /** The state of the row, or an empty list when it is gone. */
    List<String> state(String user, Rows upload) {
        return users.asUser(
                user,
                tx ->
                        tx.list(
                                STATE,
                                statement -> statement.setObject(1, upload.file()),
                                row -> row.getString(1)));
    }

    boolean isInStorage(Rows upload) {
        return store.files.containsKey(upload.name());
    }

    /**
     * Moves the clock for one record: all times of its files are so much longer ago. The owner role
     * is under the policies too, so they are off inside of this transaction.
     */
    static void passMinutes(UUID owner, int minutes) {
        try {
            TestSql.run(
                    Role.MIGRATE,
                    """
                    BEGIN;
                    ALTER TABLE vault.stored_object NO FORCE ROW LEVEL SECURITY;
                    UPDATE vault.stored_object
                       SET created_at = created_at - make_interval(mins => %1$d),
                           delete_after = delete_after - make_interval(mins => %1$d)
                     WHERE owner_id = '%2$s';
                    ALTER TABLE vault.stored_object FORCE ROW LEVEL SECURITY;
                    COMMIT
                    """
                            .formatted(minutes, owner));
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        deletions.close();
    }
}
