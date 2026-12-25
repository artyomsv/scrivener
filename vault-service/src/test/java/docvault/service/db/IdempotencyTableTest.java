package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.assertRefused;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import java.sql.SQLException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.postgresql.util.PSQLException;

/**
 * The table vault.idempotency_key with raw SQL (docs/spec/02, section 6.8). RowRulesTest,
 * WallAttackTest and WorkerRightsTest look at its policies and at the rights of the worker.
 */
@Covers("NFR-12")
class IdempotencyTableTest {

    private static final String USER = actAs("TEST-once-table");
    private static final String HASH = "sha256('TEST')";
    private static final String CHANGE = "UPDATE vault.idempotency_key SET record_id = record_id";

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    @Test
    void theAppCannotChangeARow() throws SQLException {
        assertRefused(Role.APP, USER + CHANGE);

        MigratedDatabase.whileChanged(
                "GRANT UPDATE ON vault.idempotency_key TO docvault_app",
                "REVOKE UPDATE ON vault.idempotency_key FROM docvault_app",
                () -> {
                    run(Role.APP, USER + CHANGE);
                    return "";
                });
        assertRefused(Role.APP, USER + CHANGE);
        assertRefused(Role.APP, USER + "TRUNCATE vault.idempotency_key");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "idempotency_key_sizes_ck | 'TEST-key' | 'POST /api/test' | sha256('TEST')",
                "idempotency_key_sizes_ck | sha256('TEST') | 'POST /api/test' | 'TEST-body'",
                "idempotency_key_route_ck | sha256('TEST') | 'PUT /api/test' | sha256('TEST')",
                "idempotency_key_route_ck | sha256('TEST') | 'POST /api/a?b=c' | sha256('TEST')",
                "idempotency_key_route_ck | sha256('TEST') | 'POST none' | sha256('TEST')"
            })
    void onlyHashesAndATemplateAreTaken(
            String constraint, String keyHash, String route, String bodyCheck) throws SQLException {
        run(Role.APP, inTest(insert(HASH, "'POST /api/a/{testId}/b'", HASH)));

        PSQLException error =
                assertThrows(
                        PSQLException.class,
                        () -> run(Role.APP, inTest(insert(keyHash, route, bodyCheck))));

        assertEquals(constraint, error.getServerErrorMessage().getConstraint());
    }

    private static String inTest(String insert) {
        return "BEGIN; " + USER + insert + "; ROLLBACK";
    }

    private static String insert(String keyHash, String route, String bodyCheck) {
        return "INSERT INTO vault.idempotency_key VALUES ('TEST-once-table', %s, %s, %s, %s, now())"
                .formatted(keyHash, route, bodyCheck, "gen_random_uuid()");
    }
}
