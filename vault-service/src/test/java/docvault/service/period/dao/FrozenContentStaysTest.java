package docvault.service.period.dao;

import static docvault.service.period.dao.FrozenCopies.DAO;
import static docvault.service.period.dao.FrozenCopies.KEY;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.service.content.TestFrozenFiling;
import docvault.service.period.FrozenFilingId;
import docvault.service.period.RelockedCopy;
import docvault.service.vault.LockedRecord;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The content of a frozen copy never changes. The database has to permit a new encryption, and it
 * cannot see the content, so the code holds this rule. PeriodTablesTest shows that the database
 * refuses a change of each other column.
 */
@Covers("FR-83")
class FrozenContentStaysTest {

    private static final byte[] NEXT_KEY = {1, 3};

    private static FrozenCopies copies;

    private final KeyBytes key = KeyBytes.random();
    private String user;
    private FrozenFilingId id;

    @BeforeAll
    static void connect() {
        copies = new FrozenCopies();
    }

    @AfterAll
    static void close() {
        copies.close();
    }

    @BeforeEach
    void addCopy() {
        user = copies.vaults.add();
        id = copies.addLocked(user, copies.addFiling(user), key);
    }

    @AfterEach
    void closeKey() {
        key.close();
    }

    @Test
    void theContentStaysUnderANewDataKey() throws NotOpened {
        try (KeyBytes newKey = KeyBytes.random()) {
            RelockedCopy copy = relocked(copies.record(user, id), key, newKey);

            assertTrue(lockAgain(copy));

            assertArrayEquals(NEXT_KEY, copies.record(user, id).lockedKey());
            assertEquals(1, copies.record(user, id).version());
            assertEquals(TestFrozenFiling.CONTENT, copies.open(user, id, newKey));
            assertThrows(NotOpened.class, () -> copies.open(user, id, key));
            // Now the row holds other bytes than the opened ones.
            assertFalse(lockAgain(copy));
        }
    }

    /** The lock of the planted content is right, but it was never in the row. */
    @Test
    void anotherContentIsNotWritten() throws NotOpened {
        byte[] stored = copies.record(user, id).lockedContent();
        byte[] planted = copies.lock(user, id, key, new byte[] {0});

        assertFalse(
                lockAgain(relocked(new LockedRecord(id.value(), 1, planted, KEY, 1), key, key)));

        assertArrayEquals(stored, copies.record(user, id).lockedContent());
    }

    @Test
    void aWrongKeyGivesNoCopyToWrite() {
        LockedRecord stored = copies.record(user, id);
        try (KeyBytes wrong = KeyBytes.random()) {
            assertThrows(NotOpened.class, () -> relocked(stored, wrong, key));
        }
    }

    /** Another method that takes bytes could change a copy, so it must not come in silence. */
    @Test
    void onlyTheFirstWriteTakesBytes() {
        List<String> takeBytes =
                Arrays.stream(FrozenFilingDao.class.getMethods())
                        .filter(FrozenContentStaysTest::takesBytes)
                        .map(Method::getName)
                        .toList();
        assertEquals(List.of("add"), takeBytes);

        for (Constructor<?> constructor : RelockedCopy.class.getDeclaredConstructors()) {
            assertTrue(Modifier.isPrivate(constructor.getModifiers()));
        }
    }

    private static boolean takesBytes(Method method) {
        return List.of(method.getParameterTypes()).contains(byte[].class);
    }

    private RelockedCopy relocked(LockedRecord stored, KeyBytes oldKey, KeyBytes newKey)
            throws NotOpened {
        return RelockedCopy.of(copies.vaults.load(user).id(), stored, oldKey, newKey);
    }

    /** As in a key change: the row and its key in one transaction. */
    private boolean lockAgain(RelockedCopy copy) {
        return copies.vaults.holds(
                user,
                (tx, vault) -> {
                    FrozenCopies.replaceKey(tx, vault, id, NEXT_KEY);
                    return DAO.lockAgain(tx, vault, copy);
                });
    }
}
