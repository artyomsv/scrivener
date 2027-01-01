package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.db.ForeignChange;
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
import java.util.Collections;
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

    private static final String ALARM = "old_row_unreadable";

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

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void aLabelOfANewerBuildStopsItAndStays(int epoch) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        call.user().change(NEWER_KEY);
        setEpochOfTheLabel(call, epoch);
        List<String> before = call.state();

        assertRefused(500, "internal_error", call.replace(check));

        assertEquals(before, call.state());
    }

    private static void setEpochOfTheLabel(ReplaceCall call, int epoch) throws Exception {
        ForeignChange.make(
                "UPDATE vault.data_key SET epoch = %d WHERE record_id = '%s'"
                        .formatted(epoch, call.code()));
    }

    /** Its key is older than the one of the vault, so nobody writes over it. */
    @Test
    void aLostLabelOfAnOlderEpochKeepsItsKeyAndIsAnAlarm() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        user.change(MethodContentTest.BROKEN_KEY.formatted(CODE));
        setEpochOfTheLabel(call, 0);
        List<String> before = user.texts(LABEL_KEY);
        assertEquals(1, before.size());

        assertEquals(List.of(ALARM), alarmsOf(call, check));

        assertEquals(before, user.texts(LABEL_KEY));
        assertEquals(List.of("2 RELOCK DONE 0 0"), user.texts(ReplaceCall.CHANGES));
        assertEquals(true, KeyChangeUsers.method(user, CODE).getBoolean("oldKeyMissing"));
    }

    /** The alarms of a new recovery key that works. */
    private static List<String> alarmsOf(ReplaceCall call, String check) {
        int before = accessAlarms(call);
        List<JsonObject> lines =
                LogLines.ofRequests(() -> made(UnlockUsers.done(() -> call.replace(check))));
        List<String> alarms = TestKeyChange.codesOf("security_alarm", lines);
        assertEquals(before + (alarms.isEmpty() ? 0 : 1), accessAlarms(call));
        return alarms;
    }

    private static int accessAlarms(ReplaceCall call) {
        return Collections.frequency(call.user().accessLog(), "SECURITY_ALARM");
    }

    /** No vault key had this epoch yet. Without its data key the label can be written again. */
    @ParameterizedTest
    @ValueSource(ints = {2, 3})
    void aLostLabelOfALaterEpochIsAnAlarmAndCanBeWrittenAgain(int epoch) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        user.change(MethodContentTest.BROKEN_KEY.formatted(CODE));
        setEpochOfTheLabel(call, epoch);

        assertEquals(List.of(ALARM), alarmsOf(call, check));

        assertEquals(true, KeyChangeUsers.method(user, CODE).getBoolean("contentDamaged"));
        ReplaceCall.assertDone(KeyChangeUsers.name(user, call.code(), "TEST-again"));
        assertEquals("TEST-again", KeyChangeUsers.method(user, CODE).getString("label"));
    }

    /** Only the vault key of before opens it, and this key goes now. */
    @ParameterizedTest
    @ValueSource(ints = {0, 2, 3})
    void aWholeLabelWithAForeignEpochIsSaved(int epoch) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        setEpochOfTheLabel(call, epoch);

        assertEquals(List.of(ALARM), alarmsOf(call, check));

        assertEquals(List.of("2 RELOCK DONE 1 1"), user.texts(ReplaceCall.CHANGES));
        assertEquals(ReplaceCall.CODE_LABEL, KeyChangeUsers.method(user, CODE).getString("label"));
    }

    /** Else the next unlock would find no whole content, and the vault would stay closed. */
    @ParameterizedTest
    @ValueSource(ints = {0, 2, 3})
    void aWholeContentOfTheVaultWithAForeignEpochIsSaved(int epoch) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        ReplaceCall.assertDone(nameTheVault(user, "TEST-early"));
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        setEpochOfTheContent(user, epoch);

        assertEquals(List.of(ALARM), alarmsOf(call, check));

        assertEquals(204, user.browser.lock().statusCode());
        ReplaceCall.assertDone(user.browser.keepCookie(user.unlock()));
        assertEquals("TEST-early", VaultCall.read(user.browser.browser()).getString("name"));
    }

    private static void setEpochOfTheContent(User user, int epoch) throws Exception {
        ForeignChange.make(
                """
                UPDATE vault.data_key SET epoch = %d
                 WHERE record_type = 'vault' AND vault_id = '%s'
                """
                        .formatted(epoch, user.vault().id().value()));
    }

    /** The persons are more than a name, so only the user may give them up. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void aDamagedContentOfTheVaultStopsItUntilItIsWrittenAgain(int epoch) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        ReplaceCall.assertDone(nameTheVault(user, "TEST-early"));
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        user.change(BROKEN_CONTENT_KEY);
        setEpochOfTheContent(user, epoch);
        List<String> before = call.state();

        assertRefused(500, "internal_error", call.replace(check));
        assertEquals(before, call.state());

        ReplaceCall.assertDone(nameTheVault(user, "TEST-again"));
        made(call.replace(check));
        assertEquals("TEST-again", VaultCall.read(user.browser.browser()).getString("name"));
    }

    /** With such an epoch, no request can read or write the content. The vault is still empty. */
    @Test
    void afterALostContentOfALaterEpochTheUserStartsAgain() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        ReplaceCall.assertDone(nameTheVault(user, "TEST-early"));
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        user.change(BROKEN_CONTENT_KEY);
        setEpochOfTheContent(user, 3);
        List<String> before = call.state();

        assertRefused(500, "internal_error", call.replace(check));
        assertEquals(before, call.state());

        made(VaultCall.postBy(user.browser.browser(), "{\"restart\": true}"));
        assertEquals(
                List.of("SETUP 1"), user.texts("SELECT state || ' ' || epoch FROM vault.vault"));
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
