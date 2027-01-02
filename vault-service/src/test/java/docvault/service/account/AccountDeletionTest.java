package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.AccountPlaces.Content;
import docvault.service.content.EachRecord;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.AccountRound;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.dao.Planted;
import docvault.service.deletion.dao.Planted.Fault;
import docvault.service.document.UploadRows;
import docvault.service.ops.Features;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import docvault.service.storage.TestStorage;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.TestUnlock;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * T-DOC-13: two people log in at the real Keycloak, and each has a record of each kind and a file
 * in a real storage. One of them deletes the account, and the other one keeps everything
 * (docs/spec/02, section 14.2). AccountDeletionStopsTest has the stops.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class AccountDeletionTest {

    private static final String PATH = "/api/account/deletion";

    /** L07. */
    private static final int WAIT = 7 * 24 * 60;

    /** The line that the service wrote with the vault. */
    private static final String MADE =
            "SELECT action FROM audit.access_log WHERE action = 'VAULT_CREATED'";

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private static TestObjectStore server;

    private final OneConnection connection = new OneConnection();
    private final TestUsers users = TestUsers.withIdsOfKeycloak();

    @Inject AccountRound round;
    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject TestClock clock;

    private TestFlag flag;
    private S3ObjectStore files;
    private S3DeleteList list;

    /** A person with an open vault in one browser. */
    private record Person(TestBrowser browser, UUID document, AccountPlaces places) {}

    @BeforeAll
    static void start() {
        server = TestObjectStore.start();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    @BeforeEach
    void useTheRealStorage() {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        files = server.open(AccountPlaces.FILES);
        list = server.openList();
        storage.use(files, list);
    }

    @AfterEach
    void close() {
        storage.useTheMemory();
        files.close();
        list.close();
        flag.close();
        TestPlaces.free(vaults);
        users.close();
        connection.close();
    }

    @Test
    void withTheVaultCodeTheAccountGoesAtOnce() throws Exception {
        Person other = logIn("TEST-user-39");
        List<String> filesOfTheOther = AccountPlaces.bucket(server);
        Person leaving = logIn("TEST-user-40");
        Kept kept = new Kept(other);
        String check = TestUnlock.passedCheck(leaving.browser(), CheckPurpose.DELETE_ACCOUNT);

        assertEquals("RUNNING", ask(leaving, "X-Docvault-Check", check));
        runToTheEnd(leaving);

        assertGone(leaving);
        assertEquals(filesOfTheOther, AccountPlaces.bucket(server));
        kept.assertSame();
    }

    @Test
    void withoutAKeyTheAccountGoesAfterSevenDays() throws Exception {
        Person other = logIn("TEST-user-41");
        List<String> filesOfTheOther = AccountPlaces.bucket(server);
        Person leaving = logIn("TEST-user-42");
        Kept kept = new Kept(other);

        assertEquals("PLANNED", ask(leaving));
        letTheWaitPass(leaving);
        runToTheEnd(leaving);

        assertGone(leaving);
        assertEquals(filesOfTheOther, AccountPlaces.bucket(server));
        kept.assertSame();
    }

    @Test
    void afterACancelThePersonKeepsEverything() throws Exception {
        Person other = logIn("TEST-user-43");
        Person staying = logIn("TEST-user-44");
        Kept kept = new Kept(other);
        Map<String, List<String>> records = opened(staying);

        assertEquals("PLANNED", ask(staying));
        HttpResponse<String> answer =
                staying.browser().send("DELETE", PATH, "", headers().toArray(String[]::new));
        assertEquals(200, answer.statusCode(), answer::body);
        letTheWaitPass(staying);
        Kept afterTheCancel = new Kept(staying);
        runToTheEnd(staying);

        afterTheCancel.assertSame();
        assertEquals(records, opened(staying));
        kept.assertSame();
    }

    /** Each of them must be red. */
    @ParameterizedTest
    @EnumSource(
            value = Fault.class,
            names = {"THE_CANCEL_COMES_BACK", "A_ROW_OF_THE_OTHER_USER"})
    void aPlantedFaultIsFound(Fault fault) throws Exception {
        boolean isCancel = fault == Fault.THE_CANCEL_COMES_BACK;
        Person other = logIn(isCancel ? "TEST-user-45" : "TEST-user-47");
        Person person = logIn(isCancel ? "TEST-user-46" : "TEST-user-48");
        users.asUser(
                other.places().sub(),
                tx ->
                        tx.update(
                                """
                                INSERT INTO vault.idempotency_key
                                  (sub, key_hash, route, body_check, record_id, expires_at)
                                VALUES (current_setting('docvault.sub'), sha256('TEST-key'),
                                        'POST /api/test', sha256('TEST-body'), gen_random_uuid(),
                                        now() + interval '1 day')
                                """,
                                _ -> {}));
        Kept kept = new Kept(other);
        Planted.plant(fault, other.places().sub());
        try {
            assertEquals("PLANNED", ask(person));
            if (isCancel) {
                person.browser().send("DELETE", PATH, "", headers().toArray(String[]::new));
            }
            letTheWaitPass(person);
            Kept cancelled = isCancel ? new Kept(person) : kept;
            runToTheEnd(person);
            cancelled.assertSame();
        } finally {
            Planted.plant(Fault.NONE, "");
        }
    }

    /** It must be red. */
    @Test
    void theVaultIdInTheLogIsFound() throws Exception {
        Planted.plant(Fault.THE_VAULT_ID_IN_THE_LOG, "");
        try {
            Person person = logIn("TEST-user-49");
            assertEquals("PLANNED", ask(person));
            letTheWaitPass(person);
            runToTheEnd(person);
            assertGone(person);
        } finally {
            Planted.plant(Fault.NONE, "");
        }
    }

    private Person logIn(String name) throws Exception {
        KeycloakBrowser atKeycloak = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        String key = ConfigProvider.getConfig().getValue(TestKeycloak.KEY, String.class);
        assertTrue(atKeycloak.send(Map.of("otp", OneTimeCode.of(key, 0))));
        TestBrowser browser = atKeycloak.atTheApp();
        browser.me();
        String sub = new JsonArray(TestBrowser.okay(browser.get("/api/test/login"))).getString(0);
        users.addKnown(sub);
        TestUnlock.makeVault(browser);
        users.activateVault(sub);
        TestUnlock.open(users, sub, browser);
        UUID document = users.asUser(sub, tx -> EachRecord.add(tx, files));
        AccountPlaces places = new AccountPlaces(connection, server, new KeycloakAdmin(), sub);
        Person person = new Person(browser, document, places);
        assertEquals(users.asUser(sub, EachRecord::kinds), opened(person).keySet());
        assertEquals(1, places.versions().size());
        assertEquals(List.of("VAULT_CREATED"), places.texts(MADE));
        assertTrue(places.linkedTables().contains("vault.vault"));
        return person;
    }

    private Map<String, List<String>> opened(Person person) {
        return users.asUser(person.places().sub(), EachRecord::opened);
    }

    /** The state of the deletion after the request. */
    private static String ask(Person person, String... check) throws Exception {
        List<String> headers = headers();
        headers.addAll(List.of("Idempotency-Key", UUID.randomUUID().toString()));
        headers.addAll(List.of(check));
        HttpResponse<String> answer =
                person.browser().send("POST", PATH, "{}", headers.toArray(String[]::new));
        assertEquals(202, answer.statusCode(), answer::body);
        return new JsonObject(answer.body()).getJsonObject("deletion").getString("state");
    }

    private static List<String> headers() {
        return new ArrayList<>(
                List.of(
                        "X-Docvault-Request",
                        "1",
                        "Origin",
                        "https://localhost:8443",
                        "Content-Type",
                        "application/json"));
    }

    private void letTheWaitPass(Person person) {
        int tasks = users.asUser(person.places().sub(), tx -> DeletionRound.letPass(tx, WAIT));
        assertEquals(1, tasks);
    }

    private void runToTheEnd(Person person) {
        round.runToTheEnd(person.places().sub());
        round.runToTheEnd(person.places().sub());
        clock.skip(Duration.ofMinutes(10));
        round.runToTheEnd(person.places().sub());
    }

    /** What stays on purpose is named here, and it has its end in docs/spec/02, section 14.2. */
    private void assertGone(Person person) throws Exception {
        AccountPlaces places = person.places();
        assertEquals(Set.of(), places.linkedTables(), "a row names the user or the vault");
        assertEquals(AccountPlaces.LOG, places.tables());
        assertEquals(List.of(), places.versions());
        assertFalse(places.hasLogin());
        List<JsonObject> entries = places.entries("");
        assertEquals(1, entries.size(), "the entry stays for 40 days");
        assertEquals(Set.of("vaultId", "sub", "targetType", "at"), entries.getFirst().fieldNames());
        assertTrue(places.loginEvents() > 0, "the login events of Keycloak stay for 30 days");
    }

    /** An account that nobody deletes, as it was. */
    private final class Kept {

        private final Person person;
        private final Content before;
        private final Map<String, List<String>> records;

        Kept(Person person) {
            this.person = person;
            this.before = person.places().content();
            this.records = opened(person);
        }

        /** First the bytes, because a new session of the person adds rows. */
        void assertSame() throws Exception {
            AccountPlaces places = person.places();
            assertEquals("", before.changes(places.content()));
            assertEquals(records, opened(person));
            assertEquals(List.of(), places.entries(""));
            assertTrue(places.hasLogin());
            TestUnlock.unlock(person.browser());
            HttpResponse<byte[]> file =
                    person.browser().download("/api/documents/" + person.document() + "/content");
            assertEquals(200, file.statusCode());
            assertArrayEquals(UploadRows.CONTENT.getBytes(StandardCharsets.US_ASCII), file.body());
        }
    }
}
