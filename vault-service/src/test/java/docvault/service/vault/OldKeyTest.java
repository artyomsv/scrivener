package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

    /** Somebody has raised the epoch, so the row looks as if it had the new key. */
    private static final String RAISED_LABEL_KEY =
            "UPDATE vault.data_key SET epoch = epoch + 1 WHERE record_type = 'unlock_method'";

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

    private static final String STORED_KEY =
            "SELECT encode(locked_key, 'hex') FROM vault.old_vault_key";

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
        users.replaceTheCodeWithALabel(user);
        TestPlaces.free(vaults);

        assertEquals("TEST-paper", KeyChangeUsers.method(user, PAPER).getString("label"));

        TestPlaces.free(vaults);
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(
                200, other.keepCookie(other.unlock(CODE, KeyChangeUsers.NEW_KEY)).statusCode());
        assertTrue(VaultCall.read(other.browser()).encode().contains("TEST-paper"));
    }

    /** What the database has in place of the old key. */
    enum Broken {
        GONE("DELETE FROM vault.old_vault_key"),
        CHANGED("decode('01' || repeat('00', 60), 'hex')"),
        /** The bytes are right. The epochs of the row prove nothing. */
        OTHER_EPOCHS("decode('%s', 'hex')"),
        OF_ANOTHER_VAULT("decode('%s', 'hex')");

        private final String key;

        Broken(String key) {
            this.key = key;
        }
    }

    /** Many records would look lost, so the vault stays closed. */
    @ParameterizedTest
    @EnumSource(Broken.class)
    void withoutTheOldKeyTheVaultStaysClosed(Broken broken) throws Exception {
        users.replaceTheCode(user);
        breakTheOldKey(broken);
        TestPlaces.free(vaults);
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());

        assertRefused(409, "method_list_damaged", other.unlock(CODE, KeyChangeUsers.NEW_KEY));

        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
        assertRefused(409, "method_list_damaged", user.browser.browser().get("/api/vault"));
    }

    /** The service may not change this table, so a broken row comes in place of the right one. */
    private void breakTheOldKey(Broken broken) throws Exception {
        User source = user;
        if (broken == Broken.OF_ANOTHER_VAULT) {
            source = users.open();
            users.replaceTheCode(source);
        }
        String stored = source.texts(STORED_KEY).getFirst();
        user.change(Broken.GONE.key);
        if (broken != Broken.GONE) {
            user.change(
                    """
                    INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                    SELECT id, %s, %s FROM vault.vault
                    """
                            .formatted(
                                    broken == Broken.OTHER_EPOCHS ? "7, 8" : "1, 2",
                                    broken.key.formatted(stored)));
        }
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
        users.replaceTheCodeWithALabel(user);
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
    @ParameterizedTest
    @ValueSource(strings = {BROKEN_LABEL_KEY, RAISED_LABEL_KEY})
    void aLabelWhoseKeyDoesNotOpenStaysAsItIs(String damage) throws Exception {
        String paper = users.replaceTheCodeWithALabel(user);
        user.change(damage);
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
        String body =
                new JsonObject()
                        .put("year", ReadingPack.RETURN_YEAR)
                        .put("packId", ReadingPack.ID)
                        .encode();
        VaultCall.made(
                VaultCall.postTo(
                        user.browser.browser(),
                        "/api/periods",
                        body,
                        UUID.randomUUID().toString()));
    }

    /** Its key opens, so the operator has nothing to save. */
    @Test
    void aDamagedLabelCanStillBeWrittenAgain() throws Exception {
        String paper = users.replaceTheCodeWithALabel(user);
        user.change(BROKEN_LABEL);

        assertEquals(true, KeyChangeUsers.method(user, PAPER).getBoolean("contentDamaged"));
        assertEquals(200, KeyChangeUsers.name(user, paper, "TEST-next").statusCode());
        assertEquals("TEST-next", KeyChangeUsers.method(user, PAPER).getString("label"));
    }

    private List<String> alarmsOf(String key) throws Exception {
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        return KeyChangeUsers.alarmsOf(() -> other.unlock(CODE, key));
    }
}
