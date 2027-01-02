package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.Container.ExecResult;

/** T-OPS-19: deploy/ops/after-restore.sql in a database with rows (docs/spec/09, section 21). */
@Covers("NFR-54")
class AfterRestoreTest {

    private static final String WRONG_COST =
            "after-restore.sql: ai_cost is missing or wrong. Give the bill in CHF like 0.01";

    private static final Pattern CHANGED =
            Pattern.compile("\\b(?:UPDATE|DELETE FROM|INSERT INTO)\\s+(\\w+\\.\\w+)");

    private static final String CONSENTS =
            "SELECT count(*) FILTER (WHERE withdrawn_at IS NULL),"
                    + " count(*) FILTER (WHERE withdrawn_at = 'epoch') FROM vault.consent";

    private static final String JOBS =
            """
            SELECT string_agg(concat_ws(' ', j.state, j.tries, j.reserved_micros,
                                        num_nulls(j.lease_owner, j.lease_until, j.hard_stop_at),
                                        j.due_at = 'epoch', a.end_code, a.ended_at = 'epoch'),
                              ', ' ORDER BY j.state, a.token_hash)
              FROM vault.job j JOIN vault.job_attempt a ON a.job_id = j.id
            """;

    private static final String MONTH = "date_trunc('month', now() AT TIME ZONE 'UTC')::date";

    private static final String INSTALLATION =
            "SELECT id, marked_at IS NULL, garbage_stopped_at IS NULL, garbage_permitted"
                    + " FROM ops.installation";

    private static final String UNKNOWN =
            "SELECT count(o), max(garbage_without_row) FROM ops.installation"
                    + " LEFT JOIN ops.unknown_object o ON true";

    private static final String COSTS =
            "SELECT string_agg(concat_ws(' ', sub, month = "
                    + MONTH
                    + ", cost_micros, reserved_micros), ', ' ORDER BY sub, month)"
                    + " FROM vault.ai_month";

    /** The tables of users where one of the two switches is off. */
    private static final String NOT_FORCED =
            """
            SELECT string_agg(c.oid::regclass::text, ' ')
              FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p') AND n.nspname IN ('vault', 'session', 'audit')
               AND NOT (c.relrowsecurity AND c.relforcerowsecurity)
            """;

    private static RestoredDatabase database;

    @BeforeAll
    static void restore() throws Exception {
        database = RestoredDatabase.make("test_restore");
    }

    @AfterAll
    static void remove() throws Exception {
        if (database != null) {
            database.drop();
        }
    }

    @BeforeEach
    void addRows() throws Exception {
        database.addRows();
    }

    @Test
    void noOldAnswerMailOrConsentIsLeft() throws Exception {
        assertEquals("2|1", database.ask(CONSENTS));

        assertWorks(database.runScript("-v", "ai_cost=0"));

        assertEquals("0", database.ask("SELECT count(*) FROM vault.idempotency_key"));
        assertEquals("0", database.ask("SELECT count(*) FROM vault.mail_outbox"));
        assertEquals("0|1", database.ask(CONSENTS), "an old withdrawal keeps its time");
    }

    @Test
    void aJobWithoutItsSandboxWaitsForTheNextUnlock() throws Exception {
        assertEquals(
                "DONE 2 1 3 t ok t, QUEUED 2 1 3 t ok t, RUNNING 2 1 0 t, STARTING 2 1 0 t",
                database.ask(JOBS));

        assertWorks(database.runScript("-v", "ai_cost=0"));

        String waits = "WAITING_UNLOCK 2 1 3 f vault_locked f";
        assertEquals(
                "DONE 2 1 3 t ok t, QUEUED 2 1 3 t ok t, " + waits + ", " + waits,
                database.ask(JOBS));
    }

    @Test
    void theBillCountsForEachUserOfThisMonth() throws Exception {
        addCosts(5);
        assertWorks(database.runScript("-v", "ai_cost=0.01"));
        assertEquals(
                "TEST-a f 5 7, TEST-a t 10000 7, TEST-b t 10000 0",
                database.ask(COSTS),
                "a lower value and a missing row");

        database.ask("DELETE FROM vault.ai_month");
        addCosts(10001);
        assertWorks(database.runScript("-v", "ai_cost=0.01"));
        assertEquals(
                "TEST-a f 10001 7, TEST-a t 10001 7, TEST-b t 10000 0",
                database.ask(COSTS),
                "a higher value stays");
    }

    /** Else a restored copy could delete in the old live buckets (part 02, section 12.4). */
    @Test
    void aRestoredDatabaseIsANewInstallation() throws Exception {
        // As after the first marker of a new installation.
        database.ask("UPDATE ops.installation SET garbage_stopped_at = NULL");
        String old = database.ask(INSTALLATION);
        assertTrue(old.endsWith("|t|t|0"), old);

        assertWorks(database.runScript("-v", "ai_cost=0"));
        String restored = database.ask(INSTALLATION);
        assertTrue(restored.endsWith("|f|f|0"), "a person must do the rest");
        assertNotEquals(id(old), id(restored));

        // The dump of a restored database holds the number of its server.
        database.ask("UPDATE ops.installation SET made_for = 'TEST-other', marked_at = 'epoch'");
        database.ask("UPDATE ops.installation SET garbage_permitted = 5");
        assertWorks(database.runScript("-v", "ai_cost=0"));
        assertNotEquals(id(restored), database.ask("SELECT id FROM ops.installation"));
        assertEquals("t", database.ask("SELECT marked_at = 'epoch' FROM ops.installation"));
        assertTrue(database.ask(INSTALLATION).endsWith("|f|f|0"));
    }

    /** The second backup can hold the name of this database and the release of a person. */
    @Test
    void aSecondRestoreIntoTheSameDatabaseStopsTheDeletionAgain() throws Exception {
        assertWorks(database.runScript("-v", "ai_cost=0"));
        String restored = database.ask(INSTALLATION);
        String madeFor = database.ask("SELECT made_for FROM ops.installation");
        assertEquals("0|", database.ask(UNKNOWN));
        database.addRows();
        database.ask(
                "UPDATE ops.installation SET garbage_stopped_at = NULL, garbage_permitted = 5,"
                        + " marked_at = 'epoch', made_for = '%s', id = '%s'"
                                .formatted(madeFor, id(restored)));
        assertEquals("1|7", database.ask(UNKNOWN));
        assertWorks(database.runScript("-v", "ai_cost=0"));

        assertEquals(id(restored) + "|f|f|0", database.ask(INSTALLATION));
        assertEquals("0|", database.ask(UNKNOWN), "each wait starts again");
    }

    private static String id(String row) {
        return row.substring(0, row.indexOf('|'));
    }

    @Test
    void aSecondRunChangesNothing() throws Exception {
        String before = database.ask(AllRows.ALL);
        assertWorks(database.runScript("-v", "ai_cost=0.01"));
        String after = database.ask(AllRows.ALL);
        assertNotEquals(before, after);

        assertWorks(database.runScript("-v", "ai_cost=0.01"));

        assertEquals(after, database.ask(AllRows.ALL));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"", " ", "-0.01", "0,01", "1.234", "0.", ".01", "1e3", "NaN", "TEST", "'"})
    void aWrongCostStopsBeforeTheFirstChange(String cost) throws Exception {
        assertStops(WRONG_COST, "-v", "ai_cost=" + cost);
    }

    @Test
    void aMissingCostStopsBeforeTheFirstChange() throws Exception {
        assertStops(WRONG_COST);
        assertStops(WRONG_COST, "-v", "ON_ERROR_STOP=0");
    }

    @Test
    void aFaultAtTheEndTakesBackEachChange() throws Exception {
        database.ask("ALTER TABLE vault.ai_month ADD CONSTRAINT test_ck CHECK (cost_micros < 1)");
        try {
            assertStops("violates check constraint \"test_ck\"", "-v", "ai_cost=0.01");
        } finally {
            database.ask("ALTER TABLE vault.ai_month DROP CONSTRAINT test_ck");
        }
    }

    /** The owner of the tables would see no row, and nobody would notice it. */
    @Test
    void anotherRoleOrDatabaseIsRefused() throws Exception {
        String before = database.ask(AllRows.ALL);

        assertRefused(
                "after-restore.sql: only the superuser may run it",
                database.runScriptAs(Role.MIGRATE.login(), "test_restore", "-v", "ai_cost=0"));
        assertRefused(
                "after-restore.sql: this is not the restored database",
                database.runScriptAs("postgres", "postgres", "-v", "ai_cost=0"));

        assertEquals(before, database.ask(AllRows.ALL));
    }

    @Test
    void aTableThatDoesNotExistYetIsLeftOut() throws Exception {
        RestoredDatabase old = RestoredDatabase.make("test_restore_old");
        try {
            old.ask(
                    "INSERT INTO vault.idempotency_key SELECT 'TEST-a', sha256('TEST'),"
                            + " 'POST /api/test', sha256('TEST'), gen_random_uuid(), now()");
            old.ask("DROP TABLE " + String.join(", ", RestoredDatabase.LATER) + " CASCADE");

            assertWorks(old.runScript("-v", "ai_cost=0.01"));

            assertEquals("0", old.ask("SELECT count(*) FROM vault.idempotency_key"));
        } finally {
            old.drop();
        }
    }

    /** Else nothing would say that the delete list must be read (part 02, section 14.3). */
    @Test
    void aBackupFromBeforeTheMarkIsRefused() throws Exception {
        RestoredDatabase old = RestoredDatabase.make("test_restore_before_v20");
        try {
            old.ask("ALTER TABLE ops.installation DROP COLUMN restored_at");

            assertRefused(
                    "after-restore.sql: this backup is older than V20. Run \"migrate\" first",
                    old.runScript("-v", "ai_cost=0"));
        } finally {
            old.drop();
        }
    }

    /** The yes that somebody gave after an older restore is for another list. */
    @Test
    void eachRunSetsTheMarkAndTakesBackTheYesToTheDeleteList() throws Exception {
        String state =
                "SELECT restored_at IS NULL, restored_at = 'epoch', confirmed_list IS NULL"
                        + " FROM ops.installation";
        assertEquals("t||t", database.ask(state));

        assertWorks(database.runScript("-v", "ai_cost=0"));
        assertEquals("f|f|t", database.ask(state));

        database.ask(
                "UPDATE ops.installation SET restored_at = 'epoch', confirmed_list = repeat('0', 64)");
        assertWorks(database.runScript("-v", "ai_cost=0"));
        assertEquals("f|t|t", database.ask(state), "the first time stays");
    }

    @Test
    void rowLevelSecurityStaysForced() throws Exception {
        assertWorks(database.runScript("-v", "ai_cost=0.01"));

        assertEquals("", database.ask(NOT_FORCED));
        database.ask("ALTER TABLE vault.consent NO FORCE ROW LEVEL SECURITY");
        try {
            assertEquals("vault.consent", database.ask(NOT_FORCED), "the check sees a fault");
        } finally {
            database.ask("ALTER TABLE vault.consent FORCE ROW LEVEL SECURITY");
        }
    }

    @Test
    void theScriptChangesTheTablesOfTheSpecification() throws IOException {
        String script = Files.readString(RestoredDatabase.SCRIPT).replaceAll("--.*", "");

        assertEquals(SpecLists.changedAfterRestore(), changedTables(script));
        assertEquals(
                Set.of("vault.test"),
                changedTables("UPDATE vault.test SET a = 0; SELECT 0 FROM vault.other"));
    }

    /** A new table stands in README, section 7, so it is red until section 21 decides about it. */
    @Test
    void eachTableHasADecision() {
        Set<String> tables = SpecLists.access().keySet();
        assertEquals(List.of(), withoutDecision(tables));

        Set<String> more = new TreeSet<>(tables);
        more.add("vault.test_planted");
        assertEquals(List.of("vault.test_planted"), withoutDecision(more));

        Set<String> both = new TreeSet<>(SpecLists.changedAfterRestore());
        both.retainAll(SpecLists.keptAfterRestore());
        assertEquals(Set.of(), both, "a table has one decision");
    }

    private static List<String> withoutDecision(Set<String> tables) {
        Set<String> missing = new TreeSet<>(tables);
        missing.removeAll(SpecLists.changedAfterRestore());
        missing.removeAll(SpecLists.keptAfterRestore());
        return List.copyOf(missing);
    }

    private static Set<String> changedTables(String sql) {
        return CHANGED.matcher(sql)
                .results()
                .map(result -> result.group(1))
                .collect(Collectors.toSet());
    }

    /** One row of the last month and one of this month. */
    private static void addCosts(int micros) throws IOException, InterruptedException {
        database.ask(
                "INSERT INTO vault.ai_month (sub, month, cost_micros, reserved_micros)"
                        + " SELECT 'TEST-a', (%s - make_interval(months => ago))::date, %d, 7"
                                .formatted(MONTH, micros)
                        + " FROM generate_series(0, 1) AS ago");
    }

    private static void assertWorks(ExecResult result) {
        assertEquals(0, result.getExitCode(), result.getStderr());
        assertTrue(result.getStdout().endsWith("after-restore.sql: done\n"), result.getStdout());
    }

    private static void assertRefused(String text, ExecResult result) {
        assertEquals(3, result.getExitCode(), result.getStderr());
        assertTrue(result.getStderr().contains(text), result.getStderr());
        assertEquals("", result.getStdout());
    }

    private static void assertStops(String text, String... options) throws Exception {
        String before = database.ask(AllRows.ALL);
        assertRefused(text, database.runScript(options));
        assertEquals(before, database.ask(AllRows.ALL));
    }
}
