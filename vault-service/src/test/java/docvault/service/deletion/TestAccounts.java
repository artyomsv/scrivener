package docvault.service.deletion;

import docvault.service.db.Binder;
import docvault.service.db.ChangeSink;
import docvault.service.db.OneConnection;
import docvault.service.db.RecordChange;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.storage.DeleteList;
import docvault.service.storage.MemoryStore;
import docvault.service.storage.ObjectName;
import docvault.service.storage.ObjectStore;
import docvault.service.vault.TestVaultClosing;
import docvault.service.vault.VaultClosing;
import docvault.service.vault.VaultId;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultDao;
import docvault.service.web.dao.IdempotencyDao;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@link AccountData} over the shared database, with made-up users and a storage in memory. */
final class TestAccounts implements AutoCloseable {

    /** A file and the record that has it. */
    record File(ObjectName name, UUID owner) {}

    /**
     * @param isComplete S3 had all of it once
     * @param minutes until it can go, or null when nobody has marked it
     */
    record Kind(String kind, String owner, String state, boolean isComplete, Integer minutes) {}

    private static final String TASK =
            """
            INSERT INTO vault.deletion_task
              (id, sub, vault_id, target_type, step, state, finished_at)
            SELECT gen_random_uuid(), owner_sub, id, 'ACCOUNT', ?, ?,
                   CASE WHEN ? = 'CANCELLED' THEN now() END
              FROM vault.vault
            """;

    private static final String MINE =
            """
            SELECT id, sub, vault_id, step FROM vault.deletion_task WHERE target_type = 'ACCOUNT'
            """;

    private static final String FILE =
            """
            INSERT INTO vault.stored_object
              (vault_id, id, object_name, owner_id, kind, owner_type, padded_bytes, state,
               stored_at, delete_after)
            SELECT id, gen_random_uuid(), ?, ?, ?, ?, 256, ?, CASE WHEN ? THEN now() END,
                   now() + make_interval(mins => ?)
              FROM vault.vault
            """;

    final OneConnection connections;
    final TestDeletions deletions;
    final TestVaults users;
    final MemoryStore store;

    /** Each user whose change feed went. */
    final List<String> lostFeeds = new ArrayList<>();

    final ChangeSink feeds =
            new ChangeSink() {
                @Override
                public void add(String sub, List<RecordChange> changes) {
                    // The tests of the feed have it.
                }

                @Override
                public void lose(String sub) {
                    lostFeeds.add(sub);
                }
            };

    TestAccounts() {
        this(new OneConnection(4));
    }

    private TestAccounts(OneConnection connections) {
        this(connections, new TestDeletions(connections));
    }

    /** With the users and the storage of another test. */
    TestAccounts(OneConnection connections, TestDeletions deletions) {
        this.connections = connections;
        this.deletions = deletions;
        this.users = deletions.users;
        this.store = deletions.store;
    }

    /** The account of this user stands at this step. */
    void start(String user, String step, String state) {
        users.asUser(
                user,
                tx ->
                        tx.update(
                                TASK,
                                statement -> {
                                    statement.setString(1, step);
                                    statement.setString(2, state);
                                    statement.setString(3, state);
                                }));
    }

    File addFile(String user, Kind kind) {
        File file = new File(ObjectName.random(), UUID.randomUUID());
        users.asUser(
                user,
                tx ->
                        tx.update(
                                FILE,
                                statement -> {
                                    statement.setObject(1, file.name().value());
                                    statement.setObject(2, file.owner());
                                    statement.setString(3, kind.kind());
                                    statement.setString(4, kind.owner());
                                    statement.setString(5, kind.state());
                                    statement.setBoolean(6, kind.isComplete());
                                    statement.setObject(7, kind.minutes(), Types.INTEGER);
                                }));
        store.files.put(file.name(), new byte[1]);
        return file;
    }

    void run(String user) {
        steps(new AccountStepDao()).run(task(user));
    }

    /** The steps from KEYS to ROWS. Those before it need the session, and this one has none. */
    AccountSteps steps(AccountStepDao dao) {
        return steps(dao, TestVaultClosing.create(), store, deletions.list);
    }

    AccountSteps steps(
            AccountStepDao dao, VaultClosing closing, ObjectStore files, DeleteList list) {
        return steps(dao, closing, files, list, TestAccountEnd.none());
    }

    /** With the steps after ROWS too. */
    AccountSteps steps(AccountStepDao dao, AccountEnd end) {
        return steps(dao, TestVaultClosing.create(), store, deletions.list, end);
    }

    private AccountSteps steps(
            AccountStepDao dao,
            VaultClosing closing,
            ObjectStore files,
            DeleteList list,
            AccountEnd end) {
        return new AccountSteps(
                connections.of(() -> ""),
                free(closing),
                closing,
                null,
                dao,
                () -> list,
                data(files, closing),
                end);
    }

    private FreeVault free(VaultClosing closing) {
        return new FreeVault(
                connections.of(() -> ""),
                new Vaults(new VaultDao()),
                closing,
                new DeletionTaskDao());
    }

    /** Only the steps OBJECTS and ROWS, without the entry before them. */
    AccountData data() {
        return data(store, TestVaultClosing.create());
    }

    private AccountData data(ObjectStore files, VaultClosing closing) {
        return new AccountData(
                connections.of(() -> ""),
                free(closing),
                new Vaults(new VaultDao()),
                closing,
                deletions.files,
                new AccountStepDao(),
                () -> files,
                new IdempotencyDao()::deleteMine,
                feeds,
                Duration.ofHours(1));
    }

    /** As a worker has read it. */
    DeletionTask task(String user) {
        return users.asUser(
                user, tx -> tx.one(MINE, Binder.NONE, TestAccounts::read).orElseThrow());
    }

    private static DeletionTask read(ResultSet row) throws SQLException {
        return new DeletionTask(
                new TaskRow(
                        row.getObject("id", UUID.class),
                        row.getString("sub"),
                        Optional.of(new VaultId(row.getObject("vault_id", UUID.class))),
                        DeletionTarget.ACCOUNT,
                        null,
                        DeletionStep.valueOf(row.getString("step"))));
    }

    /** How many vaults and rows of files this user has. */
    List<Integer> vaultsAndFiles(String user) {
        return users.asUser(
                user,
                tx ->
                        tx.list(
                                "SELECT count(*) FROM vault.vault UNION ALL"
                                        + " SELECT count(*) FROM vault.stored_object",
                                Binder.NONE,
                                row -> row.getInt(1)));
    }

    /** Closes the connections too. */
    @Override
    public void close() {
        deletions.close();
    }
}
