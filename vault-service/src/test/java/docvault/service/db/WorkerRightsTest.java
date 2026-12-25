package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Catalog.Column;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T-ISO-08: docvault_worker can use only the columns of part 02, section 7.2, and never a locked
 * one. AccessLogTableTest holds the part for the access log.
 */
@Covers("NFR-15")
class WorkerRightsTest {

    private static final String LOCKED = "vault.vault.locked_content";

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    @Test
    void theWorkerHasExactlyTheRightsOfTheSpecification() throws SQLException {
        assertTrue(permitted().contains("SELECT vault.vault.id"));
        assertTrue(
                Catalog.columns().contains(new Column("vault.vault", "locked_content", "bytea")));

        assertEquals(List.of(), inCatalog());
        assertEquals(List.of(), byAsking());
    }

    @Test
    void oneMoreReadableColumnIsFound() throws SQLException {
        String grant = "GRANT SELECT (locked_content) ON vault.vault TO docvault_worker";
        String revoke = "REVOKE SELECT (locked_content) ON vault.vault FROM docvault_worker";
        List<String> fault = List.of("against part 02, section 7.2: SELECT " + LOCKED);

        assertEquals(fault, whileChanged(grant, revoke, WorkerRightsTest::inCatalog));
        assertEquals(fault, whileChanged(grant, revoke, WorkerRightsTest::byAsking));
    }

    @Test
    void aRightToChangeIsFound() throws SQLException {
        assertEquals(
                List.of(
                        "against part 02, section 7.2: DELETE vault.app_user",
                        "against part 02, section 7.2: UPDATE vault.app_user.state"),
                whileChanged(
                        "GRANT UPDATE (state), DELETE ON vault.app_user TO docvault_worker",
                        "REVOKE UPDATE (state), DELETE ON vault.app_user FROM docvault_worker",
                        WorkerRightsTest::inCatalog));
    }

    @Test
    void aMissingRightIsFound() throws SQLException {
        String grant = "GRANT SELECT (id) ON vault.vault TO docvault_worker";
        String revoke = "REVOKE SELECT (id) ON vault.vault FROM docvault_worker";
        List<String> fault = List.of("missing: SELECT vault.vault.id");

        assertEquals(fault, whileChanged(revoke, grant, WorkerRightsTest::inCatalog));
        assertEquals(fault, whileChanged(revoke, grant, WorkerRightsTest::byAsking));
    }

    /** The word "all" in the specification never means a locked column. */
    @Test
    void theCellsOfTheSpecificationAreRead() {
        List<Column> columns =
                List.of(
                        new Column("vault.test", "id", "uuid"),
                        new Column("vault.test", "note", "text"),
                        new Column("vault.test", "locked_text", "bytea"),
                        new Column("vault.test", "sealed_key", "bytea"),
                        new Column("vault.unknown", "id", "uuid"));

        assertEquals(
                Set.of(
                        "SELECT vault.test.id",
                        "SELECT vault.test.note",
                        "INSERT vault.test.id",
                        "UPDATE vault.test.note",
                        "DELETE vault.test"),
                WorkerRights.permitted(
                        columns,
                        Map.of(
                                "vault.test",
                                List.of("all", "all except `note`", "`note`", "yes", "TEST"))));
        assertEquals(
                Set.of(),
                WorkerRights.permitted(
                        columns, Map.of("vault.test", List.of("-", "-", "-", "-", "TEST"))));
    }

    private static List<String> whileChanged(
            String change, String undo, MigratedDatabase.Question<List<String>> question)
            throws SQLException {
        return MigratedDatabase.whileChanged(change, undo, question);
    }

    private static Set<String> permitted() throws SQLException {
        return WorkerRights.permitted(Catalog.columns(), SpecLists.workerRights());
    }

    private static List<String> inCatalog() throws SQLException {
        return WorkerRights.differences(permitted(), WorkerRights.inCatalog());
    }

    private static List<String> byAsking() throws SQLException {
        Set<String> toRead =
                permitted().stream()
                        .filter(right -> right.startsWith("SELECT "))
                        .collect(Collectors.toSet());
        return WorkerRights.differences(toRead, WorkerRights.byAsking(Catalog.columns()));
    }
}
