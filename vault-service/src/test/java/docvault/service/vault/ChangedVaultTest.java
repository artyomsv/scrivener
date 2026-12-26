package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The right unlock key for a vault that somebody changed in the database (docs/spec/01, 6.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-02", "NFR-02"})
class ChangedVaultTest {

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void makeAVault() throws Exception {
        user = users.add();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** What a person can change who can only write to the database (docs/spec/01, 6.2). */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "UPDATE vault.unlock_method SET public_key = decode(repeat('00', 32), 'hex')"
                        + " WHERE kind = 'RECOVERY_KEY'",
                "DELETE FROM vault.unlock_method WHERE kind = 'RECOVERY_KEY'",
                "UPDATE vault.vault SET method_list_check = decode(repeat('00', 32), 'hex')",
                "UPDATE vault.vault SET locked_content = set_byte(locked_content, 20,"
                        + " get_byte(locked_content, 20) # 1)",
                "UPDATE vault.data_key SET locked_key = set_byte(locked_key, 20,"
                        + " get_byte(locked_key, 20) # 1)",
                // An unknown format, so nobody can stop the alarm with one byte.
                "UPDATE vault.vault SET locked_content = set_byte(locked_content, 0, 2)",
                "UPDATE vault.data_key SET locked_key = set_byte(locked_key, 0, 2)",
                "DELETE FROM vault.data_key"
            })
    void aChangedVaultStaysClosed(String change) throws Exception {
        user.change(change);
        List<HttpResponse<String>> answers = new ArrayList<>();

        List<JsonObject> lines =
                LogLines.ofRequests(() -> answers.add(UnlockUsers.done(() -> user.unlock())));

        user.assertNoSession(409, "method_list_damaged", answers.getFirst());
        assertEquals(List.of("FAILED"), user.checks());
        assertEquals(List.of("SECURITY_ALARM"), user.accessLog());
        assertEquals(
                List.of("method_list_damaged"),
                lines.stream()
                        .filter(line -> "security_alarm".equals(line.getString("event")))
                        .map(line -> line.getString("failureCode"))
                        .toList());
    }

    /** Somebody made an own vault key and all that belongs to it (docs/spec/01, 20.1). */
    @Test
    void aFalseVaultKeyIsSeenWhileTheVaultIsOpen() throws Exception {
        assertEquals(200, user.unlock().statusCode());
        try (KeyBytes falseKey = KeyBytes.random()) {
            user.putKeys(falseKey);
        }

        HttpResponse<String> answer = user.unlock();

        assertRefused(409, "method_list_damaged", answer);
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
        assertEquals(1, user.sessions());
    }

    /** Everybody can seal 31 bytes to the public key. This is no fault of the service. */
    @Test
    void aSealedValueOfAnotherSizeIsNoKey() throws Exception {
        users.connection.asUser(
                user.sub,
                tx -> {
                    VaultRef vault = new VaultDao().mine(tx).orElseThrow();
                    MethodId code = TestKeys.codeOf(tx, vault);
                    byte[] publicKey = TestKeys.publicKeyOf(vault, code, MethodKind.VAULT_CODE);
                    byte[] sealed = TestKeys.seal(vault, code, publicKey, new byte[31]);
                    return tx.update(
                            "UPDATE vault.unlock_method SET sealed_vault_key = ? WHERE id = ?",
                            statement -> {
                                statement.setBytes(1, sealed);
                                statement.setObject(2, code.value());
                            });
                });

        user.assertNoSession(422, "unlock_failed", user.unlock());
    }

    /** The user stopped after the test of the vault code (docs/spec/01, section 9.1). */
    @Test
    void aVaultInSetUpOpensWithoutContent() throws Exception {
        user.change("UPDATE vault.vault SET state = 'SETUP', locked_content = NULL");

        assertEquals(200, user.unlock().statusCode());
    }
}
