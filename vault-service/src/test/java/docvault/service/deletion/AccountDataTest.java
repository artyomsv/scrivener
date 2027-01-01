package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.StoredRow;
import docvault.service.db.UserRows;
import docvault.service.deletion.TestAccounts.File;
import docvault.service.deletion.TestAccounts.Kind;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.ObjectName;
import docvault.service.storage.ObjectStoreException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** The steps OBJECTS and ROWS of a deleted account (docs/spec/02, section 14.2). */
@Covers({"FR-16", "NFR-55"})
class AccountDataTest {

    /** The user and the task go with the login. The log says what happened, without the user. */
    private static final Set<String> STAYS =
            Set.of("audit.access_log", "vault.app_user", "vault.deletion_task");

    private static final Kind STORED = new Kind("UPLOAD_FILE", "upload", "STORED", true, null);

    /** The most files of one part, and one more. */
    private static final String MANY =
            """
            INSERT INTO vault.stored_object
              (vault_id, id, object_name, owner_id, owner_type, kind, padded_bytes, state,
               stored_at)
            SELECT v.id, gen_random_uuid(), gen_random_uuid(), gen_random_uuid(), 'upload',
                   'UPLOAD_FILE', 256, 'STORED', now()
              FROM vault.vault v, generate_series(1, ?)
            """;

    private final TestAccounts accounts = new TestAccounts();
    private final String user = accounts.users.add();

    @AfterEach
    void close() {
        accounts.close();
    }

    /**
     * A new table is in the first comparison, because the catalog names it. So this test is red
     * until {@link docvault.service.db.UserRows} has a row for it and the step deletes this row.
     */
    @Test
    void noRowOfTheUserIsLeftInAnyTable() throws Exception {
        UserRows rows = UserRows.add(accounts.connections, user);
        try {
            assertEquals(UserRows.tables(), rows.tablesNow());
            TestPurge.passMinutes(rows.upload(), 120);
            accounts.start(user, "KEYS", "RUNNING");

            accounts.run(user);

            assertEquals(STAYS, rows.tablesNow());
            assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
            assertEquals(List.of(user), accounts.lostFeeds);
        } finally {
            rows.remove();
        }
    }

    @Test
    void anotherUserKeepsEachRowAndEachFile() throws Exception {
        String other = accounts.users.add();
        UserRows rows = UserRows.add(accounts.connections, other);
        try {
            TestPurge.passMinutes(rows.upload(), 120);
            File kept = accounts.addFile(other, STORED);
            byte[] bytes = accounts.store.files.get(kept.name()).clone();
            accounts.addFile(user, STORED);
            accounts.start(user, "KEYS", "RUNNING");
            List<StoredRow> before = AllRows.of(accounts.connections, other);

            accounts.run(user);

            assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
            assertEquals("", StoredRow.changes(before, AllRows.of(accounts.connections, other)));
            assertEquals(Set.of(kept.name()), accounts.store.files.keySet());
            assertArrayEquals(bytes, accounts.store.files.get(kept.name()));
            assertEquals(List.of(user), accounts.lostFeeds);
        } finally {
            rows.remove();
        }
    }

    /** Page pictures, files of the index and results of jobs have no upload. */
    @ParameterizedTest
    @EnumSource
    void eachKindOfFileGoes(ObjectKind kind) {
        accounts.addFile(user, new Kind(kind.name(), kind.ownerType(), "STORED", true, null));
        accounts.start(user, "KEYS", "RUNNING");

        accounts.run(user);

        assertDone();
    }

    /** For example an old copy after "lost or stolen", which would stay for 35 days (L74). */
    @Test
    void aCompleteFileThatWaitsForALaterDayGoesNow() {
        accounts.addFile(user, new Kind("UPLOAD_FILE", "upload", "DELETE_PENDING", true, 50_400));
        accounts.start(user, "KEYS", "RUNNING");

        accounts.run(user);

        assertDone();
    }

    /** S3 can still finish it, and then no row would name it. Here it does so after the run. */
    @ParameterizedTest
    @CsvSource({
        "WRITING, , KEYS",
        "DELETE_PENDING, 30, KEYS",
        "WRITING, , OBJECTS",
    })
    void aFileOnItsWayHoldsTheRows(String state, Integer minutes, String step) {
        File late =
                accounts.addFile(user, new Kind("UPLOAD_FILE", "upload", state, false, minutes));
        byte[] bytes = accounts.store.files.remove(late.name());
        accounts.addFile(user, STORED);
        accounts.start(user, step, "RUNNING");

        accounts.run(user);

        assertEquals(List.of(step + " RUNNING"), accounts.deletions.states(user));
        assertEquals(List.of(1, 1), accounts.vaultsAndFiles(user));
        assertEquals(Set.of(), accounts.store.files.keySet());
        assertEquals(List.of(), accounts.lostFeeds);

        accounts.store.files.put(late.name(), bytes);
        TestPurge.passMinutes(late.owner(), 120);
        accounts.run(user);
        assertDone();
    }

    /** The row of a file says that S3 can still have it. */
    @Test
    void eachFileHasItsRowUntilS3ConfirmedTheDeletion() {
        List<Integer> rowsLeft = new ArrayList<>();
        accounts.addFile(user, STORED);
        accounts.start(user, "KEYS", "RUNNING");
        accounts.store.afterDelete = _ -> rowsLeft.add(accounts.vaultsAndFiles(user).getLast());

        accounts.run(user);

        assertEquals(List.of(1), rowsLeft);
        assertDone();
    }

    @Test
    void aFaultOfOneFileKeepsItsRowAndTheVault() {
        File broken = accounts.addFile(user, STORED);
        accounts.addFile(user, STORED);
        accounts.start(user, "KEYS", "RUNNING");
        accounts.store.broken = Optional.of(broken.name());

        assertThrows(ObjectStoreException.class, () -> accounts.run(user));

        assertEquals(List.of("KEYS RUNNING"), accounts.deletions.states(user));
        assertEquals(List.of(1, 1), accounts.vaultsAndFiles(user));
        assertEquals(Set.of(broken.name()), accounts.store.files.keySet());

        accounts.store.broken = Optional.empty();
        accounts.run(user);
        assertDone();
    }

    /**
     * Before the step KEYS the user can still have the keys, and a cancelled task has no step. Only
     * the part after the steps of the session is asked here.
     */
    @ParameterizedTest
    @CsvSource({"NEW, PLANNED", "NEW, RUNNING", "LOCKED_OUT, RUNNING", "NEW, CANCELLED"})
    void nothingGoesBeforeTheKeys(String step, String state) {
        File file = accounts.addFile(user, STORED);
        accounts.start(user, step, state);
        List<StoredRow> before = AllRows.of(accounts.connections, user);

        accounts.data().delete(accounts.task(user));

        assertEquals("", StoredRow.changes(before, AllRows.of(accounts.connections, user)));
        assertEquals(Set.of(file.name()), accounts.store.files.keySet());
        assertEquals(Map.of(), accounts.deletions.list.entries);
    }

    @Test
    void moreFilesThanOnePartGo() {
        int files = VaultFiles.PART + 1;
        AtomicInteger deleted = new AtomicInteger();
        accounts.store.afterDelete = (ObjectName name) -> deleted.incrementAndGet();
        accounts.users.asUser(user, tx -> tx.update(MANY, row -> row.setInt(1, files)));
        accounts.start(user, "KEYS", "RUNNING");

        accounts.run(user);

        assertDone();
        assertEquals(files, deleted.get());
    }

    private void assertDone() {
        assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
        assertEquals(List.of(0, 0), accounts.vaultsAndFiles(user));
        assertEquals(Set.of(), accounts.store.files.keySet());
    }
}
