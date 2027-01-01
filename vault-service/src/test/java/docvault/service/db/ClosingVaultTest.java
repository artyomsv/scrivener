package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The database refuses a new key of a vault in CLOSING (docs/spec/02, sections 6.3 and 14.2). */
@Covers({"FR-16", "NFR-55"})
class ClosingVaultTest {

    private static final String USER = actAs("TEST-closing");
    private static final String GOOD = "no fault";
    private static final String REFUSED = "DV002";

    private static final String CLOSE = "UPDATE vault.vault SET state = 'CLOSING'";

    /** As the step KEYS takes the vault. */
    private static final String HOLD = "SELECT 1 FROM vault.vault FOR UPDATE";

    /** Each table with a locked copy of a vault key or of a data key. */
    private enum KeyTable {
        DATA_KEY(
                "vault.data_key",
                "(id, vault_id, record_type, record_id, part, version, epoch, locked_key)"
                        + " SELECT gen_random_uuid(), id, 'upload', gen_random_uuid(), 'content',"
                        + " 1, 1, '\\x01' FROM vault.vault"),
        OLD_VAULT_KEY(
                "vault.old_vault_key",
                "(vault_id, old_epoch, new_epoch, locked_key)"
                        + " SELECT id, 1, 2, '\\x01' FROM vault.vault"),
        UNLOCK_METHOD(
                "vault.unlock_method",
                "(id, vault_id, kind) SELECT gen_random_uuid(), id, 'VAULT_CODE'"
                        + " FROM vault.vault"),
        VAULT_SESSION(
                "session.vault_session",
                "(lookup_id, id, sub, sid, vault_id, epoch, device_type, locked_vault_key,"
                        + " idle_ends_at, total_ends_at) SELECT sha256('TEST'), gen_random_uuid(),"
                        + " owner_sub, 'TEST-login', id, 1, 'OTHER', '\\x01', now(), now()"
                        + " FROM vault.vault");

        private final String table;
        private final String insert;

        KeyTable(String table, String values) {
            this.table = table;
            this.insert = "INSERT INTO " + table + " " + values;
        }

        String rows() throws SQLException {
            return ask(Role.APP, USER + "SELECT count(*) FROM " + table);
        }

        String trigger(String change) {
            String name = table.substring(table.indexOf('.') + 1);
            return "ALTER TABLE " + table + " " + change + " TRIGGER " + name + "_closing_tr";
        }
    }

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
                        + " VALUES ('TEST-closing', gen_random_uuid());"
                        + "INSERT INTO vault.vault (id, owner_sub)"
                        + " VALUES (gen_random_uuid(), 'TEST-closing')");
    }

    @AfterEach
    void deleteTheVault() throws SQLException {
        run(Role.APP, USER + "DELETE FROM vault.vault; DELETE FROM vault.app_user");
    }

    @ParameterizedTest
    @EnumSource(KeyTable.class)
    void aNewKeyOfAClosingVaultIsRefused(KeyTable keys) throws SQLException {
        run(Role.APP, USER + CLOSE);

        assertEquals(REFUSED, faultOf(keys.insert));
        assertEquals("0", keys.rows());

        // The counterpart: only the trigger refuses it.
        assertEquals(
                GOOD,
                MigratedDatabase.whileChanged(
                        keys.trigger("DISABLE"),
                        keys.trigger("ENABLE"),
                        () -> faultOf(keys.insert)));
        assertEquals("1", keys.rows());
    }

    @ParameterizedTest
    @EnumSource(KeyTable.class)
    void anotherVaultGetsItsKeys(KeyTable keys) throws SQLException {
        assertEquals(GOOD, faultOf(keys.insert));
        assertEquals("1", keys.rows());
    }

    /** The writer comes while the deletion holds the vault. It sees the state after the wait. */
    @ParameterizedTest
    @EnumSource(KeyTable.class)
    void aWriterWaitsForTheDeletionAndIsRefused(KeyTable keys) throws Exception {
        try (Connection deletion = open();
                Connection writer = open();
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            assertEquals(GOOD, faultOf(deletion, HOLD));
            assertEquals(GOOD, faultOf(deletion, CLOSE));
            Future<String> answer = thread.submit(() -> faultOf(writer, keys.insert));
            RowLocks.untilOneWaits();
            deletion.commit();

            assertEquals(REFUSED, answer.get());
        }
        assertEquals("0", keys.rows());
    }

    @Test
    void nobodyMayCallTheFunctionOfTheTrigger() throws SQLException {
        for (String role : new String[] {"docvault_app", "docvault_worker", "docvault_logclean"}) {
            assertEquals(
                    "false",
                    ask(
                            Role.APP,
                            "SELECT has_function_privilege('"
                                    + role
                                    + "', 'vault.refuse_closing()', 'EXECUTE')::text"));
        }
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
}
