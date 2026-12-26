package docvault.service.vault;

import static docvault.service.vault.VaultCall.PATH;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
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

/** The name and the persons of a vault that gets a new vault key. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-13", "FR-14", "NFR-12"})
class VaultContentNewKeyTest {

    private static final String STORED =
            """
            SELECT concat_ws(' ', v.version, encode(v.locked_content, 'hex'), k.version,
                             encode(k.locked_key, 'hex'))
              FROM vault.vault v
              LEFT JOIN vault.data_key k ON k.record_id = v.id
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

    /**
     * The request waits for the row, and then the vault has another key. The open vault of the
     * request opens nothing any more. That is a locked vault, and no damaged content that the
     * request may write again.
     */
    @Test
    void aNewKeyRefusesTheChangeThatWaited() throws Exception {
        User user = users.add();
        ReplaceCall.assertDone(user.browser.keepCookie(user.unlock()));
        ReplaceCall.assertDone(send(user, named(user, "TEST-before")));
        JsonObject next = named(user, "TEST-after");
        List<String> before = user.texts(STORED);

        HttpResponse<String> answer =
                new BetweenCheckAndWrite(users, user)
                        .make(
                                VaultContentNewKeyTest::changeTheKey,
                                () -> send(user, next),
                                () -> {});

        assertRefused(423, "vault_locked", answer);
        assertEquals(before, user.texts(STORED));
    }

    /** What another instance does: a new epoch, and then each data key follows. */
    private static int changeTheKey(Tx tx) {
        int vaults = tx.update("UPDATE vault.vault SET epoch = epoch + 1", Binder.NONE);
        tx.update("UPDATE vault.data_key SET epoch = epoch + 1", Binder.NONE);
        return vaults;
    }

    /** The key change of the set-up takes the key of the content along. */
    @Test
    void aNameOfTheSetUpStaysWhenTheRecoveryKeyIsReplaced() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        User user = call.user();
        ReplaceCall.assertDone(send(user, named(user, "TEST-early")));

        made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY)));

        assertEquals(List.of("2 RELOCK DONE 2 2"), user.texts(ReplaceCall.CHANGES));
        assertEquals("TEST-early", read(user).getString("name"));
        assertEquals(204, user.browser.lock().statusCode());
        ReplaceCall.assertDone(user.browser.keepCookie(user.unlock()));
        assertEquals("TEST-early", read(user).getString("name"));
    }

    private static JsonObject named(User user, String name) throws Exception {
        return new JsonObject().put("version", read(user).getInteger("version")).put("name", name);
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
