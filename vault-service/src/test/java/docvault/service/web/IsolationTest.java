package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestKeys;
import docvault.service.vault.TestMethods;
import docvault.service.web.IsolationList.Entry;
import docvault.service.web.IsolationUsers.Records;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T-ISO-01 and T-ISO-03: each route is attacked by other users, also by an operator and an editor,
 * with a real login and the real database. The file isolation.yaml says how. IsolationFrameTest and
 * IsolationDaoTest show that a fault is found.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-10", "NFR-11", "NFR-14"})
class IsolationTest {

    /** The kinds of records that the product has. */
    private record Rows(OneConnection connection) implements Records {
        @Override
        public Set<String> kinds() {
            return Set.of("method", "check", "newKey");
        }

        @Override
        public String add(String kind, String sub) {
            if (!kinds().contains(kind)) {
                throw new IllegalArgumentException("No test makes a record of the kind " + kind);
            }
            return switch (kind) {
                case "check" ->
                        connection
                                .asUser(sub, tx -> TestKeys.startUnlock(tx, IsolationUsers.SID))
                                .toString();
                case "newKey" ->
                        connection.asUser(sub, TestMethods::startTheSetUp).value().toString();
                default -> connection.asUser(sub, TestMethods::replaceTheCode).value().toString();
            };
        }

        @Override
        public List<String> rowsOf(String sub) {
            return AllRows.of(connection, sub);
        }
    }

    /** The IDs of the checks in the order in which they are stored. */
    private static final String PLACES =
            "SELECT string_agg(id::text, ' ' ORDER BY ctid) FROM session.unlock_check";

    private static Map<String, ApiOperation> all;
    private static List<ApiOperation> operations;
    private static Map<String, Entry> entries;

    @Inject NeededStates states;
    @Inject TestClock clock;
    @Inject OpenVaults vaults;

    @BeforeAll
    static void readTheFiles() throws IOException {
        all = ApiOperation.all();
        operations = all.values().stream().filter(ApiOperation::isOfTheProduct).toList();
        entries = IsolationList.ofTheProduct();
    }

    /** Else the tests after this one find no place. */
    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** The public port answers only on the paths of the list "Route". */
    @Test
    void theFileHasEachRouteThatAnswers() {
        Set<String> inTheFile = new TreeSet<>();
        for (ApiOperation operation : operations) {
            inTheFile.add(
                    operation.method() + " " + operation.path() + " needs " + operation.needs());
        }

        assertEquals(
                registered(Arrays.stream(Route.values()).map(Route::toString).toList()), inTheFile);
    }

    /** The counterpart: a method that is not in the file is seen in the running service. */
    @Test
    void aRouteThatHidesFromTheFileIsSeen() {
        assertEquals(
                Set.of("GET /api/test-isolation/hidden needs L"),
                registered(List.of("/api/test-isolation/hidden")));
        assertNull(all.get("testHidden"));
        assertEquals("GET", all.get("testRecordGet").method());
    }

    private Set<String> registered(List<String> paths) {
        Set<String> registered = new TreeSet<>();
        for (String path : paths) {
            states.of(path)
                    .forEach((method, state) ->
                            registered.add(method + " " + path + " needs " + state));
        }
        return registered;
    }

    @Test
    void eachRouteHasOneEntryAndEachEntryARoute() {
        assertEquals(List.of(), IsolationList.problems(operations, entries));
    }

    @Test
    void aRouteWithoutAnEntryAndAnEntryWithoutARouteAreFound() {
        Map<String, Entry> changed = new TreeMap<>(entries);
        changed.put("testGone", changed.remove("meGet"));

        assertEquals(
                List.of(
                        "meGet has no entry in isolation.yaml",
                        "testGone is in isolation.yaml, but no route has this ID"),
                IsolationList.problems(operations, changed));
    }

    @Test
    void noRouteGivesSomethingOfAnotherUser() throws Exception {
        List<String> problems = new ArrayList<>();
        try (OneConnection connection = new OneConnection();
                IsolationUsers users = new IsolationUsers(new Rows(connection))) {
            for (ApiOperation operation : operations) {
                // Else B is refused after 60 requests, because it sends too many (L24).
                clock.skip(Duration.ofSeconds(UserRates.PEAK_SECONDS));
                users.renewTheUserWithoutAVault();
                problems.addAll(
                        IsolationAttack.problems(users, operation, entries.get(operation.id())));
            }
        }

        assertEquals(List.of(), problems);
    }

    /** Else a changed row of A would not be seen after the attacks. */
    @Test
    void theRowsOfAUserShowEachChange() {
        try (OneConnection connection = new OneConnection();
                TestUsers users = new TestUsers()) {
            Rows rows = new Rows(connection);
            String a = users.add();
            String b = users.add();
            List<String> nothing = rows.rowsOf(a);

            users.addRow(a);
            List<String> before = rows.rowsOf(a);
            users.addRow(b);

            assertNotEquals(nothing, before);
            assertEquals(before, rows.rowsOf(a));
            users.addVault(a, "SETUP");
            List<String> withVault = rows.rowsOf(a);
            assertNotEquals(before, withVault);

            users.addLogLine(b);
            assertEquals(withVault, rows.rowsOf(a));
            users.addLogLine(a);
            assertNotEquals(withVault, rows.rowsOf(a));
        }
    }

    /** PostgreSQL moves a row with each UPDATE. After it, the same rows come in another order. */
    @Test
    void aMovedRowIsNoChangeAndAChangedRowIsNamed() {
        try (OneConnection connection = new OneConnection();
                TestUsers users = new TestUsers()) {
            Rows rows = new Rows(connection);
            String a = users.add();
            users.addRow(a);
            users.addVault(a, "ACTIVE");
            rows.add("check", a);
            rows.add("check", a);
            List<String> before = rows.rowsOf(a);
            String places = ask(connection, a, PLACES);

            // A free place can stand before the other row, so one step is not always enough.
            for (int step = 0; step < 200 && places.equals(ask(connection, a, PLACES)); step++) {
                change(connection, a, "state = state");
            }

            assertNotEquals(places, ask(connection, a, PLACES), "the row did not move");
            assertEquals("", RowChanges.between(before, rows.rowsOf(a)));
            assertEquals(before, rows.rowsOf(a));

            change(connection, a, "state = 'EXPIRED', ended_at = now()");
            String changes = RowChanges.between(before, rows.rowsOf(a));
            String wanted =
                    "session.unlock_check \\(row [12] of 2 is gone, row [12] of 2 is new\\)";
            assertTrue(changes.matches(wanted), changes);
        }
    }

    private static void change(OneConnection connection, String sub, String values) {
        String first = "(SELECT min(ctid) FROM session.unlock_check)";
        String sql = "UPDATE session.unlock_check SET " + values + " WHERE ctid = " + first;
        int changed = connection.asUser(sub, tx -> tx.update(sql, Binder.NONE));
        assertEquals(1, changed);
    }

    private static String ask(OneConnection connection, String sub, String sql) {
        return connection
                .asUser(sub, tx -> tx.one(sql, Binder.NONE, row -> row.getString(1)))
                .orElseThrow();
    }
}
