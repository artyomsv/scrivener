package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.deletion.DeletionStep;
import docvault.service.deletion.DeletionTarget;
import java.io.IOException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EnumSource.Mode;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.Container.ExecResult;

/**
 * T-OPS-19: after a restore, each planned deletion of an account is taken back, and nothing else
 * (docs/spec/09, section 21). The person can have cancelled it after the backup.
 */
@Covers("NFR-54")
class AfterRestoreAccountTest {

    private static final String TAKEN_BACK =
            "after-restore.sql: planned account deletions taken back: ";

    private static final String EMPTY =
            "TRUNCATE vault.app_user, vault.deletion_task, audit.access_log CASCADE";

    /** "t" says that a time is still the old one, "f" that it is new. An open task has no end. */
    private static final String USERS =
            """
            SELECT string_agg(concat_ws(' ', u.sub, u.state, u.updated_at = 'epoch', t.target_type,
                                        t.step, t.state, t.finished_at = 'epoch',
                                        (SELECT string_agg(l.action, ' ') FROM audit.access_log l
                                          WHERE l.log_user_id = u.log_user_id)),
                              ', ' ORDER BY u.sub)
              FROM vault.app_user u JOIN vault.deletion_task t ON t.sub = u.sub
            """;

    private static final String CANCELLED =
            " ACTIVE f ACCOUNT NEW CANCELLED f ACCOUNT_DELETION_CANCELLED";

    private static RestoredDatabase database;

    @BeforeAll
    static void restore(org.junit.jupiter.api.TestInfo info) throws Exception {
        RestoredDatabase.plant(info.getTestClass().orElseThrow());
        database = RestoredDatabase.make("test_restore_account");
    }

    @AfterAll
    static void remove() throws Exception {
        RestoredDatabase.plant(Object.class);
        if (database != null) {
            database.drop();
        }
    }

    @BeforeEach
    void empty() throws Exception {
        database.ask(EMPTY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"now() + interval '3 days'", "'epoch'"})
    void aPlannedDeletionIsTakenBackBeforeAndAfterItsDay(String day) throws Exception {
        add("TEST-a", DeletionTarget.ACCOUNT, DeletionStep.NEW, "PLANNED");
        database.ask("UPDATE vault.deletion_task SET due_at = " + day);
        assertEquals("TEST-a CLOSING t ACCOUNT NEW PLANNED", database.ask(USERS));

        assertTakenBack(1);

        assertEquals("TEST-a" + CANCELLED, database.ask(USERS));
    }

    @Test
    void aUserWithoutAVaultIsActiveAgainToo() throws Exception {
        add("TEST-a", DeletionTarget.ACCOUNT, DeletionStep.NEW, "PLANNED");
        database.ask("UPDATE vault.deletion_task SET vault_id = NULL");

        assertTakenBack(1);

        assertEquals("TEST-a" + CANCELLED, database.ask(USERS));
    }

    /** Nobody could cancel it, and after KEYS nothing brings the content back. */
    @ParameterizedTest
    @EnumSource(DeletionStep.class)
    void aRunningDeletionGoesOn(DeletionStep step) throws Exception {
        add("TEST-a", DeletionTarget.ACCOUNT, step, "RUNNING");

        assertTakenBack(0);

        assertEquals("TEST-a CLOSING t ACCOUNT " + step + " RUNNING", database.ask(USERS));
    }

    @ParameterizedTest
    @CsvSource({"NEW, CANCELLED", "LISTED, DONE"})
    void aTaskThatHasEndedStaysAsItIs(DeletionStep step, String state) throws Exception {
        add("TEST-a", DeletionTarget.ACCOUNT, step, state);

        assertTakenBack(0);

        assertEquals("TEST-a ACTIVE t ACCOUNT " + step + " " + state + " t", database.ask(USERS));
    }

    @ParameterizedTest
    @EnumSource(value = DeletionTarget.class, mode = Mode.EXCLUDE, names = "ACCOUNT")
    void aPlannedTaskOfAnotherTargetStays(DeletionTarget target) throws Exception {
        add("TEST-a", target, DeletionStep.NEW, "PLANNED");

        assertTakenBack(0);

        assertEquals("TEST-a ACTIVE t " + target + " NEW PLANNED", database.ask(USERS));
    }

    @Test
    void eachUserGetsTheOwnResultAndASecondRunChangesNothing() throws Exception {
        add("TEST-a", DeletionTarget.ACCOUNT, DeletionStep.NEW, "PLANNED");
        add("TEST-b", DeletionTarget.ACCOUNT, DeletionStep.NEW, "RUNNING");
        add("TEST-c", DeletionTarget.ACCOUNT, DeletionStep.NEW, "PLANNED");
        add("TEST-d", DeletionTarget.UPLOAD, DeletionStep.NEW, "PLANNED");

        assertTakenBack(2);

        assertEquals(
                "TEST-a"
                        + CANCELLED
                        + ", TEST-b CLOSING t ACCOUNT NEW RUNNING"
                        + ", TEST-c"
                        + CANCELLED
                        + ", TEST-d ACTIVE t UPLOAD NEW PLANNED",
                database.ask(USERS));
        String rows = database.ask(AllRows.ALL);

        assertTakenBack(0);

        assertEquals(rows, database.ask(AllRows.ALL));
    }

    /** The operator reads the number. No ID of a person is in the output. */
    private static void assertTakenBack(int number) throws Exception {
        ExecResult result = database.runScript("-v", "ai_cost=0");
        assertEquals(0, result.getExitCode(), result.getStderr());
        assertEquals(
                TAKEN_BACK + number + "\nafter-restore.sql: done\n",
                result.getStdout(),
                "the whole output");
    }

    /** A user with one task. The account is CLOSING while its own deletion is open. */
    private static void add(String sub, DeletionTarget target, DeletionStep step, String state)
            throws IOException, InterruptedException {
        boolean isOpen = state.equals("PLANNED") || state.equals("RUNNING");
        boolean isAccount = target == DeletionTarget.ACCOUNT;
        String user = isAccount && isOpen ? "CLOSING" : "ACTIVE";
        String targetId = isAccount ? "NULL" : "gen_random_uuid()";
        String end = isOpen ? "NULL" : "'epoch'";
        database.ask(
                """
                INSERT INTO vault.app_user (sub, log_user_id, state, updated_at)
                VALUES ('%1$s', gen_random_uuid(), '%2$s', 'epoch');
                INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, step,
                                                 state, due_at, finished_at)
                VALUES (gen_random_uuid(), '%1$s', gen_random_uuid(), '%3$s', %4$s, '%5$s', '%6$s',
                        'epoch', %7$s)
                """
                        .formatted(sub, user, target, targetId, step, state, end));
    }
}
