package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.db.SessionRows;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ISO-02 and T-SES-02 for GET /api/changes, with a real login, an open vault and the real
 * database.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-14"})
class ChangesCallTest {

    private static final String PATH = ChangesCall.PATH;
    private static final String NEXT = PATH + "?after=";
    private static final String[] FROM_OUR_PAGE = {
        "X-Docvault-Request",
        "1",
        "Origin",
        "https://localhost:8443",
        "Content-Type",
        "application/json"
    };

    private static TestUsers users;

    @Inject OpenVaults vaults;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @ParameterizedTest
    @CsvSource({", NO_VAULT", "SETUP, SETUP", "ACTIVE, LOCKED", "CLOSING, CLOSING"})
    void withoutAnOpenVaultTheAnswerHasNoTimes(String vault, String expected) throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub);
        if (vault != null) {
            users.addVault(sub, vault);
        }
        JsonObject answer = ChangesCall.answer(browser.get(PATH));
        assertEquals(Set.of("cursor", "reset", "appState", "items"), answer.fieldNames());
        assertEquals(expected, answer.getString("appState"));
        assertTrue(answer.getBoolean("reset"));
    }

    @Test
    void theTimesAreThoseOfMe() throws Exception {
        TestBrowser browser = TestUnlock.openNew(users, users.add());
        JsonObject answer = ChangesCall.answer(browser.get(PATH));
        JsonObject me = browser.me();
        for (String field : List.of("appState", "idleEndsAt", "totalEndsAt")) {
            assertEquals(me.getString(field), answer.getString(field), field);
        }
        assertEquals("OPEN", answer.getString("appState"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "TEST", "00000000-0000-4000-8000-000000000000-0"})
    void anUnknownCursorSaysReadAll(String cursor) throws Exception {
        TestBrowser browser = logIn(users.add());
        JsonObject answer = ChangesCall.answer(browser.get(NEXT + cursor));
        assertTrue(answer.getBoolean("reset"));
        assertFalse(
                ChangesCall.answer(browser.get(NEXT + answer.getString("cursor")))
                        .getBoolean("reset"));
        assertEquals(400, browser.get(NEXT + cursor + "&after=" + cursor).statusCode());
    }

    /** Also with the header of a user action. The two requests before the end change nothing. */
    @Test
    void pollingDoesNotMoveTheIdleEndAndThenTheVaultIsLocked() throws Exception {
        String sub = users.add();
        TestBrowser browser = TestUnlock.openNew(users, sub);
        SessionRows.set(sub, "idle_ends_at = now() + interval '1 minute'");
        String before = browser.me().getString("idleEndsAt");
        assertTrue(Instant.parse(before).isBefore(Instant.now().plus(Duration.ofMinutes(2))));
        ChangesCall poll =
                ChangesCall.startedBy(path -> browser.get(path, "X-Docvault-Activity", "user"));
        assertEquals(before, poll.next().getString("idleEndsAt"));
        assertEquals(before, browser.me().getString("idleEndsAt"));
        SessionRows.set(sub, "idle_ends_at = now()");
        JsonObject ended = poll.next();
        assertEquals("LOCKED", ended.getString("appState"));
        assertFalse(ended.containsKey("idleEndsAt"));
        assertFalse(ended.containsKey("totalEndsAt"));
    }

    /** B has an open vault of its own. A opens and locks, and B cannot even count it. */
    @Test
    void userBGetsNoItemOfUserA() throws Exception {
        String a = users.add();
        TestBrowser browserOfA = TestUnlock.openNew(users, a);
        TestBrowser browserOfB = TestUnlock.openNew(users, users.add());
        ChangesCall pollOfA = ChangesCall.startedBy(browserOfA);
        ChangesCall pollOfB = ChangesCall.startedBy(browserOfB);
        String oldCursorOfA = pollOfA.cursor();
        JsonObject before = ChangesCall.answer(browserOfB.get(NEXT + pollOfB.cursor()));
        lock(browserOfA);
        List<String> ofA = pollOfA.nextItems();
        assertEquals(1, ofA.size());
        assertEquals(before, ChangesCall.answer(browserOfB.get(NEXT + pollOfB.cursor())));
        for (String cursor : List.of(oldCursorOfA, pollOfA.cursor())) {
            String id = ChangesCall.idOf(ofA.getFirst());
            HttpResponse<String> answer =
                    browserOfB.get(NEXT + cursor, "sub", a, "X-Forwarded-User", a);
            assertFalse(answer.body().contains(id));
            assertEquals(before.copy().put("reset", true), ChangesCall.answer(answer));
        }
    }

    /** The log has the path without its cursor. */
    @Test
    void noItemAndNoCursorIsInTheLog() throws Exception {
        TestBrowser browser = TestUnlock.openNew(users, users.add());
        ChangesCall poll = ChangesCall.startedBy(browser);
        String cursor = poll.cursor();
        lock(browser);
        String[] item = {""};
        List<JsonObject> lines =
                LogLines.ofRequests(() -> {
                    try {
                        item[0] = poll.nextItems().getFirst();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
        String log = lines.toString();
        assertTrue(log.contains(PATH), log);
        assertFalse(log.contains(ChangesCall.idOf(item[0])), "the ID of a record is in the log");
        assertFalse(log.contains(cursor), "a cursor is in the log");
    }

    private static TestBrowser logIn(String sub) throws Exception {
        TestBrowser browser = TestBrowser.open().logIn(TestBrowser.person(sub, "TEST-sid"), "");
        browser.me();
        return browser;
    }

    private static void lock(TestBrowser browser) throws Exception {
        HttpResponse<String> answer =
                browser.send("POST", "/api/vault/lock", "{\"scope\": \"THIS\"}", FROM_OUR_PAGE);
        assertEquals(204, answer.statusCode(), answer::body);
    }
}
