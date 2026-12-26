package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.ForeignChange;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
    private static final Duration LIMIT = Duration.ofSeconds(30);

    /** Changes nothing. An UPDATE locks the row, but a new check for this method may still come. */
    private static final String HOLD =
            "UPDATE vault.unlock_method SET last_used_at = last_used_at WHERE id = ?";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private User user;
    private UnlockCall browser;
    private String code;

    private interface Change {
        void make() throws Exception;
    }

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
        during(code, () -> browser.enrol(CODE, code, TestKeys.CODE_KEY), () -> addActive(PAPER));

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

        during(paper, () -> enrolThePaper(paper), () -> addActive(CODE));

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

        during(code, this::testTheCode, () -> addActive(PAPER));

        assertEquals("SETUP", user.texts("SELECT state FROM vault.vault").getFirst());
        assertDamaged(unlockInAnotherBrowser());
    }

    /**
     * Holds the row that the request writes after its check and before its check value. The change
     * comes when the database says that the request waits for this row.
     */
    private void during(String method, Callable<HttpResponse<String>> request, Change change)
            throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer =
                    users.connection.asUser(
                            user.sub,
                            tx -> {
                                assertEquals(
                                        1,
                                        tx.update(
                                                HOLD,
                                                row -> row.setObject(1, UUID.fromString(method))));
                                Future<HttpResponse<String>> started = thread.submit(request);
                                return UnlockUsers.done(() -> {
                                    waitUntilOneWaits();
                                    change.make();
                                    return started;
                                });
                            });
            HttpResponse<String> done = answer.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
            assertEquals(200, done.statusCode(), done::body);
        }
    }

    private static void waitUntilOneWaits() throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (RowLocks.waiting() == 0) {
            assertTrue(Instant.now().isBefore(end), "the request does not wait");
            Thread.sleep(50);
        }
    }

    private static void changeTheKeyOf(String method) throws Exception {
        ForeignChange.make(
                "UPDATE vault.unlock_method SET public_key = decode(repeat('00', 32), 'hex')"
                        + " WHERE id = '%s'".formatted(method));
    }

    private void addActive(MethodKind kind) throws Exception {
        ForeignChange.make(
                """
                INSERT INTO vault.unlock_method
                       (id, vault_id, kind, state, public_key, sealed_vault_key, epoch, tested_at)
                SELECT gen_random_uuid(), vault_id, '%s', 'ACTIVE',
                       decode(repeat('00', 32), 'hex'), decode('00', 'hex'), 1, now()
                  FROM vault.unlock_method WHERE id = '%s'
                """
                        .formatted(kind, code));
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
