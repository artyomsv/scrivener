package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.ops.TestCertificate;
import io.agroal.api.AgroalDataSource;
import io.agroal.api.transaction.TransactionIntegration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Both pools against the shared database, and what the start checks read over them. */
class PoolsTest {

    record TestLogin(String url, Path ca, Path passwordFile) implements PoolsConfig.Login {}

    record TestConfig(PoolsConfig.Login app, PoolsConfig.Login worker) implements PoolsConfig {}

    @TempDir Path folder;

    private final PoolSettings settings = new PoolSettings();
    private TestLogin app;
    private TestLogin worker;
    private Pools pools;

    @BeforeEach
    void openPools() {
        Map<String, String> values = settings.start();
        app = login(values, "app");
        worker = login(values, "worker");
        pools = new Pools(new TestConfig(app, worker));
        assertTrue(pools.open());
    }

    @AfterEach
    void closePools() {
        pools.close();
        settings.stop();
    }

    @Test
    void eachPoolHasItsRoleItsSizeAndTls() throws SQLException {
        assertPool("docvault_app", 16, pools.app());
        assertPool("docvault_worker", 4, pools.worker());
    }

    /** So no transaction can span both roles. */
    @Test
    void noPoolTakesPartInATransactionOfAnother() throws SQLException {
        for (DataSource pool : List.of(pools.app(), pools.worker())) {
            TransactionIntegration integration =
                    pool.unwrap(AgroalDataSource.class)
                            .getConfiguration()
                            .connectionPoolConfiguration()
                            .transactionIntegration();

            assertEquals(TransactionIntegration.none().getClass(), integration.getClass());
        }
    }

    /** Else the text of the error could hold the values of a row. */
    @Test
    void anErrorOfTheServerHasNoDetail() throws SQLException {
        String fault =
                "DO $$ BEGIN RAISE EXCEPTION 'TEST-message' USING DETAIL = 'CANARY-detail'; END $$";
        try (Connection connection = pools.app().getConnection();
                Statement statement = connection.createStatement()) {
            SQLException error = assertThrows(SQLException.class, () -> statement.execute(fault));

            assertTrue(error.getMessage().contains("TEST-message"), error::getMessage);
            assertFalse(error.getMessage().contains("CANARY-"), error::getMessage);
        }
    }

    @Test
    void aServerWithTheCertificateOfAnotherCaIsRefused() {
        TestCertificate other = new TestCertificate();
        Path ca = Path.of(other.start().get("docvault.tls.certificate"));
        Pools wrong =
                new Pools(new TestConfig(new TestLogin(app.url(), ca, app.passwordFile()), worker));
        try {
            assertTrue(wrong.open());

            assertThrows(DatabaseRefusedException.class, new StartState(wrong)::roles);
        } finally {
            wrong.close();
            other.stop();
        }
    }

    @Test
    void aWrongAddressOrAMissingFileOpensNoPool() {
        Path missing = folder.resolve("TEST-missing");
        String url = app.url();

        assertNotOpen(new TestLogin(url + "?sslmode=disable", app.ca(), app.passwordFile()));
        assertNotOpen(new TestLogin("", app.ca(), app.passwordFile()));
        assertNotOpen(new TestLogin(url, missing, app.passwordFile()));
        assertNotOpen(new TestLogin(url, app.ca(), missing));
        assertNotOpen(new TestLogin(url, app.ca(), folder));
    }

    /** A new file in db/migration without the new number in StartState makes this test red. */
    @Test
    void theNumberOfThisBuildIsTheOneOfTheNewestMigration() {
        SchemaAge schema = new StartState(pools).schema().orElseThrow();

        assertEquals(Integer.toString(StartState.SCHEMA_OF_THIS_BUILD), schema.version());
        assertTrue(schema.oldestApp() > 0, schema::toString);
        assertTrue(schema.oldestApp() <= StartState.SCHEMA_OF_THIS_BUILD, schema::toString);
    }

    @Test
    void theStartChecksSeeBothRolesAndTheTables() {
        StartState state = new StartState(pools);

        assertEquals(
                List.of("docvault_app", "docvault_worker"),
                state.roles().stream().map(RoleRights::role).sorted().toList());
        assertTrue(state.roles().stream().noneMatch(RoleRights::areTooStrong));
        assertTrue(state.tables().contains(new RowSecurity(true, true)));
    }

    private void assertNotOpen(TestLogin wrong) {
        assertFalse(new Pools(new TestConfig(wrong, worker)).open());
        assertFalse(new Pools(new TestConfig(app, wrong)).open());
    }

    /** One connection more than the size gets a refusal after a short time. */
    private static void assertPool(String role, int size, DataSource pool) throws SQLException {
        List<Connection> connections = new ArrayList<>();
        try {
            for (int number = 0; number < size; number++) {
                connections.add(pool.getConnection());
            }
            assertThrows(SQLException.class, pool::getConnection);
            assertEquals(role + " true", loginAndTls(connections.getLast()));
        } finally {
            for (Connection connection : connections) {
                connection.close();
            }
        }
    }

    private static String loginAndTls(Connection connection) throws SQLException {
        String question =
                "SELECT concat_ws(' ', session_user, ssl::text) FROM pg_stat_ssl"
                        + " WHERE pid = pg_backend_pid()";
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(question)) {
            assertTrue(result.next());
            return result.getString(1);
        }
    }

    static TestLogin login(Map<String, String> values, String name) {
        String group = "docvault.db." + name;
        Path password = Path.of(values.get(group + ".password-file"));
        assertTrue(Files.isRegularFile(password));
        return new TestLogin(
                values.get(group + ".url"), Path.of(values.get(group + ".ca")), password);
    }
}
