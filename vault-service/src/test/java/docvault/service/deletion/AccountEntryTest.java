package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.StoredRow;
import docvault.service.db.Tx;
import docvault.service.deletion.TestAccounts.File;
import docvault.service.deletion.TestAccounts.Kind;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The entry of the account is in the delete list before a file or a row goes, and it stands for the
 * other deletions of the user (docs/spec/02, section 14.2).
 */
@Covers({"FR-16", "NFR-55"})
class AccountEntryTest {

    private static final Kind STORED = new Kind("UPLOAD_FILE", "upload", "STORED", true, null);

    private final TestAccounts accounts = new TestAccounts();
    private final String user = accounts.users.add();

    @AfterEach
    void close() {
        accounts.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"KEYS", "OBJECTS"})
    void withoutTheEntryNothingGoes(String step) {
        File file = accounts.addFile(user, STORED);
        accounts.start(user, step, "RUNNING");
        List<StoredRow> before = AllRows.of(accounts.connections, user);
        accounts.deletions.list.fault = Optional.of(StoreFault.UNREACHABLE);

        assertThrows(ObjectStoreException.class, () -> run(new AccountStepDao()));

        assertNothingWent(before, file);
        accounts.deletions.list.fault = Optional.empty();
        run(new AccountStepDao());
        assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
    }

    @Test
    void theEntryIsThereWhenTheFirstFileGoes() {
        accounts.addFile(user, STORED);
        accounts.start(user, "KEYS", "RUNNING");
        UUID task = accounts.task(user).id();
        List<Boolean> listed = new ArrayList<>();
        accounts.store.afterDelete =
                _ -> listed.add(accounts.deletions.list.entries.containsKey(task));

        run(new AccountStepDao());

        assertEquals(List.of(true), listed);
    }

    /**
     * Two workers have the task. This one asked before the keys were gone. The other one has
     * deleted them since, and its entry is still on the way.
     */
    @Test
    void aWorkerThatAskedTooEarlyDeletesNothing() {
        File file = accounts.addFile(user, STORED);
        accounts.start(user, "KEYS", "RUNNING");
        List<StoredRow> before = AllRows.of(accounts.connections, user);

        run(
                new AccountStepDao() {
                    @Override
                    public Optional<Instant> timeToList(Tx tx, UUID task) {
                        return Optional.empty();
                    }
                });

        assertNothingWent(before, file);
    }

    /** Else no task would know the file any more. */
    @Test
    void anotherDeletionStaysUntilItsFileIsGone() {
        Rows upload = accounts.deletions.upload(user, 1);
        accounts.deletions.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        accounts.store.broken = Optional.of(upload.name());
        DeletionTask other = accounts.deletions.tasks(user).getFirst();
        assertThrows(ObjectStoreException.class, () -> runOther(other));
        List<String> waiting = accounts.deletions.states(user);
        accounts.start(user, "KEYS", "RUNNING");

        assertThrows(ObjectStoreException.class, () -> run(new AccountStepDao()));

        assertEquals(List.of(waiting.getFirst(), "KEYS RUNNING"), accounts.deletions.states(user));
        assertEquals(Set.of(upload.name()), accounts.store.files.keySet());

        accounts.store.broken = Optional.empty();
        run(new AccountStepDao());
        assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
        assertEquals(Set.of(), accounts.store.files.keySet());
    }

    private void run(AccountStepDao dao) {
        accounts.steps(dao).run(accounts.task(user));
    }

    private void runOther(DeletionTask task) {
        TestDeletions all = accounts.deletions;
        all.steps(all.rows, all.files, all.store, all.list).run(task);
    }

    private void assertNothingWent(List<StoredRow> before, File file) {
        assertEquals("", StoredRow.changes(before, AllRows.of(accounts.connections, user)));
        assertEquals(Set.of(file.name()), accounts.store.files.keySet());
    }
}
