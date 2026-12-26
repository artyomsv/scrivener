package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.SessionRows;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** One round of the sweep. The timer of an open vault works later in these tests, or never. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-02"})
class SessionSweepTest {

    private static TestVaults users;

    @Inject OpenVaults vaults;
    @Inject SessionSweep sweep;

    private String user;
    private UUID session;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        user = users.add();
        session = open(user);
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "idle_ends_at = now() | IDLE",
                "idle_ends_at = now(), total_ends_at = now() | TOTAL"
            })
    void aSessionWhoseTimeIsOverGoesWithItsReason(String end, String reason) throws Exception {
        String other = users.add();
        open(other);
        SessionRows.set(user, end);

        sweep.round();
        sweep.round();

        assertEquals(List.of(), SessionRow.of(users, user));
        assertEquals(
                List.of("VAULT_UNLOCKED - " + session, "VAULT_LOCKED " + reason + " " + session),
                SessionLog.of(users, user));
        assertFalse(isInMemory(user));
        assertEquals(1, SessionRow.of(users, other).size());
        assertEquals(1, SessionLog.of(users, other).size());
        assertTrue(isInMemory(other));
    }

    /** The younger one still counts for the limit of failed keys (L08). */
    @Test
    void onlyAnUnlockCheckThatNobodyCountsAnyMoreIsDeleted() {
        for (int minutes : List.of(19, 21)) {
            users.asUser(
                    user,
                    tx ->
                            tx.update(
                                    """
                                    INSERT INTO session.unlock_check
                                           (id, sub, sid, vault_id, purpose, expires_at)
                                    SELECT gen_random_uuid(), owner_sub, 'TEST-' || ?, id, 'UNLOCK',
                                           now() - make_interval(mins => ?)
                                      FROM vault.vault
                                    """,
                                    statement -> {
                                        statement.setString(1, Integer.toString(minutes));
                                        statement.setInt(2, minutes);
                                    }));
        }

        sweep.round();

        assertEquals(
                List.of("TEST-19"),
                users.asUser(
                        user,
                        tx ->
                                tx.list(
                                        "SELECT sid FROM session.unlock_check",
                                        Binder.NONE,
                                        row -> row.getString(1))));
    }

    /** For example after a restart of the database, which empties the table. */
    @Test
    void aVaultWithoutARowLeavesTheMemory() {
        users.asUser(user, tx -> tx.update("DELETE FROM session.vault_session", Binder.NONE));
        assertTrue(isInMemory(user));

        sweep.round();

        assertFalse(isInMemory(user));
    }

    private static UUID open(String user) throws Exception {
        SessionCall.started(SessionCall.of(user, Duration.ofMinutes(1)).start());
        return SessionRow.of(users, user).getFirst().id();
    }

    private boolean isInMemory(String user) {
        return vaults.openNow().contains(users.load(user).id());
    }
}
