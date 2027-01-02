package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.StoredRow;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * T-OPS-21: which task comes from which entry of the delete list (docs/spec/02, section 14.3).
 * RestoredDeletionTest has the steps of an account.
 */
@Covers({"NFR-54", "NFR-55"})
class TargetsOfRestoreTest {

    private static final String TASKS =
            """
            SELECT concat_ws(' ', target_type, step, state, after_restore)
              FROM vault.deletion_task ORDER BY 1
            """;

    private RestoredService restored;
    private String user;
    private String other;

    @BeforeEach
    void restore() throws Exception {
        restored = new RestoredService("test_restore_targets");
        user = restored.test.users.add();
        other = restored.test.users.add();
    }

    @AfterEach
    void drop() throws Exception {
        restored.close();
    }

    /** A false entry can name a vault and the record of somebody else. */
    @Test
    void anEntryNeverReachesIntoAnotherVault() throws Exception {
        Rows ofOther = restored.test.upload(other, 1);
        restored.addEntry(user, ofOther);
        restored.plan.addRecord(DeletionTarget.UPLOAD, UUID.randomUUID(), ofOther.upload().value());
        List<StoredRow> before = AllRows.of(restored.connection, other);

        List<JsonObject> lines = planAndRun();

        assertTrue(lines.toString().contains("\"after_restore_planned\",\"count\":0"));
        assertEquals("", StoredRow.changes(before, AllRows.of(restored.connection, other)));
        assertTrue(restored.test.store.files.containsKey(ofOther.name()));
        assertEquals(List.of(), tasksOf(user));
    }

    @Test
    void aDeletionThatRunsInTheBackupGoesOn() throws Exception {
        UUID upload = restored.test.upload(user, 1).upload().value();
        restored.test.deleteNow(user, DeletionTarget.UPLOAD, upload);
        assertEquals("0 0 0 1 1", restored.test.counts(user));
        restored.plan.addRecord(DeletionTarget.UPLOAD, restored.vaultOf(user), upload);
        restored.runTheScript();
        restored.plan.confirm();

        LogLines.of(() -> assertTrue(restored.plan.settle()));
        assertEquals(List.of("UPLOAD ROWS RUNNING t"), tasksOf(user));
        LogLines.of(() -> assertFalse(restored.plan.isReady(), "its file is still there"));

        AfterRestore service = restored.plan.service();
        LogLines.of(() -> restored.round(service));
        assertTrue(service.isOver());
        assertEquals("0 0 0 0 0", restored.test.counts(user));
    }

    /**
     * The entry has the vault of a later set-up, or none, and the task gets the one that the user
     * has now. The script has taken back the plan of the backup. A plan that is there all the same
     * goes, because nobody may cancel this deletion.
     */
    @Test
    void anAccountIsFoundByItsUserAndNotByTheVaultOfTheEntry() throws Exception {
        String unknown = "TEST-" + UUID.randomUUID();
        restored.plan.addAccount(user, UUID.randomUUID());
        restored.plan.addAccount(user, null);
        restored.plan.addAccount(unknown, null);
        restored.runTheScript();
        restored.database.ask(
                """
                INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, state, finished_at)
                SELECT gen_random_uuid(), owner_sub, id, 'ACCOUNT', old,
                       CASE WHEN old = 'CANCELLED' THEN now() END
                  FROM vault.vault, unnest(ARRAY['PLANNED', 'CANCELLED']) AS old
                 WHERE owner_sub = '%s'
                """
                        .formatted(user));
        restored.plan.confirm();

        String log = LogLines.of(() -> assertTrue(restored.plan.settle())).toString();

        assertTrue(log.contains("after_restore_planned"), log);
        assertFalse(log.contains("TEST-"), "the log names a user");
        assertEquals(List.of("ACCOUNT NEW CANCELLED f", "ACCOUNT NEW RUNNING t"), tasksOf(user));
        assertEquals(
                restored.vaultOf(user).toString(),
                restored.database.ask(
                        "SELECT DISTINCT vault_id FROM vault.deletion_task WHERE sub = '%s'"
                                .formatted(user)));
        // The restored Keycloak can still have this login.
        assertEquals(List.of("ACCOUNT NEW RUNNING t"), tasksOf(unknown));
        assertEquals(List.of(), tasksOf(other));
    }

    @Test
    void anAccountThatIsBeingDeletedInTheBackupGoesOn() throws Exception {
        restored.database.ask(
                """
                INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, step, state)
                SELECT gen_random_uuid(), owner_sub, id, 'ACCOUNT', 'KEYS', 'RUNNING'
                  FROM vault.vault WHERE owner_sub = '%s'
                """
                        .formatted(user));
        restored.plan.addAccount(user, restored.vaultOf(user));
        restored.runTheScript();
        restored.plan.confirm();

        LogLines.of(() -> assertTrue(restored.plan.settle()));

        assertEquals(List.of("ACCOUNT KEYS RUNNING t"), tasksOf(user));
    }

    /** At ROWS nothing of the vault is left. Keycloak can be away for days. */
    @Test
    void anAccountMustReachTheStepRows() throws Exception {
        restored.plan.addAccount(user, null);
        restored.runTheScript();
        restored.plan.confirm();
        LogLines.of(() -> assertTrue(restored.plan.settle()));

        for (String step : List.of("NEW", "LOCKED_OUT", "KEYS", "OBJECTS")) {
            restored.database.ask("UPDATE vault.deletion_task SET step = '" + step + "'");
            LogLines.of(() -> assertFalse(restored.plan.isReady(), step));
        }
        for (String step : List.of("ROWS", "LOGIN")) {
            restored.database.ask("UPDATE vault.deletion_task SET step = '" + step + "'");
            assertTrue(restored.plan.isReady(), step);
        }
    }

    /** The old vault code works again. The service cannot change this yet, so it says so. */
    @Test
    void aReplacedUnlockMethodIsNotPassedOverInSilence() throws Exception {
        UUID method = UUID.randomUUID();
        restored.test.users.with(
                user,
                (tx, vault) ->
                        tx.update(
                                "INSERT INTO vault.unlock_method (id, vault_id, kind)"
                                        + " VALUES (?, ?, 'VAULT_CODE')",
                                statement -> {
                                    statement.setObject(1, method);
                                    statement.setObject(2, vault.id().value());
                                }));
        UUID vault = restored.vaultOf(user);
        restored.plan.addRecord(DeletionTarget.UNLOCK_METHOD, vault, method);
        restored.plan.addRecord(DeletionTarget.UNLOCK_METHOD, vault, UUID.randomUUID());

        List<JsonObject> lines = planAndRun();

        JsonObject line =
                lines.stream()
                        .filter(one -> one.getString("event").equals("after_restore_left_out"))
                        .findFirst()
                        .orElseThrow();
        assertEquals("UNLOCK_METHOD", line.getString("targetType"));
        assertEquals(1, line.getInteger("count"));
        assertEquals(List.of(), tasksOf(user));
    }

    /** A key change or an unlock has the vault. The record waits, and the service too. */
    @Test
    void aBusyVaultOnlyDelaysTheService() throws Exception {
        restored.addEntry(user, restored.test.upload(user, 1));
        restored.runTheScript();
        restored.plan.confirm();
        AfterRestore service = restored.plan.service();

        try (OneConnection work = restored.database.connect()) {
            work.asUser(
                    user,
                    tx -> {
                        tx.one(
                                "SELECT id FROM vault.vault FOR UPDATE",
                                Binder.NONE,
                                row -> row.getString(1));
                        // The round has transactions of its own, so it is another thread.
                        LogLines.of(() ->
                                CompletableFuture.runAsync(() -> restored.round(service)).join());
                        return true;
                    });
        }
        assertEquals("1 1 4 1 0", restored.test.counts(user));
        LogLines.of(() -> assertFalse(service.isOver()));

        LogLines.of(() -> restored.round(service));
        assertTrue(service.isOver());
        assertEquals("0 0 0 0 0", restored.test.counts(user));
    }

    private List<JsonObject> planAndRun() throws Exception {
        restored.runTheScript();
        restored.plan.confirm();
        AfterRestore service = restored.plan.service();
        List<JsonObject> lines = LogLines.of(() -> restored.round(service));
        assertTrue(service.isOver());
        return lines;
    }

    private List<String> tasksOf(String sub) {
        return restored.connection.asUser(
                sub, tx -> tx.list(TASKS, Binder.NONE, row -> row.getString(1)));
    }
}
