package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-ISO-05: one connection for all users. What one of them did or left is not seen by the next. */
@Covers("NFR-12")
class SqlTest {

    private static final String A = "TEST-sql-a";
    private static final String B = "TEST-sql-b";

    private static final String NAMES = "SELECT sub FROM vault.app_user ORDER BY sub";
    private static final String COUNT = "SELECT count(*) FROM vault.app_user";
    private static final String LANGUAGE = "SELECT language FROM vault.app_user";
    private static final String CHANGE = "UPDATE vault.app_user SET language = ?";
    private static final String SERVER_PROCESS = "SELECT pg_backend_pid()";
    private static final String WHO =
            "SELECT concat(current_user, ' ', current_setting('docvault.sub', true))";

    private static OneConnection connection;

    @BeforeAll
    static void addTwoUsers() throws SQLException {
        connection = new OneConnection();
        for (String user : List.of(A, B)) {
            run(
                    Role.APP,
                    actAs(user)
                            + "INSERT INTO vault.app_user (sub, log_user_id) VALUES ('"
                            + user
                            + "', gen_random_uuid())");
        }
    }

    @AfterAll
    static void deleteBothUsers() throws SQLException {
        for (String user : List.of(A, B)) {
            run(Role.APP, actAs(user) + "DELETE FROM vault.app_user");
        }
        connection.close();
    }

    @Test
    void theNextUserSeesNoRowOfTheLast() throws SQLException {
        String process = connection.askWithoutUser(SERVER_PROCESS);
        List<Runnable> between =
                List.of(
                        () -> {},
                        () -> assertRefused(ErrorCode.INTERNAL_ERROR, () -> language(A, "TEST")),
                        () -> assertThrows(ArithmeticException.class, SqlTest::failAfterAChange));

        for (Runnable step : between) {
            assertEquals(List.of(A), names(A));
            step.run();
            assertEquals(List.of(B), names(B));
            step.run();
            assertEquals("0", connection.askWithoutUser(COUNT));
        }

        assertEquals(process, connection.askWithoutUser(SERVER_PROCESS));
    }

    /** The planted fault: a user who stays on the connection is found by the test above. */
    @Test
    void aUserWhoStaysOnTheConnectionIsSeen() throws SQLException {
        connection.askWithoutUser("SELECT set_config('docvault.sub', '" + A + "', false)");
        try {
            assertEquals("1", connection.askWithoutUser(COUNT));
        } finally {
            connection.askWithoutUser("SELECT set_config('docvault.sub', '', false)");
        }
    }

    @Test
    void aFailedBlockChangesNothing() {
        assertThrows(ArithmeticException.class, SqlTest::failAfterAChange);
        assertEquals(Optional.of("en"), language(A));

        assertEquals(1, language(A, "de"));
        assertEquals(Optional.of("de"), language(A));
        assertEquals(Optional.of("en"), language(B));
        assertEquals(1, language(A, "en"));
    }

    @Test
    void aNestedBlockIsRefusedAndTheOuterOneChangesNothing() {
        Sql sql = connection.of(() -> A);
        List<Runnable> inner =
                List.of(
                        () -> sql.asUser(tx -> 0),
                        () -> sql.asKnownUser(() -> A, tx -> 0),
                        () -> sql.asWorker(tx -> 0),
                        () -> connection.asUser(B, tx -> 0));

        for (Runnable call : inner) {
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            sql.asUser(tx -> {
                                tx.update(CHANGE, statement -> statement.setString(1, "de"));
                                call.run();
                                return 0;
                            }));
            assertEquals(Optional.of("en"), language(A));
        }
    }

    @Test
    void eachWayHasItsRoleAndItsUser() {
        Sql sql = connection.of(() -> A);

        assertEquals("docvault_app " + A, sql.asUser(SqlTest::who));
        assertEquals("docvault_app " + B, sql.asKnownUser(() -> B, SqlTest::who));
        assertEquals("docvault_worker ", sql.asWorker(SqlTest::who));
    }

    @Test
    void withoutALoginThereIsNoBlock() {
        Sql sql =
                connection.of(() -> {
                    throw new Refusal(ErrorCode.LOGIN_REQUIRED);
                });

        assertRefused(ErrorCode.LOGIN_REQUIRED, () -> sql.asUser(tx -> 0));
        for (String nobody : new String[] {null, "", " "}) {
            assertThrows(IllegalStateException.class, () -> sql.asKnownUser(() -> nobody, tx -> 0));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "40001, SERVICE_UNAVAILABLE, 2",
        "40P01, SERVICE_UNAVAILABLE, 2",
        "DV001, KEY_CHANGE_RUNNING, 2",
        "55P03, SERVICE_UNAVAILABLE, 1",
        "22003, INTERNAL_ERROR, 1"
    })
    void onlyACollisionRepeatsTheBlockAndOnlyOnce(String state, ErrorCode code, int runs) {
        AtomicInteger count = new AtomicInteger();

        assertRefused(
                code,
                () ->
                        connection.asUser(
                                A,
                                tx -> {
                                    count.incrementAndGet();
                                    return raise(tx, state);
                                }));

        assertEquals(runs, count.get());
    }

    @Test
    void theRepeatCanEndWell() {
        AtomicInteger count = new AtomicInteger();

        String who =
                connection.asUser(
                        A, tx -> count.incrementAndGet() == 1 ? raise(tx, "40001") : who(tx));

        assertEquals("docvault_app " + A, who);
        assertEquals(2, count.get());
    }

    /** Else the pool would give the dead connection to each later request. */
    @Test
    void aLostConnectionLeavesThePool() throws Exception {
        String process = connection.askWithoutUser(SERVER_PROCESS);
        TestDatabase.shared().asSuperuser("SELECT pg_terminate_backend(" + process + ", 5000)");

        assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> names(A));

        assertEquals(List.of(A), names(A));
    }

    private static List<String> names(String user) {
        return connection.asUser(
                user, tx -> tx.list(NAMES, Binder.NONE, row -> row.getString("sub")));
    }

    private static Optional<String> language(String user) {
        return connection.asUser(
                user, tx -> tx.one(LANGUAGE, Binder.NONE, row -> row.getString("language")));
    }

    private static int language(String user, String language) {
        return connection.asUser(
                user, tx -> tx.update(CHANGE, statement -> statement.setString(1, language)));
    }

    private static void failAfterAChange() {
        connection.asUser(
                A,
                tx -> {
                    assertEquals(1, tx.update(CHANGE, statement -> statement.setString(1, "de")));
                    throw new ArithmeticException("TEST");
                });
    }

    private static String who(Tx tx) {
        return tx.one(WHO, Binder.NONE, row -> row.getString(1)).orElseThrow();
    }

    /** The server ends the block with this SQLSTATE. */
    private static String raise(Tx tx, String state) {
        tx.update(
                "DO $$ BEGIN RAISE EXCEPTION 'TEST' USING ERRCODE = '" + state + "'; END $$",
                Binder.NONE);
        return state;
    }

    private static void assertRefused(ErrorCode code, Supplier<?> call) {
        Refusal refusal = assertThrows(Refusal.class, call::get);
        assertEquals(code, refusal.code());
    }
}
