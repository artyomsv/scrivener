package docvault.service.vault;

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
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A content that a newer build wrote is whole, also if this build cannot read it. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-04", "NFR-01"})
class MethodFormatTest {

    private static final String PATH = "/api/vault/methods/";

    private static final String NEWER_CONTENT =
            """
            UPDATE vault.unlock_method SET locked_content = set_byte(locked_content, 0, 2)
             WHERE kind = '%s'
            """;

    private static final String NEWER_KEY =
            """
            UPDATE vault.data_key SET locked_key = set_byte(locked_key, 0, 2)
             WHERE record_id = (SELECT id FROM vault.unlock_method WHERE kind = '%s')
            """;

    private static final String ROWS =
            """
            SELECT concat_ws(' ', m.kind, encode(m.locked_content, 'hex'), k.version,
                             encode(k.locked_key, 'hex'))
              FROM vault.unlock_method m
              LEFT JOIN vault.data_key k ON k.record_id = m.id
             ORDER BY m.kind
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
    @ValueSource(strings = {NEWER_CONTENT, NEWER_KEY})
    void aNewerFormatIsNoDamage(String newer) throws Exception {
        for (MethodKind kind : MethodKind.values()) {
            User user = users.add();
            assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
            String id = idOf(user, kind);
            assertEquals(200, change(user, id).statusCode());
            user.change(newer.formatted(kind));
            List<String> before = user.texts(ROWS);

            assertNotCalledDamaged(user);
            assertRefused(500, "internal_error", change(user, id));

            assertEquals(before, user.texts(ROWS));
        }
    }

    private static void assertNotCalledDamaged(User user) {
        List<HttpResponse<String>> answers = new ArrayList<>();
        List<JsonObject> log =
                LogLines.ofRequests(() ->
                        UnlockUsers.done(
                                () -> answers.add(user.browser.browser().get(VaultCall.PATH))));

        assertRefused(500, "internal_error", answers.getFirst());
        assertFalse(
                log.stream()
                        .anyMatch(
                                line -> "method_content_damaged".equals(line.getString("event"))));
    }

    private static HttpResponse<String> change(User user, String id) throws Exception {
        return user.browser
                .browser()
                .send(
                        "PATCH",
                        PATH + id,
                        new JsonObject().put("label", "TEST-label").encode(),
                        fromOurPage().toArray(String[]::new));
    }

    private static String idOf(User user, MethodKind kind) throws Exception {
        return VaultCall.read(user.browser.browser()).getJsonArray("methods").stream()
                .map(JsonObject.class::cast)
                .filter(method -> kind.name().equals(method.getString("kind")))
                .map(method -> method.getString("id"))
                .findFirst()
                .orElseThrow();
    }
}
