package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.UnlockMethodDao;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The other records and users beside a key change (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-02"})
class KeyChangeRecordsTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String CHANGES =
            """
            SELECT state || ' ' || new_epoch || ' ' || total_rows FROM vault.key_change
             ORDER BY new_epoch
            """;

    private static final String ALL =
            """
            SELECT 'vault ' || md5(v::text) FROM vault.vault v
            UNION ALL SELECT 'method ' || md5(m::text) FROM vault.unlock_method m
            UNION ALL SELECT 'key ' || md5(k::text) FROM vault.data_key k
            UNION ALL SELECT 'session ' || id::text FROM session.vault_session
            ORDER BY 1
            """;

    private static final String BROKEN_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_type = '%s'
            """;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject MethodLabels labels;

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

    /** The old key of that time is gone. The row is an alarm, and it stops no key change. */
    @Test
    void aRowOfAStillOlderKeyStopsNothing() throws Exception {
        users.replaceTheCodeWithALabel(user);
        KeyChangeUsers.end(user);
        TestPlaces.free(vaults);

        assertEquals(List.of("old_row_unreadable"), alarmsOfAnUnlock());
        assertEquals(true, KeyChangeUsers.method(user, PAPER).getBoolean("oldKeyMissing"));

        String method = users.enrolled(user, CODE);
        int alarms = alarmLines();
        assertEquals(
                List.of("old_row_unreadable"),
                KeyChangeUsers.alarmsOf(
                        () -> user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY)));
        assertEquals(List.of("DONE 2 1", "KEY_CHANGED 3 0"), user.texts(CHANGES));
        assertEquals(alarms + 1, alarmLines());
    }

    private int alarmLines() {
        return Collections.frequency(user.accessLog(), "SECURITY_ALARM");
    }

    /** The person who did it knows the old key. Nothing opens with it any more. */
    @Test
    void anOldKeyThatComesBackAfterTheEndIsNotUsed() throws Exception {
        users.replaceTheCodeWithALabel(user);
        String key =
                user.texts("SELECT encode(locked_key, 'hex') FROM vault.old_vault_key").getFirst();
        KeyChangeUsers.end(user);
        user.change(
                """
                INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                SELECT id, 1, 2, decode('%s', 'hex') FROM vault.vault
                """
                        .formatted(key));
        TestPlaces.free(vaults);

        assertEquals(List.of("old_key_left", "old_row_unreadable"), alarmsOfAnUnlock());
        assertEquals(true, KeyChangeUsers.method(user, PAPER).getBoolean("oldKeyMissing"));
        String method = users.enrolled(user, CODE);
        assertRefused(
                409, "key_change_stopped", user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));
    }

    /** An older build runs again. The operator has nothing to save, and nobody writes over it. */
    @ParameterizedTest
    @CsvSource({"unlock_method, /api/vault", "period, /api/periods"})
    void aNewerFormatOfADataKeyIsNoMissingKey(String type, String path) throws Exception {
        users.users.connection.asUser(user.sub, TestPeriods::add);
        users.replaceTheCodeWithALabel(user);
        user.change(
                "UPDATE vault.data_key SET locked_key = set_byte(locked_key, 0, 2)"
                        + " WHERE record_type = '%s'".formatted(type));

        assertRefused(500, "internal_error", user.browser.browser().get(path));
    }

    /** No number comes twice, also when the number of a paper cannot be read. */
    @Test
    void theNextPaperGetsANumberBesideALostOne() throws Exception {
        users.replaceTheCodeWithALabel(user);
        user.change(BROKEN_KEY.formatted("unlock_method"));

        Optional<Integer> next =
                vaults.withVault(
                        user.vault().id(),
                        (tx, ref, open) ->
                                labels.nextNumber(
                                        tx, ref, open, PAPER, new UnlockMethodDao().all(tx, ref)));

        assertEquals(Optional.of(2), next);
    }

    /** Else a damaged content would stop the next key change for ever. */
    @Test
    void theContentOfTheVaultIsWrittenAgainDuringTheChange() throws Exception {
        users.replaceTheCode(user);
        user.change(BROKEN_KEY.formatted("vault"));
        JsonObject vault = VaultCall.read(user.browser.browser());
        assertEquals(true, vault.getBoolean("contentDamaged"));

        HttpResponse<String> answer =
                user.browser
                        .browser()
                        .send(
                                "PATCH",
                                VaultCall.PATH,
                                new JsonObject()
                                        .put("name", "TEST-again")
                                        .put("version", vault.getInteger("version"))
                                        .encode(),
                                VaultCall.fromOurPage().toArray(String[]::new));

        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals("TEST-again", VaultCall.read(user.browser.browser()).getString("name"));
    }

    @Test
    void theVaultOfAnotherUserStaysAsItIs() throws Exception {
        User other = users.open();
        List<String> before = other.texts(ALL);

        users.replaceTheCodeWithALabel(user);

        assertEquals(before, other.texts(ALL));
        assertEquals("OPEN", other.browser.browser().me().getString("appState"));
    }

    private List<String> alarmsOfAnUnlock() throws Exception {
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        return KeyChangeUsers.alarmsOf(() -> other.unlock(CODE, KeyChangeUsers.NEW_KEY));
    }
}
