package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.AccountPlaces.Content;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.Stops;
import docvault.service.db.UserRows;
import docvault.service.deletion.AccountTasks;
import docvault.service.deletion.DeletionProcesses;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.dao.Planted;
import docvault.service.deletion.dao.Planted.Fault;
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import docvault.service.storage.WatchedStorage;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * T-DOC-13: the process ends at each commit and at each request to S3 and Keycloak, and a new one
 * finishes the deletion of the account (docs/spec/10, section 9.1). After each end it is true what
 * the step in the database says. AccountDeletionTest has the whole way with the requests of a
 * person.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class AccountDeletionStopsTest {

    private enum Way {
        AT_ONCE,
        AFTER_THE_WAIT
    }

    /** L07. */
    private static final int WAIT = 7 * 24 * 60;

    /** In the order of part 02, section 14.2. An empty text is a task that is gone. */
    private static final List<String> STEPS =
            List.of("NEW", "LOCKED_OUT", "KEYS", "OBJECTS", "ROWS", "LOGIN", "");

    private static final String STEP =
            "SELECT step FROM vault.deletion_task WHERE target_type = 'ACCOUNT'";

    private static final String NOT_CLOSED =
            """
            SELECT 'app_user ' || state FROM vault.app_user WHERE state <> 'CLOSING'
            UNION ALL SELECT 'vault ' || state FROM vault.vault WHERE state <> 'CLOSING'
            """;

    /** All calls of one deletion with one file. The last round is the one after 10 minutes. */
    private static final List<String> CALLS =
            List.of(
                    "commit", // LOCKED_OUT
                    "commit", // KEYS
                    "commit", // may the entry be written?
                    "putObject",
                    "commit", // are the keys gone?
                    "commit", // the next files
                    "listObjectVersions",
                    "deleteObject",
                    "deleteObject", // the old version
                    "listObjectVersions", // is none left?
                    "commit", // their rows
                    "commit", // OBJECTS
                    "commit", // ROWS
                    "commit", // is it time for the login?
                    "Keycloak POST",
                    "Keycloak DELETE",
                    "commit", // LOGIN
                    "commit", // may the entry be written?
                    "putObject",
                    "commit", // are the keys gone?
                    "getObject",
                    "commit"); // the task goes

    private static TestObjectStore server;

    private final OneConnection connection = new OneConnection(4);
    private final TestUsers users = TestUsers.withIdsOfKeycloak();

    @Inject AccountTasks tasks;
    @Inject DeletionProcesses processes;

    private KeycloakAdmin keycloak;

    /** Nobody deletes this one. */
    private AccountPlaces other;

    private Content otherBefore;

    @BeforeAll
    static void start() {
        server = TestObjectStore.start();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    @BeforeEach
    void addTheOtherAccount() throws Exception {
        keycloak = new KeycloakAdmin();
        other = account();
        otherBefore = other.content();
    }

    @AfterEach
    void close() {
        users.close();
        connection.close();
    }

    @ParameterizedTest
    @EnumSource
    void aNewProcessFinishesWhatAStopLeft(Way way) throws Exception {
        List<String> stops = new ArrayList<>();
        String place = deleteWithAStop(way, 1);
        while (!place.isEmpty()) {
            stops.add(place);
            place = deleteWithAStop(way, stops.size() + 1);
        }

        assertEquals(
                CALLS.stream()
                        .flatMap(call -> Stream.of("before " + call, "after " + call))
                        .toList(),
                stops);
        assertEquals(List.of(), other.entries(""), "the delete list names the other account");
    }

    /** Each of them must be red. */
    @ParameterizedTest
    @EnumSource(
            value = Fault.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = {"NONE", "THE_CANCEL_COMES_BACK", "THE_VAULT_ID_IN_THE_LOG"})
    void aPlantedFaultIsFound(Fault fault) throws Exception {
        Planted.plant(fault, other.sub());
        Planted.file(other.files().getFirst());
        try {
            aNewProcessFinishesWhatAStopLeft(Way.AT_ONCE);
        } finally {
            Planted.plant(Fault.NONE, "");
        }
    }

    /** Gives the place of the stop, or an empty text when the work came to its end before it. */
    private String deleteWithAStop(Way way, int moment) throws Exception {
        List<String> others = AccountPlaces.bucket(server);
        AccountPlaces account = account();
        ask(way, account);
        String task = account.texts(STEP.replace("step", "id::text")).getFirst();
        Stops stops = Stops.at(moment);
        boolean isStopped = isStopped(account, stops);
        String place = way + ", stop " + moment + " " + stops.place();
        assertEquals(!stops.place().isEmpty(), isStopped, place + ": somebody caught the stop");
        assertEquals(List.of(), brokenPromises(account, task), place);
        assertEquals("", otherBefore.changes(other.content()), place);

        run(account, Stops.never());

        assertEquals(Set.of(), account.linkedTables(), place);
        assertEquals(AccountPlaces.LOG, account.tables(), place);
        assertEquals(1, account.entries(task).size(), place);
        assertEquals("login false", "login " + account.hasLogin(), place);
        assertEquals("", otherBefore.changes(other.content()), place);
        assertEquals(others, AccountPlaces.bucket(server), place);
        assertTrue(other.hasLogin(), place);
        return stops.place();
    }

    /** True when the process ended before its work was done. Nothing of it is left then. */
    private boolean isStopped(AccountPlaces account, Stops stops) {
        try {
            run(account, stops);
            return false;
        } catch (Stops.Stopped _) {
            return true;
        }
    }

    private void run(AccountPlaces account, Stops stops) {
        UnaryOperator<S3Client> watch = client -> stops.around(S3Client.class, client);
        try (S3ObjectStore files = WatchedStorage.files(server, AccountPlaces.FILES, watch);
                S3DeleteList list = WatchedStorage.list(server, watch)) {
            processes.start(connection, files, list, stops).runToTheEnd(account.sub());
        }
    }

    /** A login, one row in each table that the catalog names, and a file with an old version. */
    private AccountPlaces account() throws Exception {
        String sub = keycloak.addPerson();
        users.addKnown(sub);
        users.addRow(sub);
        users.addVault(sub, "ACTIVE");
        DeletionProcesses.leaveTheWrite(UserRows.add(connection, sub).upload());
        AccountPlaces account = new AccountPlaces(connection, server, keycloak, sub);
        for (String name : account.files()) {
            for (String version : List.of("TEST-old", "TEST-new")) {
                server.admin()
                        .putObject(
                                request -> request.bucket(AccountPlaces.FILES).key(name),
                                RequestBody.fromString(version + name));
            }
        }
        assertEquals(UserRows.tables(), account.tables());
        assertEquals(2, account.versions().size());
        assertTrue(account.hasLogin());
        return account;
    }

    /** As the request does it, but the sessions stay: to end them is a work of LOCKED_OUT too. */
    private void ask(Way way, AccountPlaces account) {
        connection.asUser(
                account.sub(),
                tx -> {
                    UUID id = UUID.randomUUID();
                    if (way == Way.AT_ONCE) {
                        tasks.start(tx, id, Optional.of(TestVaults.mine(tx).id()));
                    } else {
                        tasks.plan(tx, id, Optional.of(TestVaults.mine(tx).id()));
                        DeletionRound.letPass(tx, WAIT);
                    }
                    return tx.update("UPDATE vault.app_user SET state = 'CLOSING'", Binder.NONE);
                });
    }

    /** What the step of the task says, and what is not true. */
    private List<String> brokenPromises(AccountPlaces account, String task) throws Exception {
        int step = STEPS.indexOf(account.texts(STEP).stream().findFirst().orElse(""));
        Set<String> tables = new TreeSet<>(account.tables());
        boolean hasFile = !account.versions().isEmpty();
        List<String> broken = new ArrayList<>();
        if (step >= STEPS.indexOf("LOCKED_OUT")) {
            account.texts(NOT_CLOSED).forEach(row -> broken.add("not locked out: " + row));
            addTables(broken, "a session is left", tables, "session.");
        }
        if (step >= STEPS.indexOf("KEYS")) {
            addTables(broken, "a key is left", tables, "vault.data_key");
            addTables(broken, "a key is left", tables, "vault.old_vault_key");
            addTables(broken, "a key is left", tables, "vault.unlock_method");
        }
        if ((!hasFile || step > STEPS.indexOf("KEYS")) && account.entries(task).isEmpty()) {
            broken.add("something went without its entry in the delete list");
        }
        if (step >= STEPS.indexOf("OBJECTS")) {
            addTables(broken, "a file is left", tables, "vault.stored_object");
            if (hasFile) {
                broken.add("a file is left in S3");
            }
        }
        if (step >= STEPS.indexOf("ROWS")) {
            tables.removeAll(Set.of("vault.app_user", "vault.deletion_task"));
            tables.removeAll(AccountPlaces.LOG);
            addTables(broken, "a row is left", tables, "");
        }
        if (step >= STEPS.indexOf("LOGIN")) {
            account.texts("SELECT 'the user is left' FROM vault.app_user").forEach(broken::add);
            if (account.hasLogin()) {
                broken.add("the login is left");
            }
        } else if (step < STEPS.indexOf("ROWS") && !account.hasLogin()) {
            broken.add("the login went before the rows");
        }
        return broken;
    }

    private static void addTables(
            List<String> broken, String text, Set<String> tables, String start) {
        tables.stream()
                .filter(table -> table.startsWith(start))
                .forEach(table -> broken.add(text + ": " + table));
    }
}
