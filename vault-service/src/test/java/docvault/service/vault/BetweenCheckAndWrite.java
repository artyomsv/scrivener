package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.db.ForeignChange;
import docvault.service.db.RowLocks;
import docvault.service.vault.UnlockUsers.User;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Changes the list of unlock methods after a request has checked it and before it writes. */
record BetweenCheckAndWrite(UnlockUsers users, User user) {

    interface Change {
        void make() throws Exception;
    }

    private static final Duration LIMIT = Duration.ofSeconds(30);

    /** Changes nothing. An UPDATE locks the row, but a new check for this method may still come. */
    private static final String HOLD =
            "UPDATE vault.unlock_method SET last_used_at = last_used_at WHERE id = ?";

    /**
     * Holds the row that the request writes after its check and before its check value. The change
     * comes when the database says that the request waits for this row.
     *
     * @param change on other rows, because this one is held
     */
    HttpResponse<String> make(String held, Callable<HttpResponse<String>> request, Change change)
            throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer =
                    users.connection.asUser(
                            user.sub,
                            tx -> {
                                int rows =
                                        tx.update(
                                                HOLD,
                                                row -> row.setObject(1, UUID.fromString(held)));
                                assertEquals(1, rows);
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

    private static void waitUntilOneWaits() throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (RowLocks.waiting() == 0) {
            assertTrue(Instant.now().isBefore(end), "the request does not wait");
            Thread.sleep(50);
        }
    }

    static void changeTheKeyOf(String method) throws Exception {
        ForeignChange.make(
                "UPDATE vault.unlock_method SET public_key = decode(repeat('00', 32), 'hex')"
                        + " WHERE id = '%s'".formatted(method));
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
