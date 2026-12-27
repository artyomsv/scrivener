package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredRow;
import docvault.service.document.DocumentRows;
import docvault.service.document.UploadRows;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.session.dao.TestSession;
import docvault.service.storage.MemoryStore;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestKeys;
import docvault.service.vault.TestMethods;
import docvault.service.vault.TestPersons;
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
import org.junit.jupiter.api.BeforeEach;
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
    private record Rows(OneConnection connection, MemoryStore store) implements Records {
        @Override
        public Set<String> kinds() {
            return Set.of(
                    "method",
                    "check",
                    "newKey",
                    "session",
                    "period",
                    "filing",
                    "person",
                    "upload",
                    "document",
                    "storedDocument");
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
                case "session" -> connection.asUser(sub, TestSession::add).toString();
                case "period" -> connection.asUser(sub, TestPeriods::add).value().toString();
                case "filing" -> connection.asUser(sub, TestPeriods::addFiling).value().toString();
                case "upload" -> connection.asUser(sub, UploadRows::announce).toString();
                case "document" -> connection.asUser(sub, DocumentRows::add).document().toString();
                case "storedDocument" ->
                        connection
                                .asUser(sub, tx -> DocumentRows.addWithFile(tx, store))
                                .document()
                                .toString();
                case "person" -> connection.asUser(sub, TestPersons::add).toString();
                default -> connection.asUser(sub, TestMethods::replaceTheCode).value().toString();
            };
        }

        @Override
        public List<StoredRow> rowsOf(String sub) {
            return AllRows.of(connection, sub);
        }
    }

    private static Map<String, ApiOperation> all;
    private static List<ApiOperation> operations;
    private static Map<String, Entry> entries;

    @Inject NeededStates states;
    @Inject TestClock clock;
    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private TestFlag deletion;

    @BeforeAll
    static void readTheFiles() throws IOException {
        all = ApiOperation.all();
        operations = all.values().stream().filter(ApiOperation::isOfTheProduct).toList();
        entries = IsolationList.ofTheProduct();
    }

    @BeforeEach
    void turnTheFlagsOn() {
        deletion = TestFlag.on(Features.ACCOUNT_DELETION);
    }

    /** Else the tests after this one find no place. */
    @AfterEach
    void closeTheVaults() {
        deletion.close();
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
                IsolationUsers users = new IsolationUsers(new Rows(connection, storage.memory))) {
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
            Rows rows = new Rows(connection, storage.memory);
            String a = users.add();
            String b = users.add();
            List<StoredRow> nothing = rows.rowsOf(a);

            users.addRow(a);
            List<StoredRow> before = rows.rowsOf(a);
            users.addRow(b);

            assertNotEquals(nothing, before);
            assertEquals(before, rows.rowsOf(a));
            users.addVault(a, "SETUP");
            List<StoredRow> withVault = rows.rowsOf(a);
            assertNotEquals(before, withVault);

            users.addLogLine(b);
            assertEquals(withVault, rows.rowsOf(a));
            users.addLogLine(a);
            assertNotEquals(withVault, rows.rowsOf(a));
        }
    }
}
