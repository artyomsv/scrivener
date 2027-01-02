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
import docvault.service.deletion.AccountRound;
import docvault.service.document.DocumentRows;
import docvault.service.document.UploadRows;
import docvault.service.export.ExportPlans;
import docvault.service.export.TestExports;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.session.dao.TestSession;
import docvault.service.storage.MemoryStore;
import docvault.service.storage.ObjectName;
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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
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

    /** As the request of the user writes it, due now. */
    private static final String DELETE_ACCOUNT =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, state)
            SELECT gen_random_uuid(), owner_sub, id, 'ACCOUNT', 'RUNNING' FROM vault.vault
            """;

    private static final String KEYS =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.data_key),
                             (SELECT count(*) FROM vault.unlock_method),
                             (SELECT count(*) FROM session.vault_session))
            """;

    /** The kinds of records that the product has. */
    private record Rows(OneConnection connection, MemoryStore store, ExportPlans plans)
            implements Records {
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
                    "storedDocument",
                    "export");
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
                case "export" -> TestExports.add(plans, sub, List.of(storedUpload(sub))).toString();
                case "person" -> connection.asUser(sub, TestPersons::add).toString();
                default -> connection.asUser(sub, TestMethods::replaceTheCode).value().toString();
            };
        }

        private UUID storedUpload(String sub) {
            return connection.asUser(sub, tx -> DocumentRows.addWithFile(tx, store)).upload();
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
    @Inject AccountRound round;
    @Inject ExportPlans plans;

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
                IsolationUsers users =
                        new IsolationUsers(new Rows(connection, storage.memory, plans))) {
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

    /** All steps that exist (docs/spec/02, section 14.2): keys, files and rows. */
    @Test
    void theDeletionOfAnAccountLeavesTheRowsAndFilesOfOthers() {
        try (OneConnection connection = new OneConnection();
                TestUsers users = new TestUsers()) {
            Rows rows = new Rows(connection, storage.memory, plans);
            String a = users.add();
            String b = users.add();
            for (String user : List.of(a, b)) {
                users.addRow(user);
                users.addVault(user, "ACTIVE");
                for (String kind : List.of("check", "session", "period", "storedDocument")) {
                    rows.add(kind, user);
                }
            }
            List<StoredRow> ofA = rows.rowsOf(a);
            Set<ObjectName> filesOfB = files(connection, b);
            Map<ObjectName, String> before = digests();
            assertEquals(1, filesOfB.size());
            int tasks = connection.asUser(b, tx -> tx.update(DELETE_ACCOUNT, s -> {}));
            assertEquals(1, tasks);

            round.run(b);

            assertEquals(ofA, rows.rowsOf(a));
            before.keySet().removeAll(filesOfB);
            assertEquals(before, digests());
            assertEquals(
                    Set.of("audit.access_log", "vault.app_user", "vault.deletion_task"),
                    rows.rowsOf(b).stream().map(StoredRow::table).collect(Collectors.toSet()));
            assertEquals(
                    List.of("0 0 0"),
                    connection.asUser(b, tx -> tx.list(KEYS, s -> {}, row -> row.getString(1))));
        }
    }

    private static Set<ObjectName> files(OneConnection connection, String sub) {
        return Set.copyOf(
                connection.asUser(
                        sub,
                        tx ->
                                tx.list(
                                        "SELECT object_name FROM vault.stored_object",
                                        s -> {},
                                        row -> new ObjectName(row.getObject(1, UUID.class)))));
    }

    /** Each file of the storage, with a digest of its bytes. */
    private Map<ObjectName, String> digests() {
        Map<ObjectName, String> digests = new HashMap<>();
        storage.memory.files.forEach(
                (name, bytes) -> digests.put(name, HexFormat.of().formatHex(digest(bytes))));
        return digests;
    }

    private static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Else a changed row of A would not be seen after the attacks. */
    @Test
    void theRowsOfAUserShowEachChange() {
        try (OneConnection connection = new OneConnection();
                TestUsers users = new TestUsers()) {
            Rows rows = new Rows(connection, storage.memory, plans);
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
