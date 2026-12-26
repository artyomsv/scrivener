package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.vault.TestKeys;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** T-ISO-01 needs a comparison that sees each change of a row, and nothing else. */
@Covers("NFR-14")
class AllRowsTest {

    private static final String CHECKS = "session.unlock_check";

    /** The IDs of the checks in the order in which they are stored. */
    private static final String PLACES =
            "SELECT string_agg(id::text, ' ' ORDER BY ctid) FROM session.unlock_check";

    private static final String FIRST =
            " WHERE ctid = (SELECT min(ctid) FROM session.unlock_check)";

    private OneConnection connection;
    private TestUsers users;
    private String a;
    private String b;
    private List<StoredRow> before;

    @BeforeEach
    void addTwoUsersWithTwoChecksEach() {
        connection = new OneConnection();
        users = new TestUsers();
        a = userWithChecks();
        b = userWithChecks();
        before = AllRows.of(connection, a);
    }

    @AfterEach
    void deleteTheUsers() {
        users.close();
        connection.close();
    }

    private String userWithChecks() {
        String sub = users.add();
        users.addRow(sub);
        users.addVault(sub, "ACTIVE");
        for (int number = 0; number < 2; number++) {
            connection.asUser(sub, tx -> TestKeys.startUnlock(tx, "TEST-sid"));
        }
        return sub;
    }

    /** PostgreSQL moves a row with each UPDATE, and it can also read a table in another way. */
    @Test
    void aMovedRowIsNoChange() {
        String places = places();

        // A free place can stand before the other row, so one step is not always enough.
        for (int step = 0; step < 200 && places.equals(places()); step++) {
            change("UPDATE session.unlock_check SET state = state" + FIRST);
        }

        assertNotEquals(places, places(), "the row did not move");
        assertEquals("", changes());
    }

    @Test
    void aChangedRowIsNamedWithItsColumns() {
        change("UPDATE session.unlock_check SET state = 'EXPIRED', ended_at = now()" + FIRST);

        assertEquals(CHECKS + ": 1 of 2 rows changed in ended_at, state", changes());
    }

    @Test
    void aRowThatWentOrCameIsNamed() {
        change("DELETE FROM session.unlock_check" + FIRST);

        assertEquals(CHECKS + ": 1 of 2 rows went", changes());
        assertEquals(
                CHECKS + ": 1 of 2 rows came",
                StoredRow.changes(AllRows.of(connection, a), before));
    }

    /** The number of all rows stays the same, but each of the two users sees it. */
    @Test
    void aRowThatMovesToAnotherUserIsNamedForBoth() throws Exception {
        List<StoredRow> beforeOfB = AllRows.of(connection, b);

        TestDatabase.shared()
                .asSuperuser(
                        "UPDATE session.unlock_check SET sub = '%s' WHERE id = '%s'"
                                .formatted(b, places().split(" ", 2)[0]));

        assertEquals(CHECKS + ": 1 of 2 rows went", changes());
        assertEquals(
                CHECKS + ": 1 of 3 rows came",
                StoredRow.changes(beforeOfB, AllRows.of(connection, b)));
    }

    private String changes() {
        return StoredRow.changes(before, AllRows.of(connection, a));
    }

    private void change(String sql) {
        int changed = connection.asUser(a, tx -> tx.update(sql, Binder.NONE));
        assertEquals(1, changed);
    }

    private String places() {
        return connection
                .asUser(a, tx -> tx.one(PLACES, Binder.NONE, row -> row.getString(1)))
                .orElseThrow();
    }
}
