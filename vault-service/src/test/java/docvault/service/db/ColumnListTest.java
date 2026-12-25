package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.Catalog.Column;
import docvault.service.db.SpecLists.Fields;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-11: the columns of the migrated database, columns.csv and the list of readable fields in
 * architecture.md, section 4.9, are the same. So a new readable column is always seen.
 */
@Covers({"NFR-01", "NFR-05"})
class ColumnListTest {

    private static final String HEAD = "table,column,class,row in 4.9,words in 4.9\n";
    private static final String GOOD_FILE =
            HEAD
                    + "vault.test,id,READABLE,\"TEST row, two\",ID\n"
                    + "vault.test,locked_text,LOCKED,\"TEST row, two\",Name\n";

    private static final List<Column> GOOD_COLUMNS =
            List.of(
                    new Column("vault.test", "id", "uuid"),
                    new Column("vault.test", "locked_text", "bytea"));

    private static final Map<String, Fields> GOOD_FIELDS =
            Map.of("TEST row, two", new Fields(Set.of("ID"), Set.of("Name")));

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    @Test
    void theThreeListsAreTheSame() throws SQLException {
        assertEquals(List.of(), faultsOfTheDatabase());
    }

    @Test
    void aNewColumnWithoutALineIsFound() throws SQLException {
        assertEquals(
                List.of("vault.app_user.test_note is not in columns.csv"),
                MigratedDatabase.whileChanged(
                        "ALTER TABLE vault.app_user ADD COLUMN test_note TEXT",
                        "ALTER TABLE vault.app_user DROP COLUMN test_note",
                        ColumnListTest::faultsOfTheDatabase));
    }

    /** A view can show a locked column under another name. */
    @Test
    void aNewViewIsFound() throws SQLException {
        assertEquals(
                List.of("vault.test_view.note is not in columns.csv"),
                MigratedDatabase.whileChanged(
                        "CREATE VIEW vault.test_view AS SELECT language AS note"
                                + " FROM vault.app_user",
                        "DROP VIEW vault.test_view",
                        ColumnListTest::faultsOfTheDatabase));
    }

    @Test
    void aLockedColumnOfTypeTextIsFound() throws SQLException {
        assertEquals(
                List.of("vault.vault.locked_content is LOCKED and has the type text"),
                MigratedDatabase.whileChanged(
                        changeLockedContent("TEXT USING NULL"),
                        changeLockedContent("BYTEA USING NULL"),
                        ColumnListTest::faultsOfTheDatabase));
    }

    @Test
    void wordsThatAreNotInTheArchitectureAreFound() {
        String name = "vault.test.id";

        assertEquals(List.of(), faults(GOOD_FILE));
        assertEquals(
                List.of(
                        name + ": 4.9 does not have these words: Name",
                        "4.9, row TEST row, two: no column for ID"),
                faults(GOOD_FILE.replace(",ID\n", ",Name\n")));
        assertEquals(
                List.of("vault.test.locked_text: 4.9 does not have these words: ID"),
                faults(GOOD_FILE.replace(",Name\n", ",ID\n")));
        assertEquals(
                List.of(name + ": 4.9 has no row TEST", "4.9, row TEST row, two: no column for ID"),
                faults(GOOD_FILE.replace("READABLE,\"TEST row, two\"", "READABLE,TEST")));
    }

    @Test
    void aWrongLineIsFound() {
        assertEquals(
                List.of("vault.test.id is in columns.csv twice"),
                faults(GOOD_FILE + "vault.test,id,READABLE,\"TEST row, two\",ID\n"));
        assertEquals(
                List.of("vault.test.old is in columns.csv and not in the database"),
                faults(GOOD_FILE + "vault.test,old,READABLE,\"TEST row, two\",ID\n"));
        assertEquals(
                List.of("vault.test.id has the unknown class PUBLIC"),
                faults(GOOD_FILE.replace("id,READABLE", "id,PUBLIC")));
        assertEquals(
                List.of(
                        "vault.test.locked_text: LOCKED needs locked_ or sealed_, and they need"
                                + " LOCKED",
                        "vault.test.locked_text: 4.9 does not have these words: Name"),
                faults(GOOD_FILE.replace("LOCKED", "READABLE")));
    }

    @Test
    void bytesWithoutAPrefixMustBeOnTheShortList() {
        assertEquals(List.of(), faults("key_hash", "bytea"));
        assertEquals(List.of(), faults("public_key", "bytea"));
        assertEquals(
                List.of("vault.test.photo has bytes and no prefix, and is not on the short list"),
                faults("photo", "bytea"));
        assertEquals(
                List.of("vault.test.photos has bytes and no prefix, and is not on the short list"),
                faults("photos", "bytea[]"));
    }

    /** The list of 4.9 names the sealed vault key of an unlock method in the cell "Readable". */
    @Test
    void aSealedColumnMayStandInBothCells() {
        String file = HEAD + "vault.test,sealed_key,LOCKED,TEST,%s\n";
        List<Column> columns = List.of(new Column("vault.test", "sealed_key", "bytea"));

        for (Fields fields :
                List.of(
                        new Fields(Set.of("sealed key"), Set.of()),
                        new Fields(Set.of(), Set.of("sealed key")))) {
            assertEquals(
                    List.of(),
                    ColumnList.faults(
                            columns, file.formatted("sealed key"), Map.of("TEST", fields)));
        }
    }

    private static String changeLockedContent(String type) {
        return "ALTER TABLE vault.vault ALTER COLUMN locked_content TYPE " + type;
    }

    private static List<String> faults(String file) {
        return ColumnList.faults(GOOD_COLUMNS, file, GOOD_FIELDS);
    }

    private static List<String> faults(String column, String type) {
        return ColumnList.faults(
                List.of(new Column("vault.test", column, type)),
                HEAD + "vault.test," + column + ",READABLE,TEST,ID\n",
                Map.of("TEST", new Fields(Set.of("ID"), Set.of())));
    }

    /** Flyway owns its table, and nothing of a user is in it. */
    private static List<String> faultsOfTheDatabase() throws SQLException {
        List<Column> columns =
                Catalog.columns().stream()
                        .filter(column -> !column.table().equals("ops.flyway_schema_history"))
                        .toList();
        return ColumnList.faults(columns, file(), SpecLists.fields());
    }

    private static String file() {
        try (InputStream file = ColumnListTest.class.getResourceAsStream("/columns.csv")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
