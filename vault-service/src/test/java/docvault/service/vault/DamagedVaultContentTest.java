package docvault.service.vault;

import static docvault.service.vault.VaultCall.PATH;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A name and persons that nobody can open any more do not stop the page of the vault. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-13", "NFR-01"})
class DamagedVaultContentTest {

    private static final String BROKEN_CONTENT =
            """
            UPDATE vault.vault
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
            """;

    private static final String BROKEN_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_type = 'vault'
            """;

    private static final String LOST_KEY = "DELETE FROM vault.data_key WHERE record_type = 'vault'";

    /** The first byte is the version of the format (docs/spec/01, section 5). */
    private static final String NEWER_CONTENT =
            "UPDATE vault.vault SET locked_content = set_byte(locked_content, 0, 2)";

    private static final String NEWER_KEY =
            """
            UPDATE vault.data_key SET locked_key = set_byte(locked_key, 0, 2)
             WHERE record_type = 'vault'
            """;

    /** The bytes of the content and of its data key, with their versions. */
    private static final String STORED =
            """
            SELECT concat_ws(' ', v.version, encode(v.locked_content, 'hex'),
                             k.version, encode(k.locked_key, 'hex'))
              FROM vault.vault v JOIN vault.data_key k ON k.record_id = v.id
             WHERE k.record_type = 'vault'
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

    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY})
    void aDamagedContentIsNamedUntilItIsWrittenAgain(String damage) throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        JsonObject person = new JsonObject().put("name", "CANARY-old").put("role", "PRIMARY");
        JsonObject before =
                changed(
                        change(
                                user,
                                new JsonObject()
                                        .put("name", "CANARY-old")
                                        .put("persons", new JsonArray().add(person))));
        user.change(damage);

        assertDamaged(user, before);

        JsonObject stored = before.getJsonArray("persons").getJsonObject(0);
        JsonObject withAnOldId = new JsonObject().put("persons", new JsonArray().add(stored));
        assertRefused(404, "not_found", change(user, withAnOldId));
        assertDamaged(user, before);

        JsonObject after = changed(change(user, new JsonObject().put("name", "TEST-again")));

        assertFalse(after.containsKey("contentDamaged"));
        assertEquals("TEST-again", after.getString("name"));
        assertEquals(new JsonArray(), after.getJsonArray("persons"));
        assertEquals(before.getInteger("version") + 1, after.getInteger("version"));
        assertEquals(
                List.of(after.getInteger("version").toString()),
                user.texts("SELECT version::text FROM vault.data_key WHERE record_type = 'vault'"));
        assertEquals(204, user.browser.lock().statusCode());
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        assertEquals(after.getString("name"), read(user).getString("name"));
    }

    /** After a step back to an older build. The next save would delete good persons for ever. */
    @ParameterizedTest
    @ValueSource(strings = {NEWER_CONTENT, NEWER_KEY})
    void aNewerFormatIsNoDamageAndIsNotWrittenOver(String newer) throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        JsonObject name = new JsonObject().put("name", "CANARY-whole");
        int version = changed(change(user, name)).getInteger("version");
        user.change(newer);
        List<String> before = user.texts(STORED);
        assertEquals(1, before.size());

        String text = new JsonObject().put("name", "TEST-new").put("version", version).encode();
        assertAlarm(user, () -> user.browser.browser().get(PATH));
        assertAlarm(user, () -> send(user, text));

        assertEquals(before, user.texts(STORED));
    }

    private static void assertDamaged(User user, JsonObject before) {
        List<JsonObject> seen = new ArrayList<>();
        List<JsonObject> log =
                LogLines.ofRequests(() -> UnlockUsers.done(() -> seen.add(read(user))));

        JsonObject expected = before.copy().put("contentDamaged", true);
        for (String field : List.of("name", "persons")) {
            expected.remove(field);
        }
        assertEquals(expected, seen.getFirst());
        assertEquals(
                1,
                log.stream()
                        .filter(line -> "vault_content_damaged".equals(line.getString("event")))
                        .count());
    }

    /** One line for the operator. It names the type and not the vault (docs/spec/02, 10). */
    private static void assertAlarm(User user, Callable<HttpResponse<String>> call) {
        List<HttpResponse<String>> answers = new ArrayList<>();
        List<JsonObject> alarms =
                LogLines.ofRequests(() -> answers.add(UnlockUsers.done(call))).stream()
                        .filter(line -> "record_format_unknown".equals(line.getString("event")))
                        .toList();

        assertRefused(500, "internal_error", answers.getFirst());
        assertEquals(List.of("vault"), alarms.stream().map(DamagedVaultContentTest::type).toList());
        String vault = user.texts("SELECT id::text FROM vault.vault").getFirst();
        assertFalse(alarms.getFirst().encode().contains(vault));
    }

    private static String type(JsonObject line) {
        return line.getString("recordType");
    }

    private static JsonObject read(User user) throws IOException, InterruptedException {
        return VaultCall.read(user.browser.browser());
    }

    private static HttpResponse<String> change(User user, JsonObject body)
            throws IOException, InterruptedException {
        return send(user, body.copy().put("version", read(user).getInteger("version")).encode());
    }

    private static HttpResponse<String> send(User user, String text)
            throws IOException, InterruptedException {
        return user.browser
                .browser()
                .send("PATCH", PATH, text, fromOurPage().toArray(String[]::new));
    }

    private static JsonObject changed(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }
}
