package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.db.ForeignChange;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A new recovery key in the set-up beside a damaged record (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-12"})
class DamagedInSetUpTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;

    /** An older build runs again. The label is whole, and nobody may lose it. */
    private static final String NEWER_KEY =
            """
            UPDATE vault.data_key SET locked_key = set_byte(locked_key, 0, 2)
             WHERE record_id = (SELECT id FROM vault.unlock_method WHERE kind = 'VAULT_CODE')
            """;

    private static final String LABEL_KEY =
            """
            SELECT concat_ws(' ', epoch, encode(locked_key, 'hex')) FROM vault.data_key
             WHERE record_id = (SELECT id FROM vault.unlock_method WHERE kind = 'VAULT_CODE')
            """;

    private static final String BROKEN_CONTENT_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_type = 'vault'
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

    /** The label is only a name, and the person needs a new paper. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                MethodContentTest.BROKEN_KEY,
                MethodContentTest.BROKEN_CONTENT,
                MethodContentTest.LOST_KEY
            })
    void aDamagedLabelOfTheCodeDoesNotStopANewRecoveryKey(String damage) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        user.change(damage.formatted(CODE));

        made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY)));

        assertEquals(List.of("2 RELOCK DONE 0 0"), user.texts(ReplaceCall.CHANGES));
        assertEquals(true, KeyChangeUsers.method(user, CODE).getBoolean("contentDamaged"));
        assertEquals(204, user.browser.lock().statusCode());
        ReplaceCall.assertDone(user.browser.keepCookie(user.unlock()));
        ReplaceCall.assertDone(KeyChangeUsers.name(user, call.code(), "TEST-again"));
        JsonObject code = KeyChangeUsers.method(user, CODE);
        assertEquals("TEST-again", code.getString("label"));
        assertFalse(code.containsKey("contentDamaged"));
    }

    @Test
    void aLabelOfANewerBuildStopsItAndStays() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        call.user().change(NEWER_KEY);
        List<String> before = call.state();

        assertRefused(500, "internal_error", call.replace(check));

        assertEquals(before, call.state());
    }

    /** Its key is older than the one of the vault, so the operator can perhaps still save it. */
    @Test
    void aLabelThatWaitsForTheOperatorKeepsItsKey() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        ForeignChange.make(
                "UPDATE vault.data_key SET epoch = 0 WHERE record_id = '" + call.code() + "'");
        List<String> before = user.texts(LABEL_KEY);
        assertEquals(1, before.size());

        made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY)));

        assertEquals(before, user.texts(LABEL_KEY));
        assertEquals(true, KeyChangeUsers.method(user, CODE).getBoolean("oldKeyMissing"));
    }

    /** The persons are more than a name, so only the user may give them up. */
    @Test
    void aDamagedContentOfTheVaultStopsItUntilItIsWrittenAgain() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        ReplaceCall.assertDone(nameTheVault(user, "TEST-early"));
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        user.change(BROKEN_CONTENT_KEY);
        List<String> before = call.state();

        assertRefused(500, "internal_error", call.replace(check));
        assertEquals(before, call.state());

        ReplaceCall.assertDone(nameTheVault(user, "TEST-again"));
        made(call.replace(check));
        assertEquals("TEST-again", VaultCall.read(user.browser.browser()).getString("name"));
    }

    private static HttpResponse<String> nameTheVault(User user, String name) throws Exception {
        JsonObject body =
                new JsonObject()
                        .put(
                                "version",
                                VaultCall.read(user.browser.browser()).getInteger("version"))
                        .put("name", name);
        return user.browser
                .browser()
                .send("PATCH", VaultCall.PATH, body.encode(), fromOurPage().toArray(String[]::new));
    }
}
