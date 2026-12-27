package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The vault key of the epoch before, at an unlock and in memory (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-02"})
class OldKeyTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String BROKEN_LABEL_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_type = 'unlock_method'
            """;

    private static final String BROKEN_LABEL =
            """
            UPDATE vault.unlock_method SET locked_content =
                   set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE locked_content IS NOT NULL
            """;

    private static final String LABEL_ROWS =
            """
            SELECT 'method ' || md5(m::text) FROM vault.unlock_method m
            UNION ALL SELECT 'key ' || md5(k::text) FROM vault.data_key k
            ORDER BY 1
            """;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openAVault() throws Exception {
        user = users.open();
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    @Test
    void theNextUnlockFindsTheOldKeyAgain() throws Exception {
        changeWithALabel();
        TestPlaces.free(vaults);

        assertEquals("TEST-paper", KeyChangeUsers.method(user, PAPER).getString("label"));

        TestPlaces.free(vaults);
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(
                200, other.keepCookie(other.unlock(CODE, KeyChangeUsers.NEW_KEY)).statusCode());
        assertTrue(VaultCall.read(other.browser()).encode().contains("TEST-paper"));
    }

    /** Many records would look lost, so the vault stays closed. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void withoutTheOldKeyTheVaultStaysClosed(boolean isGone) throws Exception {
        users.replaceTheCode(user);
        breakTheOldKey(isGone);
        TestPlaces.free(vaults);
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());

        assertRefused(409, "method_list_damaged", other.unlock(CODE, KeyChangeUsers.NEW_KEY));

        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
        assertRefused(409, "method_list_damaged", user.browser.browser().get("/api/vault"));
    }

    /** The service may not change this table, so a broken row comes in place of the right one. */
    private void breakTheOldKey(boolean isGone) {
        users.users.connection.asUser(
                user.sub,
                tx -> {
                    assertEquals(1, tx.update("DELETE FROM vault.old_vault_key", Binder.NONE));
                    return isGone
                            ? 0
                            : tx.update(
                                    """
                                    INSERT INTO vault.old_vault_key
                                           (vault_id, old_epoch, new_epoch, locked_key)
                                    SELECT id, epoch - 1, epoch,
                                           decode('01' || repeat('00', 60), 'hex')
                                      FROM vault.vault
                                    """,
                                    Binder.NONE);
                });
    }

    @Test
    void anOldKeyWithoutAKeyChangeIsAnAlarmAndTheVaultOpens() throws Exception {
        user.change(
                """
                INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                SELECT id, 7, 8, decode(repeat('00', 61), 'hex') FROM vault.vault
                """);
        TestPlaces.free(vaults);

        assertEquals(List.of("old_key_left"), alarmsOf(TestKeys.CODE_KEY));
        assertTrue(user.accessLog().contains("SECURITY_ALARM"));
    }

    /** The old key of this change is used, and the other one is only an alarm. */
    @Test
    void aSecondOldKeyDoesNotHideTheRightOne() throws Exception {
        changeWithALabel();
        user.change(
                """
                INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                SELECT id, 7, 8, decode(repeat('00', 61), 'hex') FROM vault.vault
                """);
        TestPlaces.free(vaults);

        assertEquals(List.of("old_key_left"), alarmsOf(KeyChangeUsers.NEW_KEY));
        assertEquals("TEST-paper", KeyChangeUsers.method(user, PAPER).getString("label"));
    }

    /** The old key is in memory, but the row is broken. The operator can perhaps save it. */
    @Test
    void aLabelWhoseKeyDoesNotOpenStaysAsItIs() throws Exception {
        String paper = changeWithALabel();
        user.change(BROKEN_LABEL_KEY);
        List<String> before = user.texts(LABEL_ROWS);

        JsonObject method = KeyChangeUsers.method(user, PAPER);

        assertEquals(true, method.getBoolean("oldKeyMissing"));
        assertFalse(method.containsKey("contentDamaged"));
        assertFalse(method.containsKey("keyNumber"));
        assertRefused(409, "old_key_missing", KeyChangeUsers.name(user, paper, "TEST-next"));
        assertEquals(before, user.texts(LABEL_ROWS));
    }

    /** The other years stay, and a new one can come. */
    @Test
    void aYearWhoseKeyDoesNotOpenHidesNoOtherYear() throws Exception {
        String lost = users.users.connection.asUser(user.sub, TestPeriods::add).value().toString();
        users.replaceTheCode(user);
        user.change(
                """
                UPDATE vault.data_key
                   SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
                 WHERE record_type = 'period'
                """);

        HttpResponse<String> list = user.browser.browser().get("/api/periods");

        assertEquals(200, list.statusCode(), list::body);
        JsonObject year = new JsonObject(list.body()).getJsonArray("items").getJsonObject(0);
        assertEquals(lost, year.getString("id"));
        assertEquals(true, year.getBoolean("oldKeyMissing"));
        assertFalse(year.containsKey("contentDamaged"));
        assertRefused(409, "old_key_missing", user.browser.browser().get("/api/periods/" + lost));
    }

    /** Its key opens, so the operator has nothing to save. */
    @Test
    void aDamagedLabelCanStillBeWrittenAgain() throws Exception {
        String paper = changeWithALabel();
        user.change(BROKEN_LABEL);

        assertEquals(true, KeyChangeUsers.method(user, PAPER).getBoolean("contentDamaged"));
        assertEquals(200, KeyChangeUsers.name(user, paper, "TEST-next").statusCode());
        assertEquals("TEST-next", KeyChangeUsers.method(user, PAPER).getString("label"));
    }

    /** Gives the ID of the recovery key. Its label keeps the old epoch. */
    private String changeWithALabel() throws Exception {
        String paper = KeyChangeUsers.method(user, PAPER).getString("id");
        assertEquals(200, KeyChangeUsers.name(user, paper, "TEST-paper").statusCode());
        users.replaceTheCode(user);
        return paper;
    }

    /** What an unlock writes into the log. */
    private List<String> alarmsOf(String key) throws Exception {
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        List<HttpResponse<String>> answers = new ArrayList<>();
        List<JsonObject> lines =
                LogLines.ofRequests(
                        () -> answers.add(UnlockUsers.done(() -> other.unlock(CODE, key))));
        assertEquals(200, answers.getFirst().statusCode(), answers.getFirst()::body);
        return lines.stream()
                .filter(line -> "security_alarm".equals(line.getString("event")))
                .map(line -> line.getString("failureCode"))
                .toList();
    }
}
