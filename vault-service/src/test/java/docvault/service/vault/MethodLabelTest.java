package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The label of an unlock method, with a real login and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-04", "NFR-01"})
class MethodLabelTest {

    private static final String PATH = "/api/vault/methods";

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    /** The bytes as a text, in which a readable label would be seen. */
    private static final String CONTENTS =
            """
            SELECT encode(locked_content, 'escape') FROM vault.unlock_method
             WHERE locked_content IS NOT NULL
            """;

    private static final String KEY_VERSIONS =
            "SELECT version::text FROM vault.data_key WHERE record_type = 'unlock_method'";

    private static final String KEYS =
            """
            SELECT encode(locked_key, 'hex') FROM vault.data_key
             WHERE record_type = 'unlock_method'
            """;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void theLabelIsSeenOnlyWhileTheVaultIsOpen() throws Exception {
        User user = openVault();
        String code = idOf(user, CODE);

        JsonObject answer = changed(change(user, code, "  CANARY-label  "));

        assertEquals("CANARY-label", answer.getString("label"));
        assertEquals(answer, methodOf(user, CODE));
        assertFalse(methodOf(user, PAPER).containsKey("label"));

        assertEquals(204, user.browser.lock().statusCode());
        assertFalse(methodOf(user, CODE).containsKey("label"));
        assertRefused(423, "vault_locked", change(user, code, "CANARY-other"));

        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        assertEquals("CANARY-label", methodOf(user, CODE).getString("label"));
    }

    /** Another browser of the same user has no open vault, so it gets no label. */
    @Test
    void theLabelIsNotInAnotherBrowserOfTheUser() throws Exception {
        User user = openVault();
        changed(change(user, idOf(user, CODE), "CANARY-label"));

        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());

        assertFalse(VaultCall.read(other.browser()).encode().contains("CANARY-"));
    }

    @Test
    void theLabelIsReadableInNoRowAndNoLog() throws Exception {
        User user = openVault();
        String code = idOf(user, CODE);

        String log =
                LogLines.ofRequests(() ->
                                UnlockUsers.done(
                                        () -> changed(change(user, code, "CANARY-secret-label"))))
                        .toString();

        assertTrue(log.contains(PATH), log);
        assertFalse(log.contains("CANARY-secret"), log);
        List<String> contents = user.texts(CONTENTS);
        assertEquals(1, contents.size());
        assertFalse(contents.getFirst().contains("CANARY-"));
        assertFalse(AllRows.text().contains("CANARY-secret"));
    }

    @Test
    void eachChangeHasANewDataKeyAndTheOldOneIsGone() throws Exception {
        User user = openVault();
        String code = idOf(user, CODE);
        changed(change(user, code, "TEST-first"));
        List<String> first = user.texts(KEYS);
        assertEquals(List.of("1"), user.texts(KEY_VERSIONS));

        changed(change(user, code, "TEST-second"));

        assertEquals("TEST-second", methodOf(user, CODE).getString("label"));
        assertEquals(List.of("2"), user.texts(KEY_VERSIONS));
        assertNotEquals(first, user.texts(KEYS));
    }

    /** Without the lock on the row of the vault, both would add a key with the same version. */
    @RepeatedTest(5)
    void twoChangesAtTheSameTimeLeaveOneLabelAndOneKey() throws Exception {
        User user = openVault();
        String code = idOf(user, CODE);

        try (ExecutorService both = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> one = both.submit(() -> change(user, code, "TEST-one"));
            Future<HttpResponse<String>> two = both.submit(() -> change(user, code, "TEST-two"));
            changed(one.get());
            changed(two.get());
        }

        assertEquals(List.of("2"), user.texts(KEY_VERSIONS));
        assertTrue(
                List.of("TEST-one", "TEST-two").contains(methodOf(user, CODE).getString("label")));
    }

    @Test
    void onlyARecoveryKeyHasANumberAndItStays() throws Exception {
        User user = openVault();
        String paper = idOf(user, PAPER);

        assertEquals(1, changed(change(user, paper, "TEST-paper")).getInteger("keyNumber"));
        assertEquals(1, changed(change(user, paper, "TEST-safe")).getInteger("keyNumber"));
        assertEquals(1, methodOf(user, PAPER).getInteger("keyNumber"));

        JsonObject code = changed(change(user, idOf(user, CODE), "TEST-app"));
        assertFalse(code.containsKey("keyNumber"));
    }

    @Test
    void theMethodOfAnotherUserIsTheSameAsNone() throws Exception {
        User a = openVault();
        User b = openVault();

        for (String id : List.of(idOf(a, CODE), UUID.randomUUID().toString())) {
            assertRefused(404, "not_found", change(b, id, "CANARY-of-b"));
        }

        assertEquals(List.of(), a.texts(CONTENTS));
        assertEquals(List.of(), b.texts(KEYS));
    }

    @ParameterizedTest
    @CsvSource({"200, ", "201, too_long", "0, required"})
    void theLabelHasOneToTwoHundredCharacters(int length, String fault) throws Exception {
        User user = openVault();

        HttpResponse<String> answer = change(user, idOf(user, CODE), "a".repeat(length));

        if (fault == null) {
            assertEquals(length, changed(answer).getString("label").length());
            return;
        }
        assertRefused(400, "invalid_field", answer);
        assertEquals(
                new JsonArray().add(new JsonObject().put("name", "label").put("code", fault)),
                new JsonObject(answer.body()).getJsonArray("fields"));
        assertEquals(List.of(), user.texts(CONTENTS));
    }

    /** The set-up: the vault key exists after the first ENROL_METHOD. */
    @Test
    void aNewMethodTakesItsLabelAndAnUnfinishedOneItsKeyAlong() throws Exception {
        User user = users.addWithNewVault();
        String code = user.browser.addMethod(CODE);
        assertEquals(200, user.browser.enrol(CODE, code, TestKeys.CODE_KEY).statusCode());
        assertEquals("TEST-app", changed(change(user, code, "TEST-app")).getString("label"));

        String key = UUID.randomUUID().toString();
        JsonObject body = new JsonObject().put("kind", PAPER.name()).put("label", "TEST-paper");
        JsonObject paper = made(postTo(user.browser.browser(), PATH, body.encode(), key));
        assertEquals("TEST-paper", paper.getString("label"));
        assertEquals(1, paper.getInteger("keyNumber"));
        assertEquals(paper, made(postTo(user.browser.browser(), PATH, body.encode(), key)));
        assertEquals(2, user.texts(KEYS).size());

        JsonObject next =
                new JsonObject().put("kind", PAPER.name()).put("replaces", paper.getString("id"));
        made(postTo(user.browser.browser(), PATH, next.encode(), UUID.randomUUID().toString()));

        assertEquals(2, user.texts(KEYS).size());
        assertEquals(1, methodOf(user, PAPER).getInteger("keyNumber"));
        assertFalse(methodOf(user, PAPER).containsKey("label"));
        assertEquals("TEST-app", methodOf(user, CODE).getString("label"));
    }

    /** The first answer can be lost. The browser needs the ID to go on with the set-up. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                MethodContentTest.BROKEN_CONTENT,
                MethodContentTest.BROKEN_KEY,
                MethodContentTest.LOST_KEY
            })
    void aRepeatedRequestNamesTheDamage(String damage) throws Exception {
        User user = users.addWithNewVault();
        String code = user.browser.addMethod(CODE);
        assertEquals(200, user.browser.enrol(CODE, code, TestKeys.CODE_KEY).statusCode());
        String body = new JsonObject().put("kind", PAPER.name()).encode();
        String key = UUID.randomUUID().toString();
        JsonObject first = made(postTo(user.browser.browser(), PATH, body, key));
        user.change(damage.formatted(PAPER));

        JsonObject second = made(postTo(user.browser.browser(), PATH, body, key));

        assertEquals(first.getString("id"), second.getString("id"));
        assertEquals(true, second.getBoolean("contentDamaged"));
        assertFalse(second.containsKey("keyNumber"));
    }

    private static User openVault() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        return user;
    }

    private static HttpResponse<String> change(User user, String id, String label)
            throws IOException, InterruptedException {
        return user.browser
                .browser()
                .send(
                        "PATCH",
                        PATH + "/" + id,
                        new JsonObject().put("label", label).encode(),
                        fromOurPage().toArray(String[]::new));
    }

    private static JsonObject changed(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    private static String idOf(User user, MethodKind kind)
            throws IOException, InterruptedException {
        return methodOf(user, kind).getString("id");
    }

    private static JsonObject methodOf(User user, MethodKind kind)
            throws IOException, InterruptedException {
        return VaultCall.read(user.browser.browser()).getJsonArray("methods").stream()
                .map(JsonObject.class::cast)
                .filter(method -> kind.name().equals(method.getString("kind")))
                .findFirst()
                .orElseThrow();
    }
}
