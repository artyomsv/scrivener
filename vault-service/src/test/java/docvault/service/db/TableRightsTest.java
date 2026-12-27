package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.db.TableRights.Right;
import java.sql.SQLException;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A planted right leaves the shared database as it was, so the order of the tests is free. */
class TableRightsTest {

    private static final String GRANT =
            "GRANT SELECT (locked_content) ON vault.vault TO docvault_worker";
    private static final Right READS_LOCKED =
            new Right("SELECT (locked_content) ON vault.vault", "docvault_worker", "");

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    /** The outer change stands for a migration that gives this right by mistake. */
    @Test
    void aRightThatWasThereStays() throws SQLException {
        Set<Right> before = TableRights.all();

        TableRights.whileChanged(
                GRANT,
                () -> {
                    Set<Right> real = TableRights.all();
                    assertTrue(real.contains(READS_LOCKED), real::toString);
                    assertTrue(TableRights.whileChanged(GRANT, TableRightsTest::canReadLocked));
                    assertEquals(real, TableRights.all());
                    return "";
                });

        assertEquals(before, TableRights.all());
    }

    @Test
    void aRightThatWasTakenComesBack() throws SQLException {
        Set<Right> before = TableRights.all();
        String revoke = "REVOKE SELECT (id) ON vault.vault FROM docvault_worker";
        Right id = new Right("SELECT (id) ON vault.vault", "docvault_worker", "");
        assertTrue(before.contains(id), before::toString);

        assertFalse(TableRights.whileChanged(revoke, () -> TableRights.all().contains(id)));

        assertEquals(before, TableRights.all());
    }

    /** To take the right on the table also takes the ones on its columns. */
    @Test
    void theRightsOnColumnsComeBack() throws SQLException {
        Set<Right> before = TableRights.all();
        assertTrue(
                before.stream().anyMatch(right -> right.text().startsWith("INSERT (action) ON ")),
                before::toString);

        TableRights.whileChanged("GRANT INSERT ON audit.access_log TO docvault_app", () -> "");

        assertEquals(before, TableRights.all());
    }

    private static boolean canReadLocked() throws SQLException {
        return TableRights.all().contains(READS_LOCKED);
    }
}
