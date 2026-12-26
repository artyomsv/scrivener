package docvault.service.vault;

import static docvault.service.vault.VaultCall.logIn;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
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
import org.junit.jupiter.api.Test;

/** Two browsers of one user send POST /api/vault/methods, each with its own key. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-04"})
class NewMethodsAtTheSameTimeTest {

    private static final int ROUNDS = 10;
    private static final String NEW_METHODS =
            "SELECT id::text FROM vault.unlock_method WHERE state = 'UNTESTED'";
    private static final String METHODS = "SELECT id::text FROM vault.unlock_method";

    private static TestUsers users;
    private static OneConnection connection;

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

    /** The second request waits. Then it removes the method that the first one has added. */
    @Test
    void twoReplacementsLeaveOneNewMethod() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String sub = users.add();
            List<TestBrowser> browsers = browsersInTheSetUp(sub);
            MethodId active =
                    connection.asUser(
                            sub,
                            tx -> TestMethods.add(tx, MethodKind.VAULT_CODE, MethodState.ACTIVE));

            List<String> added =
                    send(
                                    browsers,
                                    new JsonObject()
                                            .put("kind", "VAULT_CODE")
                                            .put("replaces", active.value().toString()))
                            .stream()
                            .map(answer -> made(answer).getString("id"))
                            .toList();

            assertEquals(2, rows(sub, METHODS).size());
            List<String> left = rows(sub, NEW_METHODS);
            assertEquals(1, left.size());
            assertTrue(added.containsAll(left));
        }
    }

    @Test
    void ofTwoFirstMethodsOnlyOneComesIn() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String sub = users.add();
            List<TestBrowser> browsers = browsersInTheSetUp(sub);

            List<Integer> answers =
                    send(browsers, new JsonObject().put("kind", "RECOVERY_KEY")).stream()
                            .map(HttpResponse::statusCode)
                            .sorted()
                            .toList();

            assertEquals(List.of(201, 409), answers);
            assertEquals(1, rows(sub, METHODS).size());
        }
    }

    private static List<TestBrowser> browsersInTheSetUp(String sub) throws Exception {
        List<TestBrowser> browsers = List.of(logIn(sub), logIn(sub));
        browsers.getFirst().me();
        users.addVault(sub, "SETUP");
        return browsers;
    }

    private static List<HttpResponse<String>> send(List<TestBrowser> browsers, JsonObject body)
            throws Exception {
        CyclicBarrier start = new CyclicBarrier(browsers.size());
        try (ExecutorService threads = Executors.newFixedThreadPool(browsers.size())) {
            List<Future<HttpResponse<String>>> running = new ArrayList<>();
            for (TestBrowser one : browsers) {
                running.add(
                        threads.submit(() -> {
                            start.await(30, TimeUnit.SECONDS);
                            String key = UUID.randomUUID().toString();
                            return postTo(one, "/api/vault/methods", body.encode(), key);
                        }));
            }
            List<HttpResponse<String>> answers = new ArrayList<>();
            for (Future<HttpResponse<String>> answer : running) {
                answers.add(answer.get());
            }
            return answers;
        }
    }

    private static List<String> rows(String user, String sql) {
        return connection.asUser(user, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
