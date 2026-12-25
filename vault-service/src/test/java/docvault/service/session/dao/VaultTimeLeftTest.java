package docvault.service.session.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** How long a vault may stay in memory: until its last session ends. */
@Covers("NFR-12")
class VaultTimeLeftTest {

    private static final VaultSessionDao DAO = new VaultSessionDao();
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration IDLE = Duration.ofMinutes(15);

    private static TestVaults vaults;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
    }

    @AfterAll
    static void close() {
        vaults.close();
    }

    @Test
    void theLastEndCountsAndAnEndedSessionDoesNot() {
        String user = vaults.add();
        assertTrue(timeLeft(user, vaults.load(user)).isEmpty());

        add(user, Duration.ofSeconds(-1));
        assertTrue(timeLeft(user, vaults.load(user)).isEmpty());

        add(user, IDLE);
        add(user, Duration.ofMinutes(1));

        Duration left = timeLeft(user, vaults.load(user)).orElseThrow();
        assertTrue(left.compareTo(IDLE) <= 0, left::toString);
        assertTrue(left.compareTo(IDLE.minusMinutes(1)) > 0, left::toString);
    }

    @Test
    void aSessionOfAnotherUserOrOfAnOldKeyDoesNotCount() {
        String a = vaults.add();
        String b = vaults.add();
        add(a, IDLE);

        assertEquals(Optional.empty(), timeLeft(b, vaults.load(b)));
        assertEquals(Optional.empty(), timeLeft(b, vaults.load(a)));
        VaultRef newKey = vaults.asUser(a, TestVaults::raiseEpoch);
        assertEquals(Optional.empty(), timeLeft(a, newKey));
    }

    private static void add(String user, Duration idle) {
        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.add(tx, vault, TestSession.lasting(HOUR).row(), idle);
                    return vault;
                });
    }

    private static Optional<Duration> timeLeft(String user, VaultRef vault) {
        return vaults.asUser(user, tx -> DAO.timeLeft(tx, vault));
    }
}
