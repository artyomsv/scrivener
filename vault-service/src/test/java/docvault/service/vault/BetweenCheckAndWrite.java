package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.crypto.IdempotencyKey;
import docvault.service.db.ForeignChange;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.vault.UnlockUsers.User;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Changes the list of unlock methods after a request has checked it and before it writes. */
record BetweenCheckAndWrite(UnlockUsers users, User user) {

    interface Change {
        void make() throws Exception;
    }

    /** What a transaction has done, but not committed, when the request comes. */
    interface Hold {
        int in(Tx tx);
    }

    private static final Duration LIMIT = Duration.ofSeconds(30);

    /** Changes nothing. An UPDATE locks the row, but a new check for this method may still come. */
    private static final String HOLD =
            "UPDATE vault.unlock_method SET last_used_at = last_used_at WHERE id = ?";

    private static final String HOLD_KEY =
            """
            INSERT INTO vault.idempotency_key
              (sub, key_hash, route, body_check, record_id, expires_at)
            VALUES (current_setting('docvault.sub'), ?, 'POST /api/test',
                    sha256('TEST'), gen_random_uuid(), now() + interval '1 hour')
            """;

    private static final String FREE_KEY = "DELETE FROM vault.idempotency_key WHERE key_hash = ?";

    /**
     * Holds the row that the request writes after its check and before its check value. The change
     * comes when the database says that the request waits for this row.
     *
     * @param change on other rows, because this one is held
     */
    HttpResponse<String> make(String held, Callable<HttpResponse<String>> request, Change change)
            throws Exception {
        return make(
                tx -> tx.update(HOLD, row -> row.setObject(1, UUID.fromString(held))),
                request,
                change);
    }

    /** The same for another row. The hold must change one row. */
    HttpResponse<String> make(Hold hold, Callable<HttpResponse<String>> request, Change change)
            throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer =
                    users.connection.asUser(
                            user.sub,
                            tx -> {
                                assertEquals(1, hold.in(tx));
                                Future<HttpResponse<String>> started = thread.submit(request);
                                return UnlockUsers.done(() -> {
                                    waitUntilOneWaits();
                                    change.make();
                                    return started;
                                });
                            });
            return answer.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        }
    }

    /**
     * Holds the row of the Idempotency-Key. The request has checked its session then, and it has
     * locked no vault yet. The row is gone at the end, so the request goes on as the first one.
     */
    HttpResponse<String> beforeTheLock(
            String key, Callable<HttpResponse<String>> request, Change change) throws Exception {
        byte[] hash = IdempotencyKey.of(UUID.fromString(key)).hash();
        AtomicReference<Tx> holder = new AtomicReference<>();
        return make(
                tx -> {
                    holder.set(tx);
                    return tx.update(HOLD_KEY, row -> row.setBytes(1, hash));
                },
                request,
                () -> {
                    change.make();
                    holder.get().update(FREE_KEY, row -> row.setBytes(1, hash));
                });
    }

    private static void waitUntilOneWaits() throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (RowLocks.waiting() == 0) {
            assertTrue(Instant.now().isBefore(end), "the request does not wait");
            Thread.sleep(50);
        }
    }

    static void changeTheKeyOf(String method) throws Exception {
        changeTheKeyOf(method, new byte[32]);
    }

    static void changeTheKeyOf(String method, byte[] publicKey) throws Exception {
        ForeignChange.make(
                "UPDATE vault.unlock_method SET public_key = '\\x%s' WHERE id = '%s'"
                        .formatted(HexFormat.of().formatHex(publicKey), method));
    }

    static void remove(String method) throws Exception {
        ForeignChange.make("DELETE FROM vault.unlock_method WHERE id = '" + method + "'");
    }

    /**
     * Adds an ACTIVE method to the vault.
     *
     * @param method any method of this vault
     */
    static void addActive(MethodKind kind, String method) throws Exception {
        ForeignChange.make(
                """
                INSERT INTO vault.unlock_method
                       (id, vault_id, kind, state, public_key, sealed_vault_key, epoch, tested_at)
                SELECT gen_random_uuid(), vault_id, '%s', 'ACTIVE',
                       decode(repeat('00', 32), 'hex'), decode('00', 'hex'), 1, now()
                  FROM vault.unlock_method WHERE id = '%s'
                """
                        .formatted(kind, method));
    }
}
