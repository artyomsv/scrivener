package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;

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
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
             ORDER BY 1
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

    static List<Arguments> newerOnes() {
        return Arrays.stream(MethodKind.values())
                .flatMap(kind ->
                        Stream.of(Arguments.of(kind, NEWER_CONTENT), Arguments.of(kind, NEWER_KEY)))
                .toList();
    }

    @ParameterizedTest
    @MethodSource("newerOnes")
    void aNewerFormatIsAnAlarmAndNoDamage(MethodKind kind, String newer) throws Exception {
        User user = userWithLabel(kind);
        String id = idOf(user, kind);
        user.change(newer.formatted(kind));
        List<HttpResponse<String>> answers = new ArrayList<>();

        List<JsonObject> log =
                LogLines.ofRequests(() ->
                        UnlockUsers.done(
                                () -> answers.add(user.browser.browser().get(VaultCall.PATH))));

        assertRefused(500, "internal_error", answers.getFirst());
        assertEquals(List.of(id), methodsIn(log, "record_format_unknown"));
        assertEquals(List.of(), methodsIn(log, "method_content_damaged"));
    }

    @ParameterizedTest
    @MethodSource("newerOnes")
    void aNewerFormatIsNotWrittenOver(MethodKind kind, String newer) throws Exception {
        User user = userWithLabel(kind);
        String id = idOf(user, kind);
        user.change(newer.formatted(kind));
        List<String> before = user.texts(ROWS);

        assertRefused(500, "internal_error", change(user, id));

        assertEquals(before, user.texts(ROWS));
    }

    /** Its number is not known, and a number must not come twice. */
    @ParameterizedTest
    @ValueSource(strings = {NEWER_CONTENT, NEWER_KEY})
    void aNewerRecoveryKeyStopsTheNextOne(String newer) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        String second = secondPaper(call);
        call.user().change(newer.formatted(MethodKind.RECOVERY_KEY));
        List<String> before = call.user().texts(ROWS);

        assertRefused(500, "internal_error", call.add(MethodKind.RECOVERY_KEY, second, null));

        assertEquals(before, call.user().texts(ROWS));
    }

    @ParameterizedTest
    @ValueSource(strings = {NEWER_CONTENT, NEWER_KEY})
    void aNewerLabelOfTheCodeStopsNoRecoveryKey(String newer) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        String second = secondPaper(call);
        call.user().change(newer.formatted(MethodKind.VAULT_CODE));

        assertEquals(
                2, made(call.add(MethodKind.RECOVERY_KEY, second, null)).getInteger("keyNumber"));
    }

    /** The first answer can be lost. The repeat shows only the new key. */
    @ParameterizedTest
    @ValueSource(strings = {NEWER_CONTENT, NEWER_KEY})
    void aNewerLabelOfTheCodeStopsNoRepeat(String newer) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        String second = secondPaper(call);
        String key = UUID.randomUUID().toString();
        JsonObject first = made(call.replace(second, null, key));
        call.user().change(newer.formatted(MethodKind.VAULT_CODE));

        assertEquals(first, made(call.replace(second, null, key)));
    }

    private static String secondPaper(ReplaceCall call) throws Exception {
        return made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY))).getString("id");
    }

    private static User userWithLabel(MethodKind kind) throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        assertEquals(200, change(user, idOf(user, kind)).statusCode());
        return user;
    }

    private static List<String> methodsIn(List<JsonObject> log, String event) {
        return log.stream()
                .filter(line -> event.equals(line.getString("event")))
                .map(line -> line.getString("methodId"))
                .toList();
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
