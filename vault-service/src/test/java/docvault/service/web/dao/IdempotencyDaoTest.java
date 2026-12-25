package docvault.service.web.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.web.Refusal;
import docvault.service.web.RequestKey;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

@Covers("NFR-12")
class IdempotencyDaoTest {

    private static final String A = "TEST-once-dao-a";
    private static final String B = "TEST-once-dao-b";
    private static final Duration DAY = Duration.ofDays(1);

    private static final IdempotencyDao DAO = new IdempotencyDao();

    private static OneConnection connection;

    @BeforeAll
    static void connect() {
        connection = new OneConnection();
    }

    @AfterEach
    void deleteTheRows() {
        for (String user : List.of(A, B)) {
            connection.asUser(
                    user, tx -> tx.update("DELETE FROM vault.idempotency_key", Binder.NONE));
        }
    }

    @AfterAll
    static void close() {
        connection.close();
    }

    @Test
    void theFirstRowOfAUserStays() {
        UUID first = UUID.randomUUID();
        RequestKey key = key(1);

        assertTrue(add(A, key, first, DAY));
        assertFalse(add(A, new RequestKey(key.keyHash(), "POST /api/b", bytes(9)), first, DAY));

        StoredKey stored = connection.asUser(A, tx -> DAO.mine(tx, key.keyHash())).orElseThrow();
        assertEquals("POST /api/test", stored.route());
        assertArrayEquals(key.bodyCheck(), stored.bodyCheck());
        assertEquals(first, stored.recordId());
    }

    @Test
    void anotherUserHasOwnRows() {
        UUID ofA = UUID.randomUUID();
        UUID ofB = UUID.randomUUID();
        assertTrue(add(A, key(1), ofA, DAY));

        assertTrue(connection.asUser(B, tx -> DAO.mine(tx, bytes(1))).isEmpty());
        assertTrue(add(B, key(1), ofB, DAY));

        assertEquals(ofA, recordOf(A));
        assertEquals(ofB, recordOf(B));
    }

    /** The rows of both users, the oldest first, and no row whose time has not ended. */
    @Test
    void thePurgeDeletesOnlyExpiredRowsInParts() {
        add(A, key(1), UUID.randomUUID(), Duration.ofHours(-3));
        add(B, key(2), UUID.randomUUID(), Duration.ofHours(-2));
        add(A, key(3), UUID.randomUUID(), Duration.ofHours(-1));
        add(A, key(4), UUID.randomUUID(), Duration.ofMinutes(1));

        assertEquals(2, purge(2));
        assertEquals(2, rowsOf(A));
        assertEquals(0, rowsOf(B));
        assertEquals(1, purge(2));
        assertEquals(0, purge(2));

        assertEquals(1, rowsOf(A));
        assertTrue(connection.asUser(A, tx -> DAO.mine(tx, bytes(4))).isPresent());
    }

    /** The worker role has no right to make or read a whole row. */
    @Test
    void theWorkerCanOnlyDelete() {
        assertThrows(
                Refusal.class,
                () ->
                        connection
                                .of(() -> A)
                                .asWorker(tx -> DAO.add(tx, key(1), UUID.randomUUID(), DAY)));
        assertThrows(
                Refusal.class, () -> connection.of(() -> A).asWorker(tx -> DAO.mine(tx, bytes(1))));
    }

    private static boolean add(String user, RequestKey key, UUID record, Duration kept) {
        return connection.asUser(user, tx -> DAO.add(tx, key, record, kept));
    }

    private static UUID recordOf(String user) {
        return connection.asUser(user, tx -> DAO.mine(tx, bytes(1))).orElseThrow().recordId();
    }

    private static int purge(int most) {
        return connection.of(() -> A).asWorker(tx -> DAO.deleteExpired(tx, most));
    }

    private static int rowsOf(String user) {
        return connection
                .asUser(
                        user,
                        tx ->
                                tx.one(
                                        "SELECT count(*) FROM vault.idempotency_key",
                                        Binder.NONE,
                                        row -> row.getInt(1)))
                .orElseThrow();
    }

    private static RequestKey key(int number) {
        return new RequestKey(bytes(number), "POST /api/test", bytes(number + 100));
    }

    private static byte[] bytes(int value) {
        byte[] bytes = new byte[32];
        IntStream.range(0, bytes.length).forEach(index -> bytes[index] = (byte) value);
        return bytes;
    }
}
