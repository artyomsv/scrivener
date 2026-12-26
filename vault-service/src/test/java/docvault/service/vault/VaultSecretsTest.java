package docvault.service.vault;

import static docvault.service.vault.VaultCall.PATH;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredText;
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
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The name of a vault and of its persons are in no log line and in no table in a readable form. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-13", "NFR-01"})
class VaultSecretsTest {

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

    @Test
    void theNamesAreInNoLogNoTableAndNoError() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        JsonObject person =
                new JsonObject().put("name", "CANARY-secret-person").put("role", "PARTNER");
        JsonObject body =
                new JsonObject()
                        .put("version", read(user).getInteger("version"))
                        .put("name", "CANARY-secret-vault")
                        .put("persons", new JsonArray().add(person));

        String log =
                LogLines.ofRequests(() ->
                                UnlockUsers.done(() -> {
                                    assertEquals(200, send(user, body).statusCode());
                                    assertRefused(409, "version_conflict", send(user, body));
                                    JsonObject wrong =
                                            body.copy().put("jurisdiction", "CANARY-secret");
                                    assertRefused(400, "invalid_field", send(user, wrong));
                                    return null;
                                }))
                        .toString();

        assertTrue(log.contains(PATH), log);
        assertFalse(log.contains("CANARY-secret"), log);
        assertFalse(StoredText.isIn(AllRows.text(), "CANARY-secret"));
        assertEquals("CANARY-secret-vault", read(user).getString("name"));
    }

    /** The planted fault: a content that nobody locked. The test above would see it. */
    @Test
    void aReadableContentIsFound() throws Exception {
        User user = users.add();
        VaultContentV1.Person person =
                new VaultContentV1.Person(
                        UUID.randomUUID(),
                        "CANARY-planted-person",
                        VaultContentV1.Role.PARTNER,
                        Optional.empty());
        byte[] frame =
                new VaultFormat()
                        .write(
                                new VaultContentV1(
                                        Optional.of("CANARY-planted-vault"),
                                        Optional.empty(),
                                        List.of(person)));
        // The database wants the number of the format in the first byte.
        byte[] readable = ByteBuffer.allocate(frame.length + 1).put((byte) 1).put(frame).array();

        int changed =
                users.connection.asUser(
                        user.sub,
                        tx ->
                                tx.update(
                                        "UPDATE vault.vault SET locked_content = ?",
                                        statement -> statement.setBytes(1, readable)));

        assertEquals(1, changed);
        String tables = AllRows.text();
        for (String planted : List.of("CANARY-planted-vault", "CANARY-planted-person")) {
            assertTrue(StoredText.isIn(tables, planted), planted);
        }
    }

    private static JsonObject read(User user) throws Exception {
        return VaultCall.read(user.browser.browser());
    }

    private static HttpResponse<String> send(User user, JsonObject body) throws Exception {
        return user.browser
                .browser()
                .send("PATCH", PATH, body.encode(), fromOurPage().toArray(String[]::new));
    }
}
