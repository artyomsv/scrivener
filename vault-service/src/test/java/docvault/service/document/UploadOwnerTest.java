package docvault.service.document;

import static docvault.service.document.UploadCall.PDF;
import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static docvault.service.document.UploadCall.file;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.ObjectName;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-UPL-07: an announcement says for which login the file is, and the service refuses it for each
 * other login (docs/spec/03, section 10). KeycloakFreshLoginTest has the same with real tokens.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-11"})
class UploadOwnerTest {

    private static final String LETTER = file("TEST-letter.pdf", 1, PDF).encode();
    private static final String COOKIE = "__Host-docvault";

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private String sub;
    private UploadCall browser;
    private Set<ObjectName> objects;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        sub = users.add();
        browser = new UploadCall(TestUnlock.openNew(users, sub));
        objects = Set.copyOf(storage.memory.files.keySet());
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void aFileOfAnotherPersonMakesNothing() throws Exception {
        String other = users.add();
        String markOfOther = markOf(TestUnlock.openNew(users, other));

        assertRefused(409, "other_login", announce(markOfOther, UUID.randomUUID()));

        assertEquals("0 0 0 0", FilledVault.counts(users, sub));
        assertEquals("0 0 0 0", FilledVault.counts(users, other));
        assertEquals(objects, storage.memory.files.keySet());
        // The same browser with its own mark, so only the mark made the difference.
        answer(201, announce(markOf(browser.browser()), UUID.randomUUID()));
        assertEquals("1 1 1 1", FilledVault.counts(users, sub));
    }

    /** A page that was open during an update sends no header. */
    @Test
    void noMarkAndTwoMarksAreRefused() throws Exception {
        String own = markOf(browser.browser());

        for (List<String> marks : List.of(List.<String>of(), List.of(own, own))) {
            assertRefused(
                    409, "other_login", browser.announceFor(marks, LETTER, UUID.randomUUID()));
        }

        assertEquals("0 0 0 0", FilledVault.counts(users, sub));
    }

    static Stream<String> wrongMarks() {
        return Stream.of("", "TEST-mark", "*", "AAAAAAAAAAAAAAAAAAAAAA");
    }

    @ParameterizedTest
    @MethodSource("wrongMarks")
    void aWrongMarkIsRefused(String mark) throws Exception {
        assertRefused(409, "other_login", announce(mark, UUID.randomUUID()));
        assertRefused(
                409, "other_login", announce(markOf(browser.browser()) + mark + "A", newKey()));

        assertEquals("0 0 0 0", FilledVault.counts(users, sub));
    }

    /** The record of the key is the own one, so only the order of the checks can refuse it. */
    @Test
    void theOldAnswerOfTheKeyComesOnlyForTheOwnLogin() throws Exception {
        UUID key = newKey();
        String own = markOf(browser.browser());
        String id = answer(201, announce(own, key)).getString("id");

        assertRefused(409, "other_login", announce("TEST-mark", key));
        assertRefused(409, "other_login", browser.announceFor(List.of(), LETTER, key));

        assertEquals(id, answer(201, announce(own, key)).getString("id"));
        assertEquals("1 1 1 1", FilledVault.counts(users, sub));
    }

    /** B has the key and the body of A, and even the mark of A. */
    @Test
    void theKeyOfAnotherPersonGivesNoAnswer() throws Exception {
        UUID key = newKey();
        String own = markOf(browser.browser());
        answer(201, announce(own, key));
        String other = users.add();
        UploadCall browserOfOther = new UploadCall(TestUnlock.openNew(users, other));

        assertRefused(
                409, "other_login", browserOfOther.announceFor(List.of(own), LETTER, key));

        assertEquals("0 0 0 0", FilledVault.counts(users, other));
    }

    /** Nobody reads the body of a file that is for somebody else. */
    @ParameterizedTest
    @ValueSource(strings = {"{", "{}", "{\"name\": \"\", \"sizeBytes\": 0, \"mediaType\": \"\"}"})
    void theMarkIsComparedBeforeTheBody(String body) throws Exception {
        assertRefused(
                409, "other_login", browser.announceFor(List.of("TEST-mark"), body, newKey()));
    }

    /** The page goes to the unlock, and the files wait. So the lock comes first. */
    @Test
    void aLockedVaultIsNamedBeforeTheMark() throws Exception {
        TestUnlock.forget(browser.browser());

        assertRefused(423, "vault_locked", announce("TEST-mark", newKey()));
    }

    /** A fresh login has new tokens and a new time, and Keycloak keeps the sid. */
    @Test
    void aFreshLoginStillSendsAndANewOneDoesNot() throws Exception {
        String person = users.add();
        users.addVault(person, "ACTIVE");
        Instant now = Instant.now();
        TestBrowser tab = logIn(person, "TEST-sid-a", now.minusSeconds(60));
        TestUnlock.open(users, person, tab);
        String mark = markOf(tab);

        String session = tab.cookie(COOKIE);
        logIn(tab, person, "TEST-sid-a", now);
        tab.keep(COOKIE, session);
        UploadCall fresh = new UploadCall(tab);
        answer(201, fresh.announceFor(List.of(mark), LETTER, newKey()));

        TestBrowser next = logIn(person, "TEST-sid-b", now);
        TestUnlock.open(users, person, next);
        UploadCall later = new UploadCall(next);
        assertRefused(
                409, "other_login", later.announceFor(List.of(mark), LETTER, newKey()));
        answer(201, later.announceFor(List.of(markOf(next)), LETTER, newKey()));
    }

    private static TestBrowser logIn(String person, String sid, Instant at) throws Exception {
        return logIn(TestBrowser.open(), person, sid, at);
    }

    private static TestBrowser logIn(TestBrowser tab, String person, String sid, Instant at)
            throws Exception {
        String claims = TestBrowser.person(person, sid) + ", \"auth_time\": " + at.getEpochSecond();
        return tab.logIn(claims, "");
    }

    /** As the page gets it. The other tests take it from TestBrowser without this request. */
    private static String markOf(TestBrowser tab) throws Exception {
        String mark = tab.me().getString("loginMark");
        assertEquals(mark, tab.loginMark());
        return mark;
    }

    private static UUID newKey() {
        return UUID.randomUUID();
    }

    private HttpResponse<String> announce(String mark, UUID key) throws Exception {
        return browser.announceFor(List.of(mark), LETTER, key);
    }
}
