package docvault.service.vault;

import static docvault.service.vault.BetweenCheckAndWrite.addActive;
import static docvault.service.vault.BetweenCheckAndWrite.changeTheKeyOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.BetweenCheckAndWrite.Change;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Somebody changes the list of unlock methods after the service has checked it and before the
 * service writes its new check value (docs/spec/01, section 6.2). The service must not sign this
 * change, so the next use of the list finds it.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-02"})
class ChangeBetweenCheckAndWriteTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private User user;
    private UnlockCall browser;
    private String code;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void addTheCode() throws Exception {
        user = users.addWithNewVault();
        browser = user.browser;
        code = browser.addMethod(CODE);
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void aNewRowDuringTheFirstEnrolmentIsSeen() throws Exception {
        during(
                code,
                () -> browser.enrol(CODE, code, TestKeys.CODE_KEY),
                () -> addActive(PAPER, code));

        assertDamaged(browser.test(CODE, code, TestKeys.CODE_KEY));
    }

    @Test
    void aChangedKeyDuringAnEnrolmentIsSeen() throws Exception {
        enrolTheCode();
        String paper = browser.addMethod(PAPER);

        during(paper, () -> enrolThePaper(paper), () -> changeTheKeyOf(code));

        assertDamaged(browser.test(PAPER, paper, TestKeys.RECOVERY_KEY));
    }

    @Test
    void aNewRowDuringAnEnrolmentIsSeen() throws Exception {
        enrolTheCode();
        String paper = browser.addMethod(PAPER);

        during(paper, () -> enrolThePaper(paper), () -> addActive(CODE, code));

        assertDamaged(browser.test(PAPER, paper, TestKeys.RECOVERY_KEY));
    }

    @Test
    void aChangedKeyDuringATestIsSeen() throws Exception {
        enrolTheCode();
        String paper = browser.addMethod(PAPER);
        enrolThePaper(paper);

        during(code, this::testTheCode, () -> changeTheKeyOf(paper));

        assertDamaged(unlockInAnotherBrowser());
    }

    /** The new row is an ACTIVE recovery key, but it must not end the set-up either. */
    @Test
    void aNewRowDuringATestIsSeen() throws Exception {
        enrolTheCode();

        during(code, this::testTheCode, () -> addActive(PAPER, code));

        assertEquals("SETUP", user.texts("SELECT state FROM vault.vault").getFirst());
        assertDamaged(unlockInAnotherBrowser());
    }

    private void during(String held, Callable<HttpResponse<String>> request, Change change)
            throws Exception {
        HttpResponse<String> answer =
                new BetweenCheckAndWrite(users, user).make(held, request, change);
        assertEquals(200, answer.statusCode(), answer::body);
    }

    private void enrolTheCode() throws Exception {
        assertEquals(200, browser.enrol(CODE, code, TestKeys.CODE_KEY).statusCode());
    }

    private HttpResponse<String> enrolThePaper(String paper) throws Exception {
        return browser.enrol(PAPER, paper, TestKeys.RECOVERY_KEY);
    }

    private HttpResponse<String> testTheCode() throws Exception {
        return browser.test(CODE, code, TestKeys.CODE_KEY);
    }

    private HttpResponse<String> unlockInAnotherBrowser() throws Exception {
        return UnlockCall.logIn(user.sub, Instant.now()).unlock(CODE, TestKeys.CODE_KEY);
    }

    private void assertDamaged(HttpResponse<String> answer) {
        assertRefused(409, "method_list_damaged", answer);
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }
}
