package docvault.service.vault;

import static docvault.service.vault.VaultCall.PATH;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.logIn;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static docvault.service.vault.VaultCall.read;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** POST /api/vault with a real login and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-11", "NFR-10"})
class VaultCreateTest {

    private static final int ROUNDS = 10;

    /** All rows of one user, each as a text. Row-level security hides the others. */
    private static final String VAULTS = "SELECT id::text || ' ' || state FROM vault.vault";

    private static final String KEYS = "SELECT record_id::text FROM vault.idempotency_key";

    private static final String LOG =
            """
            SELECT action || ' ' || record_id || ' ' || (session_id IS NULL)
              FROM audit.access_log ORDER BY id
            """;

    /** PostgreSQL writes the number of its transaction into each row. */
    private static final String TRANSACTIONS =
            """
            SELECT concat_ws(' ', v.xmin::text = l.xmin::text, v.xmin::text = k.xmin::text,
                             v.xmin::text = u.xmin::text)
              FROM vault.vault v, audit.access_log l, vault.idempotency_key k, vault.app_user u
            """;

    private static TestUsers users;
    private static OneConnection connection;

    private String sub;
    private TestBrowser browser;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
        connection = new OneConnection();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
        connection.close();
    }

    @BeforeEach
    void openTheBrowser() throws Exception {
        sub = users.add();
        browser = logIn(sub);
        browser.me();
    }

    @Test
    void theFirstRequestMakesAnEmptyVault() throws Exception {
        assertEquals("NO_VAULT", browser.me().getString("appState"));
        assertRefused(404, "not_found", browser.get(PATH));

        JsonObject vault = made(postBy(browser, "{}"));

        String id = vault.getString("id");
        JsonObject expected =
                new JsonObject()
                        .put("id", UUID.fromString(id).toString())
                        .put("state", "SETUP")
                        .put("version", 1)
                        .put("methods", new JsonArray());
        assertEquals(expected, vault);
        assertEquals(expected, read(browser));
        assertEquals("SETUP", browser.me().getString("appState"));
        assertEquals(List.of(id + " SETUP"), rows(VAULTS));
        assertEquals(List.of("VAULT_CREATED " + id + " true"), rows(LOG));
    }

    /** The user row is older, so the question can also say "no". */
    @Test
    void vaultLogLineAndKeyAreOneTransaction() throws Exception {
        made(postBy(browser, "{}"));

        assertEquals(List.of("t t f"), rows(TRANSACTIONS));
    }

    /** The set-up cannot start again yet, so "restart" also changes nothing. */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"restart\": true}"})
    void aSecondVaultIsRefused(String body) throws Exception {
        String id = made(postBy(browser, "{}")).getString("id");

        assertRefused(409, "vault_exists", postBy(browser, body));

        assertEquals(List.of(id + " SETUP"), rows(VAULTS));
        assertEquals(List.of(id), rows(KEYS));
        assertEquals(1, rows(LOG).size());
    }

    @Test
    void anActiveVaultIsNeverReplaced() throws Exception {
        users.addVault(sub, "ACTIVE");
        List<String> before = rows(VAULTS);

        assertRefused(409, "vault_exists", postBy(browser, "{\"restart\": true}"));

        assertEquals(before, rows(VAULTS));
        assertEquals("ACTIVE", read(browser).getString("state"));
        assertEquals("LOCKED", browser.me().getString("appState"));
    }

    @Test
    void aStartAgainWithoutAVaultMakesTheFirstOne() throws Exception {
        String id = made(postBy(browser, "{\"restart\": true}")).getString("id");

        assertEquals(List.of(id + " SETUP"), rows(VAULTS));
    }

    @Test
    void theSameKeyGivesTheSameVault() throws Exception {
        String key = UUID.randomUUID().toString();
        JsonObject first = made(postBy(browser, "{}", key));

        assertEquals(first, made(postBy(browser, "{}", key)));

        assertRefused(409, "idempotency_conflict", postBy(browser, "{\"restart\": true}", key));
        assertEquals(1, rows(VAULTS).size());
        assertEquals(1, rows(LOG).size());
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = ';',
            value = {
                "{\"restart\": false}; invalid_field",
                "{\"restart\": \"true\"}; malformed_request",
                "{\"name\": \"CANARY-name\"}; malformed_request",
                "''; malformed_request"
            })
    void aWrongBodyMakesNothing(String body, String code) throws Exception {
        assertRefused(400, code, postBy(browser, body));

        assertEquals(List.of(), rows(VAULTS));
        assertEquals(List.of(), rows(KEYS));
    }

    @Test
    void withoutAKeyThereIsNoVault() throws Exception {
        HttpResponse<String> answer =
                browser.send("POST", PATH, "{}", fromOurPage().toArray(String[]::new));

        assertRefused(400, "malformed_request", answer);
        assertEquals(List.of(), rows(VAULTS));
    }

    /** Only GET /api/me makes the user row. */
    @Test
    void withoutAUserRowTheLoginStartsAgain() throws Exception {
        String unknown = users.add();
        TestBrowser other = logIn(unknown);

        assertRefused(401, "login_required", postBy(other, "{}"));

        assertEquals(List.of(), rows(unknown, VAULTS));
        assertEquals(List.of(), rows(unknown, KEYS));
        assertEquals("NO_VAULT", other.me().getString("appState"));
        made(postBy(other, "{}"));
    }

    @Test
    void withoutALoginNobodyAnswers() throws Exception {
        TestBrowser nobody = TestBrowser.open();

        assertEquals(401, nobody.get(PATH).statusCode());
        assertEquals(401, postBy(nobody, "{}").statusCode());
    }

    /** Two browsers of one user, each with its own key. */
    @Test
    void twoRequestsAtTheSameTimeMakeOneVault() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                String user = users.add();
                List<TestBrowser> browsers = List.of(logIn(user), logIn(user));
                List<Future<HttpResponse<String>>> answers = new ArrayList<>();
                for (TestBrowser one : browsers) {
                    one.me();
                    answers.add(
                            threads.submit(() -> {
                                start.await(30, TimeUnit.SECONDS);
                                return postBy(one, "{}");
                            }));
                }

                List<HttpResponse<String>> sorted = new ArrayList<>();
                for (Future<HttpResponse<String>> answer : answers) {
                    int place = answer.get().statusCode() == 201 ? 0 : sorted.size();
                    sorted.add(place, answer.get());
                }

                String id = made(sorted.getFirst()).getString("id");
                assertRefused(409, "vault_exists", sorted.getLast());
                assertEquals(List.of(id + " SETUP"), rows(user, VAULTS));
                assertEquals(List.of("VAULT_CREATED " + id + " true"), rows(user, LOG));
            }
        }
    }

    private List<String> rows(String sql) {
        return rows(sub, sql);
    }

    private static List<String> rows(String user, String sql) {
        return connection.asUser(user, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
