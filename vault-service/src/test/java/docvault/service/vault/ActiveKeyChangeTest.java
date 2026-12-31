package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Orphans;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The start of a key change of an ACTIVE vault (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17"})
class ActiveKeyChangeTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String METHODS =
            """
            SELECT kind || ' ' || state || ' ' || epoch FROM vault.unlock_method
             ORDER BY kind DESC, state
            """;

    private static final String DATA_KEYS =
            "SELECT record_type || ' ' || epoch FROM vault.data_key ORDER BY 1";

    private static final String CHANGES =
            "SELECT state || ' ' || new_epoch || ' ' || total_rows FROM vault.key_change";

    private static final String OLD_KEYS =
            "SELECT old_epoch || ' ' || new_epoch FROM vault.old_vault_key";

    /** All that a key change writes. */
    private static final String ALL =
            """
            SELECT 'vault ' || md5(v::text) FROM vault.vault v
            UNION ALL SELECT 'method ' || md5(m::text) FROM vault.unlock_method m
            UNION ALL SELECT 'key ' || md5(k::text) FROM vault.data_key k
            UNION ALL SELECT 'old ' || md5(o::text) FROM vault.old_vault_key o
            UNION ALL SELECT 'change ' || md5(c::text) FROM vault.key_change c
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

    @ParameterizedTest
    @EnumSource(MethodKind.class)
    void theNewMethodTakesThePlaceOfTheOldOne(MethodKind kind) throws Exception {
        String method = users.enrolled(user, kind);
        String oldKey = kind == CODE ? TestKeys.CODE_KEY : TestKeys.RECOVERY_KEY;
        String otherKey = kind == CODE ? TestKeys.RECOVERY_KEY : TestKeys.CODE_KEY;

        assertStarted(user.browser.test(kind, method, KeyChangeUsers.NEW_KEY));

        assertEquals(List.of("VAULT_CODE ACTIVE 2", "RECOVERY_KEY ACTIVE 2"), user.texts(METHODS));
        assertEquals(Set.of("USED"), Set.copyOf(user.checks()));
        assertEquals(List.of("KEY_CHANGED 2 0"), user.texts(CHANGES));
        assertEquals(List.of("1 2"), user.texts(OLD_KEYS));
        assertEquals(List.of("vault 2"), user.texts(DATA_KEYS));
        assertEquals(
                List.of(
                        "KEY_CHANGE_STARTED",
                        "METHOD_REMOVED",
                        kind == CODE ? "VAULT_CODE_REPLACED" : "RECOVERY_KEY_REPLACED"),
                user.accessLog().subList(1, 4));

        TestPlaces.free(vaults);
        assertRefused(422, "unlock_failed", again().unlock(kind, oldKey));
        assertEquals(200, again().unlock(kind, KeyChangeUsers.NEW_KEY).statusCode());
        assertEquals(200, again().unlock(kind == CODE ? PAPER : CODE, otherKey).statusCode());
    }

    @Test
    void theBrowserOfTheChangeStaysOpenAndTheOthersDoNot() throws Exception {
        UnlockCall other = again();
        assertEquals(200, other.keepCookie(other.unlock(CODE, TestKeys.CODE_KEY)).statusCode());
        assertEquals(2, user.sessions());

        users.replaceTheCode(user);

        assertEquals(1, user.sessions());
        assertEquals("OPEN", user.browser.browser().me().getString("appState"));
        assertEquals("LOCKED", other.browser().me().getString("appState"));
        TestPlaces.free(vaults);
        assertEquals("OPEN", user.browser.browser().me().getString("appState"));
    }

    /** Its paper can exist, and a backup has its sealed key. */
    @Test
    void anEnrolledMethodOfTheOtherKindGoesToo() throws Exception {
        String code = KeyChangeUsers.method(user, CODE).getString("id");
        String paper = users.enrolled(user, PAPER);

        users.replaceTheCode(user);

        assertEquals(List.of("VAULT_CODE ACTIVE 2", "RECOVERY_KEY ACTIVE 2"), user.texts(METHODS));
        assertEquals(
                Stream.of(code, paper).map("UNLOCK_METHOD OBJECTS "::concat).sorted().toList(),
                user
                        .texts(
                                """
                                SELECT target_type || ' ' || step || ' ' || target_id
                                  FROM vault.deletion_task
                                """)
                        .stream()
                        .sorted()
                        .toList());
    }

    @Test
    void theLabelOfAMethodThatStaysKeepsItsOldKeyForNow() throws Exception {
        String paper = KeyChangeUsers.method(user, PAPER).getString("id");
        String code = KeyChangeUsers.method(user, CODE).getString("id");
        assertEquals(200, KeyChangeUsers.name(user, paper, "TEST-paper").statusCode());
        assertEquals(200, KeyChangeUsers.name(user, code, "TEST-old-code").statusCode());

        users.replaceTheCode(user);

        assertEquals(List.of("unlock_method 1", "vault 2"), user.texts(DATA_KEYS));
        assertEquals(List.of(), Orphans.in(user::texts));
        assertEquals(List.of("KEY_CHANGED 2 1"), user.texts(CHANGES));
        assertEquals("TEST-paper", KeyChangeUsers.method(user, PAPER).getString("label"));
        assertEquals(200, KeyChangeUsers.name(user, paper, "TEST-next").statusCode());
        assertEquals(List.of("unlock_method 2", "vault 2"), user.texts(DATA_KEYS));
    }

    @Test
    void aWrongKeyChangesNothing() throws Exception {
        String method = users.enrolled(user, CODE);
        List<String> before = user.texts(ALL);

        assertRefused(
                422, "method_test_failed", user.browser.test(CODE, method, TestKeys.RECOVERY_KEY));

        assertEquals(before, user.texts(ALL));
        assertStarted(user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));
    }

    @Test
    void aSecondChangeWaitsAndItsCheckStays() throws Exception {
        users.replaceTheCode(user);
        String method = users.enrolled(user, PAPER);
        List<String> before = user.texts(ALL);
        int used = user.checks().size();

        assertRefused(
                409,
                "key_change_running",
                user.browser.test(PAPER, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
        assertEquals(used + 1, user.checks().size());
        assertTrue(user.checks().contains("STARTED"), () -> user.checks().toString());
    }

    @Test
    void anOldKeyThatIsLeftStopsTheChange() throws Exception {
        String method = users.enrolled(user, CODE);
        user.change(
                """
                INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                SELECT id, 7, 8, decode(repeat('00', 61), 'hex') FROM vault.vault
                """);
        List<String> before = user.texts(ALL);

        assertRefused(
                409, "key_change_stopped", user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    @Test
    void aDamagedContentOfTheVaultStopsTheChange() throws Exception {
        String method = users.enrolled(user, CODE);
        user.change(
                """
                UPDATE vault.vault SET locked_content =
                       set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
                """);
        List<String> before = user.texts(ALL);

        assertRefused(
                409,
                "vault_content_damaged",
                user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
    }

    /** A newer build wrote it, so nobody may ask the user to write over it. */
    @Test
    void aNewerFormatIsNoDamage() throws Exception {
        String method = users.enrolled(user, CODE);
        user.change("UPDATE vault.vault SET locked_content = set_byte(locked_content, 0, 2)");
        List<String> before = user.texts(ALL);

        assertRefused(
                500, "internal_error", user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
    }

    @Test
    void aChangedListIsSeenAndNothingChanges() throws Exception {
        String method = users.enrolled(user, CODE);
        user.change("UPDATE vault.vault SET method_list_check = decode(repeat('00', 32), 'hex')");
        List<String> before = user.texts(ALL);

        assertRefused(
                409,
                "method_list_damaged",
                user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    @Test
    void withoutTheFlagThereIsNoKeyChange() throws Exception {
        String method = users.enrolled(user, CODE);
        List<String> before = user.texts(ALL);
        KeyChangeUsers.switchOff();

        assertRefused(
                409, "state_conflict", user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
    }

    private UnlockCall again() throws Exception {
        return UnlockCall.logIn(user.sub, Instant.now());
    }

    private static void assertStarted(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        assertFalse(answer.body().contains("TEST-"));
    }
}
