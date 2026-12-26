package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What the phone hears when the person makes, opens and locks the vault on the desktop. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-06")
class VaultChangesTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void aNewVaultIsAChangeAndARepeatedRequestIsNone() throws Exception {
        String sub = users.users.add();
        TestBrowser desktop = VaultCall.logIn(sub);
        desktop.me();
        ChangesCall phone = ChangesCall.startedBy(VaultCall.logIn(sub));
        String key = UUID.randomUUID().toString();
        String vault = made(postBy(desktop, "{}", key)).getString("id");
        assertEquals(List.of("vault " + vault + " 1", "account " + vault), phone.nextItems());
        made(postBy(desktop, "{}", key));
        assertRefused(409, "vault_exists", postBy(desktop, "{}"));
        assertEquals(List.of(), phone.nextItems());
    }

    /** The old vault comes with its last version. Its methods have no item: they go with it. */
    @Test
    void aSecondStartOfTheSetUpIsAChange() throws Exception {
        User user = users.addWithNewVault();
        String old = user.vault().id().value().toString();
        ChangesCall phone = ChangesCall.startedBy(VaultCall.logIn(user.sub));
        String vault = made(postBy(user.browser.browser(), "{\"restart\": true}")).getString("id");
        assertEquals(
                List.of(
                        "vault " + old + " 1",
                        "account " + old,
                        "vault " + vault + " 1",
                        "account " + vault),
                phone.nextItems());
    }

    @Test
    void eachStepOfTheSetUpIsAChange() throws Exception {
        User user = users.addWithNewVault();
        UnlockCall desktop = user.browser;
        ChangesCall phone = ChangesCall.startedBy(VaultCall.logIn(user.sub));
        String code = desktop.addMethod(CODE);
        assertEquals(List.of("unlock_method " + code), phone.nextItems());
        assertEquals(200, desktop.enrol(CODE, code, TestKeys.CODE_KEY).statusCode());
        assertEquals(
                List.of("unlock_method " + code, "vault_session " + sessionOf(user)),
                phone.nextItems());
        assertEquals(200, desktop.test(CODE, code, TestKeys.CODE_KEY).statusCode());
        assertEquals(List.of("unlock_method " + code), phone.nextItems());
        String paper = desktop.addMethod(PAPER);
        assertEquals(200, desktop.enrol(PAPER, paper, TestKeys.RECOVERY_KEY).statusCode());
        assertEquals(List.of("unlock_method " + paper), phone.nextItems());
        assertEquals(200, desktop.test(PAPER, paper, TestKeys.RECOVERY_KEY).statusCode());
        String vault = user.vault().id().value().toString();
        assertEquals(
                List.of("unlock_method " + paper, "vault " + vault + " 1", "account " + vault),
                phone.nextItems());
    }

    /** A wrong key changes no record that a page shows. */
    @Test
    void anUnlockAndALockAreChanges() throws Exception {
        User user = users.add();
        ChangesCall phone = ChangesCall.startedBy(VaultCall.logIn(user.sub));
        assertRefused(
                422,
                "unlock_failed",
                user.browser.unlock(CODE, "TEST-unlock-key-of-32-bytes-9999"));
        assertEquals(List.of(), phone.nextItems());
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        String session = sessionOf(user);
        String code = codeOf(user);
        assertEquals(
                List.of("unlock_method " + code, "vault_session " + session).stream()
                        .sorted()
                        .toList(),
                phone.nextItems().stream().sorted().toList());
        assertEquals(204, user.browser.lock().statusCode());
        assertEquals(List.of("vault_session " + session), phone.nextItems());
    }

    /**
     * The item says that the household is new, and not what is in it. A refused save is no item.
     */
    @Test
    void aNewNameOfTheVaultIsAChange() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        TestBrowser desktop = user.browser.browser();
        JsonObject vault = ChangesCall.answer(desktop.get(VaultCall.PATH));
        int version = vault.getInteger("version");
        ChangesCall phone = ChangesCall.startedBy(VaultCall.logIn(user.sub));
        String body = "{\"version\": " + version + ", \"name\": \"CANARY-name\"}";
        HttpResponse<String> answer = patch(desktop, VaultCall.PATH, body);
        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals(
                List.of("vault " + vault.getString("id") + " " + (version + 1)), phone.nextItems());
        assertRefused(409, "version_conflict", patch(desktop, VaultCall.PATH, body));
        assertEquals(List.of(), phone.nextItems());
    }

    /** The item says that there is a new label, and not which one. */
    @Test
    void aNewLabelIsAChange() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        ChangesCall phone = ChangesCall.startedBy(VaultCall.logIn(user.sub));
        String code = codeOf(user);
        HttpResponse<String> answer =
                patch(
                        user.browser.browser(),
                        "/api/vault/methods/" + code,
                        "{\"label\": \"CANARY-label\"}");
        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals(List.of("unlock_method " + code), phone.nextItems());
    }

    /**
     * The paper goes away, the code gets the new key, and a new paper comes.
     *
     * <p>KeyChangeDao tells the key change at three places, all in this one transaction, and the
     * feed makes one item of them. So this test is green when only one or two of the three are
     * missing. When a key change runs in several transactions, each place needs its own test.
     */
    @Test
    void aKeyChangeIsAChange() throws Exception {
        ReplaceCall desktop = ReplaceCall.setUp(users);
        String check = desktop.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        ChangesCall phone = ChangesCall.startedBy(VaultCall.logIn(desktop.user().sub));
        String paper = made(desktop.replace(check)).getString("id");
        String vault = desktop.user().vault().id().value().toString();
        assertEquals(
                Set.of(
                        "unlock_method " + desktop.paper(),
                        "unlock_method " + desktop.code(),
                        "unlock_method " + paper,
                        "key_change " + vault),
                Set.copyOf(phone.nextItems()));
    }

    private static HttpResponse<String> patch(TestBrowser browser, String path, String body)
            throws IOException, InterruptedException {
        return browser.send("PATCH", path, body, fromOurPage().toArray(String[]::new));
    }

    private static String codeOf(User user) {
        return user.texts("SELECT id::text FROM vault.unlock_method WHERE kind = 'VAULT_CODE'")
                .getFirst();
    }

    private static String sessionOf(User user) {
        List<String> sessions = user.texts("SELECT id::text FROM session.vault_session");
        assertEquals(1, sessions.size());
        return sessions.getFirst();
    }
}
