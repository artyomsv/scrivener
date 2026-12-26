package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.OpenWall;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredRow;
import docvault.service.ops.TestCertificate;
import docvault.service.web.IsolationList.Entry;
import docvault.service.web.IsolationUsers.Records;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-ISO-01 with a planted DAO that has no filter (VaultProbe). The database stops it. Without this
 * second wall, the attacks find it.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"NFR-10", "NFR-14"})
class IsolationDaoTest {

    private static final Map<String, Entry> ENTRIES =
            IsolationList.parse(
                    """
                    testVaultGet:
                      class: ID
                      path: { vaultId: "{testVault}" }
                    testPlantedVaultGet:
                      class: ID
                      path: { vaultId: "{testVault}" }
                    testPlantedVaultChange:
                      class: ID
                      path: { vaultId: "{testVault}" }
                    testPlantedVaultList:
                      class: LIST
                    """);

    /** Each user has one vault. The statements have a filter, because a test opens the wall. */
    private record Vaults(OneConnection connection) implements Records {

        private static final String ID =
                """
                SELECT id::text FROM vault.vault
                 WHERE owner_sub = current_setting('docvault.sub')
                """;

        private static final String ROW =
                """
                SELECT v::text FROM vault.vault v
                 WHERE owner_sub = current_setting('docvault.sub')
                """;

        @Override
        public Set<String> kinds() {
            return Set.of("testVault");
        }

        @Override
        public String add(String kind, String sub) {
            return read(ID, sub);
        }

        @Override
        public List<StoredRow> rowsOf(String sub) {
            return List.of(new StoredRow("vault.vault", "", Map.of("row", read(ROW, sub))));
        }

        private String read(String statement, String sub) {
            return connection
                    .asUser(sub, tx -> tx.one(statement, Binder.NONE, row -> row.getString(1)))
                    .orElse("");
        }
    }

    private OneConnection connection;
    private IsolationUsers users;

    @BeforeEach
    void logIn() throws Exception {
        connection = new OneConnection();
        users = new IsolationUsers(new Vaults(connection));
    }

    @AfterEach
    void deleteTheUsers() {
        users.close();
        connection.close();
    }

    @Test
    void theDatabaseStopsADaoWithoutItsFilter() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String id : ENTRIES.keySet()) {
            problems.addAll(problems(id));
        }

        assertEquals(List.of(), problems);
    }

    @ParameterizedTest
    @CsvSource({
        "testPlantedVaultGet, B sends the ID of A and gets 200",
        "testPlantedVaultGet, no-vault sends the ID of A and gets 200",
        "testPlantedVaultChange, B changed a record of A",
        "testPlantedVaultList, the answer for B holds a text of A"
    })
    void withoutTheWallOfTheDatabaseTheDaoIsFound(String id, String problem) throws Exception {
        try (OpenWall _ = OpenWall.open()) {
            List<String> found = problems(id);

            assertTrue(
                    found.stream().anyMatch(text -> text.startsWith(id + ": " + problem)),
                    found::toString);
        }
    }

    /** So each of the two walls is enough alone. */
    @Test
    void theFilterOfADaoIsEnoughWithoutTheDatabase() throws Exception {
        try (OpenWall _ = OpenWall.open()) {
            assertEquals(List.of(), problems("testVaultGet"));
        }
    }

    private List<String> problems(String id) throws Exception {
        return IsolationAttack.problems(users, ApiOperation.all().get(id), ENTRIES.get(id));
    }
}
