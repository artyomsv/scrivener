package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.db.OneConnection;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.DeletionPickDao;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.document.DocumentId;
import docvault.service.document.RowDeletion;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.document.UploadId;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.RowDeletionDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.storage.DeleteList;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.MemoryList;
import docvault.service.storage.MemoryStore;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** Deletion tasks over the shared database, with made-up users and a storage in memory. */
final class TestDeletions implements AutoCloseable {

    private static final Duration HOUR = Duration.ofHours(1);

    private static final String STATES =
            "SELECT concat_ws(' ', step, state) FROM vault.deletion_task ORDER BY created_at";

    /** No role may change an ID, so a copy takes the place of the task. */
    private static final String LOW_ID =
            """
            WITH old AS (DELETE FROM vault.deletion_task
                         RETURNING sub, vault_id, target_type, target_id, step, state, created_at,
                                   due_at, finished_at)
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, step,
                                             state, created_at, due_at, finished_at)
            SELECT ('00000000' || substr(gen_random_uuid()::text, 9))::uuid, sub, vault_id,
                   target_type, target_id, step, state, created_at, due_at, finished_at
              FROM old
            """;

    /** For several threads. */
    private final OneConnection connections;

    final TestVaults users;
    final MemoryStore store = new MemoryStore();
    final MemoryList list = new MemoryList();
    final Deletions deletions = new Deletions(new DeletionTaskDao());
    final FileDeletion files = new FileDeletion(new FileDeletionDao());
    final RowDeletion rows = rows(() -> {});

    TestDeletions() {
        this(new OneConnection(4));
    }

    /** The close of this object also closes the connections. */
    TestDeletions(OneConnection connections) {
        this.connections = connections;
        this.users = new TestVaults(connections);
    }

    /** Works after the rows are deleted, before the end of the transaction. */
    RowDeletion rows(Runnable step) {
        return new RowDeletion(
                new Vaults(new VaultDao()),
                new RowDeletionDao(),
                new UploadDao(),
                new DocumentDao(),
                files,
                TestDataKeys.create(),
                HOUR) {
            @Override
            public void delete(Tx tx, VaultRef vault, UploadId upload) {
                super.delete(tx, vault, upload);
                step.run();
            }
        };
    }

    /** Without a login, as the threads of the service have it. */
    Sql worker() {
        return connections.of(() -> "");
    }

    DeletionRun run() {
        return run(rows, files, store, list);
    }

    DeletionRun run(RowDeletion rows, FileDeletion files, ObjectStore store, DeleteList list) {
        Sql sql = connections.of(() -> "");
        return new DeletionRun(
                sql, new DeletionPickDao(), steps(rows, files, store, list), () -> true);
    }

    DeletionSteps steps(RowDeletion rows, FileDeletion files, ObjectStore store, DeleteList list) {
        return new DeletionSteps(
                connections.of(() -> ""),
                new Vaults(new VaultDao()),
                new DeletionTaskDao(),
                rows,
                files,
                () -> store,
                () -> list);
    }

    /** A complete upload, also in the storage. */
    Rows upload(String user, int documents) {
        Rows upload = TestUploads.add(users, user, documents);
        store.files.put(upload.name(), new byte[1]);
        return upload;
    }

    void plan(String user, DeletionTarget target, UUID id) {
        plan(user, target, id, Duration.ZERO);
    }

    void plan(String user, DeletionTarget target, UUID id, Duration wait) {
        users.with(
                user,
                (tx, vault) -> {
                    deletions.plan(tx, vault, target, id, wait);
                    return id;
                });
    }

    /**
     * What a request of the person does: the rows go at once. The next round writes the entry in
     * the delete list and deletes the file.
     */
    void deleteNow(String user, DeletionTarget target, UUID id) {
        users.with(
                user,
                (tx, vault) -> {
                    if (target == DeletionTarget.UPLOAD) {
                        rows.delete(tx, vault, new UploadId(id));
                    } else {
                        rows.delete(tx, vault, new DocumentId(id))
                                .ifPresent(upload ->
                                        deletions.rowsGo(
                                                tx, vault, DeletionTarget.UPLOAD, upload.value()));
                    }
                    deletions.rowsGo(tx, vault, target, id);
                    return id;
                });
    }

    /** The round goes by the ID. So it visits the task of this user before the others. */
    void visitFirst(String user) {
        int tasks = users.asUser(user, tx -> tx.update(LOW_ID, statement -> {}));
        assertEquals(1, tasks);
    }

    boolean cancel(String user, DeletionTarget target, UUID id) {
        return users.holds(user, (tx, vault) -> deletions.cancel(tx, vault, target, id));
    }

    /** The open tasks of this user whose time has come, as the run gets them. */
    List<DeletionTask> tasks(String user) {
        return users.asWorker(tx -> new DeletionPickDao().due(tx, new UUID(0, 0), 100)).stream()
                .filter(row -> row.sub().equals(user))
                .map(DeletionTask::new)
                .toList();
    }

    /** Step and state of each task of this user, the oldest one first. */
    List<String> states(String user) {
        return users.asUser(user, tx -> tx.list(STATES, statement -> {}, row -> row.getString(1)));
    }

    String counts(String user) {
        return TestUploads.counts(users, user);
    }

    /** Closes the connections too. */
    @Override
    public void close() {
        users.close();
    }
}
