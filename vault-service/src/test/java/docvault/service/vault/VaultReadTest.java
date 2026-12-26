package docvault.service.vault;

import static docvault.service.vault.VaultCall.PATH;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.logIn;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static docvault.service.vault.VaultCall.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.db.Work;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What GET /api/vault shows, and what is in no answer and in no log. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-11", "NFR-10"})
class VaultReadTest {

    private static final String CREATED =
            "SELECT record_id::text FROM audit.access_log WHERE action = 'VAULT_CREATED'";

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

    /** The isolation case of both paths. */
    @Test
    void userBGetsAndChangesNothingOfUserA() throws Exception {
        JsonObject vaultOfA = made(postBy(browser, "{}"));
        String b = users.add();
        TestBrowser browserOfB = logIn(b);
        browserOfB.me();

        assertRefused(404, "not_found", browserOfB.get(PATH, "sub", sub, "X-User", sub));
        JsonObject vaultOfB = made(postBy(browserOfB, "{}"));

        assertNotEquals(vaultOfA.getString("id"), vaultOfB.getString("id"));
        assertEquals(vaultOfB, read(browserOfB));
        assertEquals(vaultOfA, read(browser));
        assertEquals(List.of(vaultOfA.getString("id")), createdBy(sub));
        assertEquals(List.of(vaultOfB.getString("id")), createdBy(b));
    }

    /** The locked label, the public key and the sealed vault key stay in the service. */
    @Test
    void aClosedVaultShowsItsMethodsWithoutLabels() throws Exception {
        made(postBy(browser, "{}"));
        List<MethodId> ids =
                List.of(new MethodId(UUID.randomUUID()), new MethodId(UUID.randomUUID()));
        assertTrue(succeeds(tx -> addMethods(tx, ids)));

        HttpResponse<String> answer = browser.get(PATH);

        assertFalse(answer.body().contains("CANARY-"), answer::body);
        JsonArray methods = new JsonObject(answer.body()).getJsonArray("methods");
        assertEquals(2, methods.size());
        JsonObject code = methodWith(ids.getFirst(), methods);
        JsonObject paper = methodWith(ids.getLast(), methods);
        assertEquals(Set.of("id", "kind", "state", "createdAt", "lastUsedAt"), code.fieldNames());
        assertEquals("VAULT_CODE ACTIVE", kindAndState(code));
        assertFalse(
                Instant.parse(code.getString("lastUsedAt"))
                        .isBefore(Instant.parse(code.getString("createdAt"))));
        assertEquals(Set.of("id", "kind", "state", "createdAt"), paper.fieldNames());
        assertEquals("RECOVERY_KEY UNTESTED", kindAndState(paper));
    }

    @Test
    void theNewestKeyChangeIsShown() throws Exception {
        made(postBy(browser, "{}"));
        KeyChangeDao changes = new KeyChangeDao();
        assertTrue(succeeds(tx -> startKeyChange(tx, changes)));

        JsonObject running = read(browser).getJsonObject("keyChange");

        Instant.parse((String) running.remove("startedAt"));
        assertEquals(
                new JsonObject(
                        """
                        {"kind": "RELOCK", "state": "RELOCKING", "doneRows": 2, "totalRows": 5}
                        """),
                running);

        assertTrue(succeeds(tx -> changes.finishRelock(tx, vaultIn(tx))));
        JsonObject done = read(browser).getJsonObject("keyChange");
        assertEquals("DONE", done.getString("state"));
        Instant.parse(done.getString("finishedAt"));
    }

    @Test
    void theUserIsInNoAnswerAndInNoLogLine() {
        List<String> answers = new ArrayList<>();

        List<JsonObject> lines =
                LogLines.ofRequests(() -> {
                    try {
                        answers.add(postBy(browser, "{}").body());
                        answers.add(postBy(browser, "{\"name\": \"CANARY-body\"}").body());
                        answers.add(postBy(browser, "{}").body());
                        answers.add(browser.get(PATH).body());
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                });

        String log = lines.toString();
        assertTrue(log.contains(PATH), log);
        for (String text : List.of(log, answers.toString())) {
            assertFalse(text.contains(sub), text);
            assertFalse(text.contains("CANARY-"), text);
        }
    }

    private boolean succeeds(Work<Boolean> work) {
        return connection.asUser(sub, work);
    }

    private static boolean addMethods(Tx tx, List<MethodId> ids) {
        UnlockMethodDao methods = new UnlockMethodDao();
        VaultRef vault = vaultIn(tx);
        MethodId code = ids.getFirst();
        methods.add(tx, vault, code, MethodKind.VAULT_CODE);
        methods.add(tx, vault, ids.getLast(), MethodKind.RECOVERY_KEY);
        byte[] closed = "CANARY-closed".getBytes(StandardCharsets.UTF_8);
        return methods.enrol(tx, vault, code, new byte[32], closed)
                && methods.activate(tx, vault, code)
                && methods.saveContent(tx, vault, code, closed)
                && methods.used(tx, vault, code);
    }

    private static boolean startKeyChange(Tx tx, KeyChangeDao changes) {
        changes.start(tx, vaultIn(tx), KeyChangeKind.RELOCK, 5);
        return changes.addDone(tx, vaultIn(tx), 2);
    }

    private static VaultRef vaultIn(Tx tx) {
        return new VaultDao().mine(tx).orElseThrow();
    }

    private static JsonObject methodWith(MethodId id, JsonArray methods) {
        return methods.stream()
                .map(JsonObject.class::cast)
                .filter(method -> method.getString("id").equals(id.value().toString()))
                .findFirst()
                .orElseThrow();
    }

    private static String kindAndState(JsonObject method) {
        return method.getString("kind") + " " + method.getString("state");
    }

    /** The vaults in the access log of this user. */
    private static List<String> createdBy(String user) {
        return connection.asUser(
                user, tx -> tx.list(CREATED, Binder.NONE, row -> row.getString("record_id")));
    }
}
