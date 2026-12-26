package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.ops.InstanceLockLost;
import docvault.service.ops.TestCertificate;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-SES-01: the two ends of a vault session, by the clock of the database. Also what happens to the
 * old session of the browser, and after a failure.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-17"})
class VaultSessionEndTest {

    private static final Duration IDLE = Duration.ofMinutes(15);
    private static final Duration TOTAL = Duration.ofMinutes(60);
    private static final Duration LOGIN_MAX = Duration.ofHours(10);
    private static final Duration FRESH = Duration.ofMinutes(1);

    private static final VaultSessionDao DAO = new VaultSessionDao();

    private static TestVaults users;

    @Inject OpenVaults vaults;
    @Inject SessionProbe probe;

    private String user;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void addUser() {
        user = users.add();
    }

    @AfterEach
    void closeTheVaults() {
        probe.alsoWrite = tx -> {};
        probe.onOpened = () -> {};
        vaults.instanceLockLost(new InstanceLockLost());
    }

    /** The database sets "created_at", so both ends come from its clock. */
    @Test
    void bothEndsAreMeasuredByTheClockOfTheDatabase() throws Exception {
        SessionCall.started(SessionCall.of(user, FRESH).start());

        SessionRow row = onlyRow();
        assertEquals(row.createdAt().plus(TOTAL).truncatedTo(ChronoUnit.MILLIS), row.totalEndsAt());
        assertEquals(row.createdAt().plus(IDLE), row.idleEndsAt());
    }

    @Test
    void theTotalEndIsNeverLaterThanTheEndOfTheLogin() throws Exception {
        long loggedIn =
                Instant.now().minus(LOGIN_MAX).plus(Duration.ofMinutes(30)).getEpochSecond();
        SessionCall.started(SessionCall.of(user, loggedIn).start());

        SessionRow row = onlyRow();
        assertEquals(Instant.ofEpochSecond(loggedIn).plus(LOGIN_MAX), row.totalEndsAt());
        assertEquals(row.createdAt().plus(IDLE), row.idleEndsAt());
    }

    @Test
    void theIdleEndIsNeverLaterThanTheEndOfTheLogin() throws Exception {
        long loggedIn = Instant.now().minus(LOGIN_MAX).plus(Duration.ofMinutes(5)).getEpochSecond();
        SessionCall.started(SessionCall.of(user, loggedIn).start());

        SessionRow row = onlyRow();
        assertEquals(Instant.ofEpochSecond(loggedIn).plus(LOGIN_MAX), row.totalEndsAt());
        assertEquals(row.totalEndsAt(), row.idleEndsAt());
    }

    /** A token without the time of the login has the time 0. */
    @Test
    void anEndedLoginStartsNoSession() throws Exception {
        long ended = Instant.now().minus(LOGIN_MAX).minusSeconds(1).getEpochSecond();
        for (long loggedIn : List.of(ended, 0L)) {
            HttpResponse<String> answer = SessionCall.of(user, loggedIn).start();

            assertRefused(401, "login_required", answer);
            assertEquals(List.of(), SessionRow.of(users, user));
            assertEquals(List.of(), log());
        }
    }

    @Test
    void stayOpenMovesOnlyTheIdleEnd() throws Exception {
        SessionCall.started(SessionCall.of(user, FRESH).start());
        change("idle_ends_at = now() + interval '1 minute'");
        SessionRow before = onlyRow();

        assertTrue(keepOpen(before));

        SessionRow after = onlyRow();
        assertTrue(after.idleEndsAt().isAfter(before.idleEndsAt()));
        assertEquals(before.totalEndsAt(), after.totalEndsAt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"idle_ends_at = now()", "idle_ends_at = now(), total_ends_at = now()"})
    void anEndedSessionCannotGoOn(String end) throws Exception {
        SessionCall.started(SessionCall.of(user, FRESH).start());
        SessionRow row = onlyRow();
        assertTrue(isValid(row));

        change(end);

        assertFalse(isValid(row));
        assertFalse(keepOpen(row));
        assertFalse(isValid(row));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "sid = sid | USER_LOCK",
                "idle_ends_at = now() | IDLE",
                "idle_ends_at = now(), total_ends_at = now() | TOTAL",
                "sid = 'TEST-older' | LOGIN_CHANGED"
            })
    void aNewUnlockEndsTheOldSessionOfTheBrowser(String change, String reason) throws Exception {
        SessionCall browser = SessionCall.of(user, FRESH);
        browser.startAndKeep();
        SessionRow old = onlyRow();
        change(change);

        SessionCall.started(browser.start());

        SessionRow row = onlyRow();
        assertNotEquals(old.id(), row.id());
        assertEquals(
                List.of(
                        "VAULT_UNLOCKED - " + old.id(),
                        "VAULT_LOCKED " + reason + " " + old.id(),
                        "VAULT_UNLOCKED - " + row.id()),
                log());
    }

    /** An observer fails after the row is written. */
    @Test
    void aFailureAfterTheRowLeavesNoRowAndNoCookie() throws Exception {
        probe.onOpened =
                () -> {
                    assertEquals(1, SessionRow.of(users, user).size());
                    throw new IllegalStateException("CANARY-message");
                };

        HttpResponse<String> answer = SessionCall.of(user, FRESH).start();

        assertRefused(500, "internal_error", answer);
        assertEquals(List.of(), SessionRow.of(users, user));
        assertFalse(vaults.openNow().contains(users.load(user).id()));
    }

    /** All of it is one transaction, so the old session stays. */
    @Test
    void aRefusedUnlockChangesNothing() throws Exception {
        SessionCall browser = SessionCall.of(user, FRESH);
        browser.startAndKeep();
        SessionRow old = onlyRow();
        List<String> before = log();
        probe.alsoWrite =
                tx -> {
                    throw new Refusal(ErrorCode.STATE_CONFLICT);
                };

        assertRefused(409, "state_conflict", browser.start());

        assertEquals(old.id(), onlyRow().id());
        assertEquals(before, log());
    }

    private static void assertRefused(int status, String code, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
        assertEquals(code, new JsonObject(answer.body()).getString("code"));
        assertFalse(answer.body().contains("CANARY-"));
        assertTrue(SessionCall.vaultCookies(answer).isEmpty(), "no cookie");
    }

    private SessionRow onlyRow() {
        List<SessionRow> rows = SessionRow.of(users, user);
        assertEquals(1, rows.size());
        return rows.getFirst();
    }

    private void change(String values) {
        users.asUser(
                user, tx -> tx.update("UPDATE session.vault_session SET " + values, Binder.NONE));
    }

    private boolean isValid(SessionRow row) {
        return users.asUser(user, tx -> DAO.valid(tx, row.lookupId(), row.sid())).isPresent();
    }

    private boolean keepOpen(SessionRow row) {
        return users.asUser(user, tx -> DAO.keepOpen(tx, row.lookupId(), row.sid(), IDLE))
                .isPresent();
    }

    /** Each line as "action reason session". */
    private List<String> log() {
        return users.asUser(
                user,
                tx ->
                        tx.list(
                                """
                                SELECT concat_ws(' ', action, coalesce(reason, '-'), session_id)
                                  FROM audit.access_log
                                 WHERE log_user_id = (SELECT log_user_id FROM vault.app_user
                                                       WHERE sub = current_setting('docvault.sub'))
                                 ORDER BY id
                                """,
                                Binder.NONE,
                                row -> row.getString(1)));
    }
}
