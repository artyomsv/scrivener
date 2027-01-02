package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.StoredRow;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-OPS-21: when the service deletes by the delete list, and when it does not (docs/spec/02,
 * section 14.3). Each test has its own restored database.
 */
@Covers({"NFR-54", "NFR-55"})
class PlanOfRestoreTest {

    private RestoredService restored;
    private String user;
    private String other;
    private Rows gone;
    private Rows stays;
    private List<StoredRow> ofOther;

    /** The upload was deleted after the backup, and the backup brought it back. */
    @BeforeEach
    void restore() throws Exception {
        restored = new RestoredService("test_restore_list");
        user = restored.test.users.add();
        other = restored.test.users.add();
        gone = restored.test.upload(user, 2);
        stays = restored.test.upload(other, 2);
        ofOther = AllRows.of(restored.connection, other);
        restored.addEntry(user, gone);
    }

    @AfterEach
    void drop() throws Exception {
        restored.close();
    }

    /**
     * Also at night, when a false entry is in the list and nobody looks.
     *
     * @param isAway each question for the list would be a fault
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aNormalStartDeletesNothingAndDoesNotAskForTheList(boolean isAway) {
        restored.test.list.fault = isAway ? Optional.of(StoreFault.OTHER) : Optional.empty();
        List<StoredRow> before = AllRows.of(restored.connection, user);

        List<JsonObject> lines =
                LogLines.of(() -> {
                    assertTrue(restored.plan.isReady());
                    AfterRestore service = restored.plan.service();
                    restored.round(service);
                    assertTrue(service.mayDelete());
                });

        assertEquals("", StoredRow.changes(before, AllRows.of(restored.connection, user)));
        assertEquals(List.of(), lines);
        assertNothingElseWent();
    }

    /** A task that the backup brought would change the list that a person looks at. */
    @Test
    void withoutTheYesNothingIsDeletedAndNothingIsReady() throws Exception {
        Rows planned = restored.test.upload(user, 1);
        restored.test.plan(user, DeletionTarget.UPLOAD, planned.upload().value());
        restored.runTheScript();

        assertWaits("not_confirmed", restored.plan.service());

        assertEquals("marked -", restored.mark());
        assertEquals(List.of("NEW PLANNED"), restored.test.states(user));
    }

    @Test
    void anEntryAfterTheYesStopsAll() throws Exception {
        restored.runTheScript();
        restored.plan.confirm();
        restored.addEntry(other, stays);

        assertWaits("list_changed", restored.plan.service());

        assertEquals("marked confirmed", restored.mark());
        assertEquals(List.of(), restored.test.states(user));
    }

    @Test
    void afterTheYesTheRecordsGoBeforeTheServiceIsReady() throws Exception {
        UUID document = restored.test.upload(user, 2).documents().getFirst().value();
        restored.plan.addRecord(DeletionTarget.DOCUMENT, restored.vaultOf(user), document);
        restored.addEntry(user, gone);
        restored.runTheScript();
        restored.plan.confirm();
        AfterRestore service = restored.plan.service();

        List<JsonObject> lines =
                LogLines.of(() -> {
                    assertTrue(service.settle());
                    assertFalse(service.isOver(), "the records are still there");
                    assertFalse(restored.plan.isReady(), "a new start does not forget them");
                    assertEquals("2 4 12 2 0", restored.test.counts(user));
                    restored.round(service);
                    assertTrue(service.isOver());
                });

        assertEquals("- -", restored.mark());
        assertEquals("1 1 4 1 0", restored.test.counts(user));
        assertEquals(List.of("LISTED DONE", "LISTED DONE"), restored.test.states(user));
        assertEquals(
                List.of(
                        "after_restore_waits list_is_read",
                        "after_restore_planned 2",
                        "after_restore_waits deletions_open",
                        "after_restore_waits deletions_open",
                        "after_restore_ended"),
                lines.stream().map(PlanOfRestoreTest::text).toList());
        assertHasNoName(lines);
        assertNothingElseWent();
    }

    @Test
    void thePlanEndsTheMarkAndTheYes() throws Exception {
        restored.runTheScript();
        restored.plan.confirm();
        assertEquals("marked confirmed", restored.mark());

        LogLines.of(() -> restored.plan.settle());

        assertEquals("- -", restored.mark());
    }

    /** The mark is gone, so the list means nothing any more. */
    @Test
    void theNextStartIsANormalOne() throws Exception {
        finish();
        restored.addEntry(other, stays);

        List<JsonObject> lines =
                LogLines.of(() -> {
                    AfterRestore next = restored.plan.service();
                    restored.round(next);
                    assertTrue(next.isOver());
                });

        assertEquals(List.of(), lines);
        assertNothingElseWent();
    }

    @Test
    void aStopBeforeTheEndOfThePlanStartsAgain() throws Exception {
        Rows second = restored.test.upload(user, 1);
        restored.addEntry(user, second);
        restored.runTheScript();
        restored.plan.confirm();
        restored.database.ask(
                """
                CREATE FUNCTION public.test_stop() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                  IF (SELECT count(*) FROM vault.deletion_task) = 1 THEN
                    RAISE EXCEPTION 'TEST-stop';
                  END IF;
                  RETURN NEW;
                END $$;
                CREATE TRIGGER test_stop BEFORE INSERT ON vault.deletion_task
                  FOR EACH ROW EXECUTE FUNCTION public.test_stop();
                """);

        LogLines.of(
                () -> assertThrows(RuntimeException.class, () -> restored.plan.service().settle()));
        assertEquals("marked confirmed", restored.mark());
        assertEquals(List.of(), restored.test.states(user));

        restored.database.ask("DROP TRIGGER test_stop ON vault.deletion_task");
        finish();
        assertEquals("0 0 0 0 0", restored.test.counts(user));
        assertNothingElseWent();
    }

    /** The rows are gone, and then the process stops. The entry and the file are left. */
    @Test
    void aStopAfterTheRowsGoesOnAndIsNotReadyBefore() throws Exception {
        restored.runTheScript();
        restored.plan.confirm();
        LogLines.of(() -> assertTrue(restored.plan.settle()));
        restored.connection.afterNextCommit(() -> {
            throw new IllegalStateException("TEST-stop");
        });
        LogLines.of(() -> restored.round(restored.plan.service()));
        assertEquals("0 0 0 1 1", restored.test.counts(user));

        LogLines.of(() -> assertFalse(restored.plan.isReady()));

        AfterRestore next = restored.plan.service();
        LogLines.of(() -> restored.round(next));
        assertTrue(next.isOver());
        assertEquals("0 0 0 0 0", restored.test.counts(user));
        assertEquals(Set.of(stays.name()), restored.test.store.files.keySet());
    }

    @Test
    void withoutS3TheServiceWaitsAndThenGoesOn() throws Exception {
        restored.runTheScript();
        restored.plan.confirm();
        AfterRestore service = restored.plan.service();
        restored.test.list.fault = Optional.of(StoreFault.UNREACHABLE);

        List<JsonObject> lines =
                LogLines.of(() -> {
                    assertFalse(service.settle());
                    assertFalse(service.settle(), "the same reason has one line");
                    assertFalse(service.isOver());
                });

        assertEquals(
                List.of("after_restore_waits list_is_read", "after_restore_waits unreachable"),
                lines.stream().map(PlanOfRestoreTest::text).toList());
        assertEquals("marked confirmed", restored.mark());
        assertEquals("1 2 6 1 0", restored.test.counts(user));

        restored.test.list.fault = Optional.empty();
        LogLines.of(() -> restored.round(service));
        assertTrue(service.isOver());
        assertEquals("0 0 0 0 0", restored.test.counts(user));
    }

    /** What the script, the person and the service do, until the service is ready. */
    private void finish() throws Exception {
        restored.runTheScript();
        restored.plan.confirm();
        AfterRestore service = restored.plan.service();
        LogLines.of(() -> restored.round(service));
        assertTrue(service.isOver());
    }

    /** One line, no deletion and no answer "ready". */
    private void assertWaits(String code, AfterRestore service) {
        List<StoredRow> before = AllRows.of(restored.connection, user);
        int entries = restored.test.list.files.size();

        List<JsonObject> lines =
                LogLines.of(() -> {
                    restored.round(service);
                    restored.round(service);
                    assertFalse(service.isOver());
                    assertFalse(service.mayDelete());
                });

        assertEquals(
                "after_restore_waits " + code, text(lines.getLast()), "the last line has the code");
        assertEquals("", StoredRow.changes(before, AllRows.of(restored.connection, user)));
        assertEquals(entries, restored.test.list.files.size());
        assertHasNoName(lines);
        assertNothingElseWent();
    }

    private void assertNothingElseWent() {
        assertEquals("", StoredRow.changes(ofOther, AllRows.of(restored.connection, other)));
        assertTrue(restored.test.store.files.containsKey(stays.name()));
    }

    private void assertHasNoName(List<JsonObject> lines) {
        String text = lines.toString();
        for (String name :
                List.of(
                        user,
                        restored.vaultOf(user).toString(),
                        gone.upload().value().toString())) {
            assertFalse(text.contains(name), "the log names a user, a vault or a record");
        }
    }

    static String text(JsonObject line) {
        String code = line.getString("failureCode");
        Integer count = line.getInteger("count");
        return line.getString("event")
                + (code == null ? "" : " " + code)
                + (count == null ? "" : " " + count);
    }
}
