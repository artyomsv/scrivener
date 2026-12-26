package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** T-KEY-05: the database refuses a write with an old epoch (docs/spec/02, section 6.3). */
@Covers("NFR-09")
class OldEpochTest {

    private static final Duration LIMIT = Duration.ofSeconds(4);

    private static final String USER = actAs("TEST-epoch");
    private static final String GOOD = "no fault";
    private static final String OLD_EPOCH = "DV001";

    /** What the first transaction of a key change does to the vault. */
    private static final String NEW_EPOCH = "UPDATE vault.vault SET epoch = epoch + 1";

    private static final String EPOCHS =
            "SELECT string_agg(epoch::text, ' ' ORDER BY epoch) FROM vault.data_key";

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    @BeforeEach
    void addAVault() throws SQLException {
        run(
                Role.APP,
                USER
                        + "INSERT INTO vault.app_user (sub, log_user_id)"
                        + " VALUES ('TEST-epoch', gen_random_uuid());"
                        + "INSERT INTO vault.vault (id, owner_sub)"
                        + " VALUES (gen_random_uuid(), 'TEST-epoch')");
    }

    @AfterEach
    void deleteTheVault() throws SQLException {
        run(Role.APP, USER + "DELETE FROM vault.vault; DELETE FROM vault.app_user");
    }

    @Test
    void aSecondConnectionWithTheOldEpochIsRefused() throws Exception {
        assertWriterIsRefused(addKey(1));
        assertEquals("0", ask(Role.APP, USER + "SELECT count(*) FROM vault.data_key"));
    }

    /** So a session of before the key change cannot come back with the old vault key. */
    @Test
    void aSessionWithTheOldEpochIsRefusedToo() throws Exception {
        assertWriterIsRefused(addSession(1));
        assertEquals("0", ask(Role.APP, USER + "SELECT count(*) FROM session.vault_session"));

        assertEquals(GOOD, faultOf(addSession(2)));
        assertEquals(OLD_EPOCH, faultOfTheEpochOfASession(1));
        assertEquals(GOOD, faultOfTheEpochOfASession(2));
    }

    /** The key change will need this right. Until then, the app does not have it. */
    private static String faultOfTheEpochOfASession(int epoch) throws SQLException {
        return MigratedDatabase.whileChanged(
                "GRANT UPDATE (epoch) ON session.vault_session TO docvault_app",
                "REVOKE UPDATE (epoch) ON session.vault_session FROM docvault_app",
                () -> faultOf("UPDATE session.vault_session SET epoch = " + epoch));
    }

    /** The writer read the epoch before the key change, and writes while the change runs. */
    private static void assertWriterIsRefused(String insert) throws Exception {
        try (Connection change = open();
                Connection writer = open();
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            assertEquals(GOOD, faultOf(change, NEW_EPOCH));
            Future<String> answer = thread.submit(() -> faultOf(writer, insert));
            waitUntilOneWaits();
            change.commit();

            assertEquals(OLD_EPOCH, answer.get());
        }
    }

    /** So the key change sees each row that it must lock again. */
    @Test
    void aKeyChangeWaitsForARunningWriter() throws Exception {
        try (Connection writer = open();
                Connection change = open();
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            assertEquals(GOOD, faultOf(writer, addKey(1)));
            Future<String> answer = thread.submit(() -> faultOf(change, NEW_EPOCH));
            waitUntilOneWaits();
            writer.commit();

            assertEquals(GOOD, answer.get());
            change.commit();
        }
        assertEquals("1", ask(Role.APP, USER + EPOCHS));
    }

    @Test
    void twoWritersDoNotWaitForEachOther() throws Exception {
        try (Connection first = open();
                Connection second = open()) {
            assertEquals(GOOD, faultOf(first, addKey(1)));
            assertEquals(GOOD, faultOf(second, addKey(1)));
        }
    }

    @Test
    void onlyTheEpochOfTheVaultIsWritten() throws SQLException {
        run(Role.APP, USER + addKey(1) + "; " + NEW_EPOCH);

        assertEquals(OLD_EPOCH, faultOf(addKey(1)));
        assertEquals(OLD_EPOCH, faultOf(addKey(3)));
        assertEquals(GOOD, faultOf(addKey(2)));
        assertEquals("1 2", ask(Role.APP, USER + EPOCHS));
        assertEquals(OLD_EPOCH, faultOf("UPDATE vault.data_key SET epoch = 1"));
        assertEquals(GOOD, faultOf("UPDATE vault.data_key SET epoch = 2"));
        assertEquals("2 2", ask(Role.APP, USER + EPOCHS));
    }

    @Test
    void theSameHoldsForAnUnlockMethod() throws SQLException {
        run(Role.APP, USER + NEW_EPOCH);

        assertEquals(OLD_EPOCH, faultOf(addMethod(1)));
        assertEquals(GOOD, faultOf(addMethod(2)));
        assertEquals(OLD_EPOCH, faultOf("UPDATE vault.unlock_method SET epoch = 1"));
        // An untested method has no key, so it has no epoch.
        assertEquals(
                GOOD,
                faultOf(
                        "INSERT INTO vault.unlock_method (id, vault_id, kind)"
                                + " SELECT gen_random_uuid(), id, 'VAULT_CODE' FROM vault.vault"));
    }

    @Test
    void withoutTheTriggerAnOldEpochIsWritten() throws SQLException {
        run(Role.APP, USER + NEW_EPOCH);

        assertEquals(
                GOOD,
                MigratedDatabase.whileChanged(
                        "ALTER TABLE vault.data_key DISABLE TRIGGER data_key_epoch_tr",
                        "ALTER TABLE vault.data_key ENABLE TRIGGER data_key_epoch_tr",
                        () -> faultOf(addKey(1))));
    }

    private static String addKey(int epoch) {
        return "INSERT INTO vault.data_key"
                + " (id, vault_id, record_type, record_id, part, version, epoch, locked_key)"
                + " SELECT gen_random_uuid(), id, 'upload', gen_random_uuid(), 'content', 1, "
                + epoch
                + ", '\\x01' FROM vault.vault";
    }

    private static String addMethod(int epoch) {
        return "INSERT INTO vault.unlock_method"
                + " (id, vault_id, kind, state, public_key, sealed_vault_key, epoch)"
                + " SELECT gen_random_uuid(), id, 'RECOVERY_KEY', 'ENROLLED', sha256('TEST'),"
                + " '\\x01', "
                + epoch
                + " FROM vault.vault";
    }

    private static String addSession(int epoch) {
        return "INSERT INTO session.vault_session (lookup_id, id, sub, sid, vault_id, epoch,"
                + " device_type, locked_vault_key, idle_ends_at, total_ends_at)"
                + " SELECT sha256('TEST'), gen_random_uuid(), owner_sub, 'TEST-login', id, "
                + epoch
                + ", 'OTHER', '\\x01', now(), now() FROM vault.vault";
    }

    /** An open transaction of the user. */
    private static Connection open() throws SQLException {
        Connection connection = TestDatabase.shared().connect(Role.APP);
        connection.setAutoCommit(false);
        assertEquals(GOOD, faultOf(connection, USER));
        return connection;
    }

    private static String faultOf(Connection connection, String sql) {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
            return GOOD;
        } catch (SQLException e) {
            return e.getSQLState();
        }
    }

    private static String faultOf(String sql) {
        try {
            run(Role.APP, USER + sql);
            return GOOD;
        } catch (SQLException e) {
            return e.getSQLState();
        }
    }

    /** Shorter than the lock limit of the role. */
    private static void waitUntilOneWaits() throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (RowLocks.waiting() == 0) {
            assertTrue(Instant.now().isBefore(end), "nobody waits for the other transaction");
            Thread.sleep(50);
        }
    }
}
