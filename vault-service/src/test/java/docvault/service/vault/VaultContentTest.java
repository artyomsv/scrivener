package docvault.service.vault;

import static docvault.service.vault.VaultCall.PATH;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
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
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** The name and the persons of a vault, with a real login and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-13", "NFR-01"})
class VaultContentTest {

    private static final String ROW =
            "SELECT version || ' ' || encode(locked_content, 'hex') FROM vault.vault";

    private static final String KEYS =
            """
            SELECT version || ' ' || encode(locked_key, 'hex') FROM vault.data_key
             WHERE record_type = 'vault'
            """;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestPersonUses uses;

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
        uses.used.clear();
    }

    @Test
    void theContentIsSeenOnlyWhileTheVaultIsOpen() throws Exception {
        User user = openVault();
        JsonObject before = read(user);
        assertEquals(new JsonArray(), before.getJsonArray("persons"));
        assertFalse(before.containsKey("name"));

        JsonObject answer =
                changed(change(user, named(" CANARY-vault ").put("jurisdiction", "CH-ZH")));

        assertEquals("CANARY-vault", answer.getString("name"));
        assertEquals("CH-ZH", answer.getString("jurisdiction"));
        assertEquals(before.getInteger("version") + 1, answer.getInteger("version"));
        assertEquals(answer, read(user));

        assertEquals(204, user.browser.lock().statusCode());
        for (String field : List.of("name", "jurisdiction", "persons")) {
            assertFalse(read(user).containsKey(field), field);
        }
        assertRefused(423, "vault_locked", change(user, named("CANARY-other")));

        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        assertEquals("CANARY-vault", read(user).getString("name"));
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertFalse(VaultCall.read(other.browser()).encode().contains("CANARY-"));
    }

    @Test
    void aPersonKeepsItsIdAndANewOneGetsOne() throws Exception {
        User user = openVault();
        JsonObject first =
                changed(change(user, with(user, person("PRIMARY").put("birthYear", 1970))))
                        .getJsonArray("persons")
                        .getJsonObject(0);
        UUID.fromString(first.getString("personId"));
        assertEquals(1970, first.getInteger("birthYear"));

        JsonObject renamed = first.copy().put("name", "TEST-renamed");
        JsonArray persons =
                changed(change(user, with(user, person("CHILD"), renamed))).getJsonArray("persons");

        assertEquals(2, persons.size());
        assertEquals(renamed, persons.getJsonObject(1));
        assertNotEquals(
                first.getString("personId"), persons.getJsonObject(0).getString("personId"));
        assertFalse(persons.getJsonObject(0).containsKey("birthYear"));
        assertEquals(persons, changed(change(user, named("TEST-name"))).getJsonArray("persons"));

        JsonObject away = changed(change(user, new JsonObject().putNull("name")));
        assertFalse(away.containsKey("name"));
        assertEquals(persons, away.getJsonArray("persons"));
    }

    @Test
    void anOldVersionChangesNothing() throws Exception {
        User user = openVault();
        JsonObject old = named("CANARY-old").put("version", read(user).getInteger("version"));
        JsonObject now = changed(change(user, named("TEST-new")));
        List<String> stored = stored(user);

        assertRefused(409, "version_conflict", send(user, old));
        assertRefused(
                409,
                "version_conflict",
                send(user, old.put("version", now.getInteger("version") + 1)));

        assertEquals(stored, stored(user));
        assertEquals(now, read(user));
    }

    @RepeatedTest(5)
    void onlyOneOfTwoChangesAtTheSameTimeIsWritten() throws Exception {
        User user = openVault();
        int version = read(user).getInteger("version");
        JsonObject body = named("TEST-one").put("version", version);

        try (ExecutorService both = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> one = both.submit(() -> send(user, body));
            Future<HttpResponse<String>> two = both.submit(() -> send(user, body));

            assertEquals(
                    List.of(200, 409),
                    Stream.of(one.get(), two.get())
                            .map(HttpResponse::statusCode)
                            .sorted()
                            .toList());
        }

        assertEquals(version + 1, read(user).getInteger("version"));
        assertEquals(1, user.texts(KEYS).size());
    }

    @Test
    void eachVersionHasANewKeyAndTheOldOneIsGone() throws Exception {
        User user = openVault();
        String first = user.texts(KEYS).getFirst();

        int version = changed(change(user, named("TEST-name"))).getInteger("version");

        List<String> keys = user.texts(KEYS);
        assertEquals(1, keys.size());
        assertTrue(keys.getFirst().startsWith(version + " "), keys::toString);
        assertNotEquals(lockedPart(first), lockedPart(keys.getFirst()));
    }

    private static String lockedPart(String versionAndKey) {
        return versionAndKey.substring(versionAndKey.indexOf(' '));
    }

    @Test
    void theContentIsReadableInNoRowNoLogAndNoError() throws Exception {
        User user = openVault();
        JsonObject body =
                with(user, person("PARTNER").put("name", "CANARY-secret-person"))
                        .put("name", "CANARY-secret-vault");

        String log =
                LogLines.ofRequests(() ->
                                UnlockUsers.done(() -> {
                                    changed(send(user, body));
                                    assertRefused(409, "version_conflict", send(user, body));
                                    JsonObject wrong =
                                            body.copy().put("jurisdiction", "CANARY-secret");
                                    assertRefused(400, "invalid_field", send(user, wrong));
                                    return null;
                                }))
                        .toString();

        assertTrue(log.contains(PATH), log);
        assertFalse(log.contains("CANARY-secret"), log);
        assertFalse(AllRows.text().contains("CANARY-secret"));
        assertEquals("CANARY-secret-vault", read(user).getString("name"));
    }

    /** Both vaults are open, so only the user decides what comes. */
    @Test
    void userBGetsAndUsesNoPersonOfUserA() throws Exception {
        User a = openVault();
        User b = openVault();
        JsonObject ofA =
                changed(change(a, with(a, person("PRIMARY").put("name", "CANARY-of-a"))))
                        .getJsonArray("persons")
                        .getJsonObject(0);
        List<String> before = stored(b);

        for (String id : List.of(ofA.getString("personId"), UUID.randomUUID().toString())) {
            assertRefused(
                    404, "not_found", change(b, with(b, person("PRIMARY").put("personId", id))));
        }

        assertEquals(before, stored(b));
        assertFalse(read(b).encode().contains("CANARY-"));
        assertEquals(ofA, read(a).getJsonArray("persons").getJsonObject(0));
    }

    @Test
    void aUsedPersonStays() throws Exception {
        User user = openVault();
        JsonArray both =
                changed(change(user, with(user, person("PRIMARY"), person("PARTNER"))))
                        .getJsonArray("persons");
        uses.used.add(UUID.fromString(both.getJsonObject(0).getString("personId")));
        List<String> before = stored(user);

        assertRefused(409, "state_conflict", change(user, with(user, both.getJsonObject(1))));

        assertEquals(before, stored(user));
        JsonObject renamed = both.getJsonObject(0).copy().put("name", "TEST-renamed");
        assertEquals(
                new JsonArray().add(renamed),
                changed(change(user, with(user, renamed))).getJsonArray("persons"));
    }

    /** The first content of a vault, before the set-up has ended. */
    @Test
    void theSetUpKeepsANameThatWasWrittenBeforeItsEnd() throws Exception {
        User user = users.addWithNewVault();
        UnlockCall browser = user.browser;
        MethodKind code = MethodKind.VAULT_CODE;
        MethodKind paper = MethodKind.RECOVERY_KEY;
        String codeId = browser.addMethod(code);
        assertEquals(200, browser.enrol(code, codeId, TestKeys.CODE_KEY).statusCode());
        assertEquals(new JsonArray(), read(user).getJsonArray("persons"));

        assertEquals(2, changed(change(user, named("TEST-early"))).getInteger("version"));

        assertEquals(1, user.texts(KEYS).size());
        assertEquals(200, browser.test(code, codeId, TestKeys.CODE_KEY).statusCode());
        String paperId = browser.addMethod(paper);
        assertEquals(200, browser.enrol(paper, paperId, TestKeys.RECOVERY_KEY).statusCode());
        assertEquals(200, browser.test(paper, paperId, TestKeys.RECOVERY_KEY).statusCode());
        assertEquals("ACTIVE", read(user).getString("state"));
        assertEquals(204, browser.lock().statusCode());
        assertEquals(200, browser.keepCookie(user.unlock()).statusCode());
        assertEquals("TEST-early", read(user).getString("name"));
    }

    private static User openVault() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        return user;
    }

    private static JsonObject read(User user) throws IOException, InterruptedException {
        return VaultCall.read(user.browser.browser());
    }

    private static List<String> stored(User user) {
        return Stream.concat(user.texts(ROW).stream(), user.texts(KEYS).stream()).toList();
    }

    private static JsonObject named(String name) {
        return new JsonObject().put("name", name);
    }

    private static JsonObject person(String role) {
        return new JsonObject().put("name", "TEST-person").put("role", role);
    }

    private static JsonObject with(User user, JsonObject... persons)
            throws IOException, InterruptedException {
        return new JsonObject()
                .put("version", read(user).getInteger("version"))
                .put("persons", new JsonArray(List.of(persons)));
    }

    /** With the version that the user sees now. */
    private static HttpResponse<String> change(User user, JsonObject body)
            throws IOException, InterruptedException {
        return send(user, body.copy().put("version", read(user).getInteger("version")));
    }

    private static HttpResponse<String> send(User user, JsonObject body)
            throws IOException, InterruptedException {
        return user.browser
                .browser()
                .send("PATCH", PATH, body.encode(), fromOurPage().toArray(String[]::new));
    }

    private static JsonObject changed(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }
}
