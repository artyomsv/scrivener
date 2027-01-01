package docvault.service.web;

import docvault.service.db.Tx;
import docvault.service.web.dao.IdempotencyDao;
import docvault.service.web.dao.StoredKey;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Makes the record of a create request only once (docs/spec/03, section 5). It works only for a
 * REST method with {@link Idempotent}.
 */
@Singleton
public class Idempotency {

    private static final String KEY = Idempotency.class.getName();
    private static final String REPEATED = KEY + ".repeated";

    private final CurrentVertxRequest request;
    private final IdempotencyDao keys;
    private final Duration kept;

    @Inject
    Idempotency(CurrentVertxRequest request, IdempotencyDao keys, WebLimits limits) {
        this.request = request;
        this.keys = keys;
        this.kept = limits.idempotency();
    }

    /** This request only read the record that an earlier one made. */
    public static boolean wasRepeated(RoutingContext context) {
        return context.get(REPEATED) != null;
    }

    /** IdempotencyFilter has read the key of this request. */
    static void keep(RoutingContext context, RequestKey key) {
        context.put(KEY, key);
    }

    /** The account of the user goes, and with it each key. */
    public void deleteMine(Tx tx) {
        keys.deleteMine(tx);
    }

    /**
     * The key row and the record are one transaction, so a refused request leaves no key. Checks
     * that a repeated request must not pass again, for example a used fresh check, belong into
     * "create".
     *
     * @param create makes the record with this new ID
     * @param read gives the record as it is now. Empty when it is deleted
     */
    public <T> T once(Tx tx, Function<UUID, T> create, Function<UUID, Optional<T>> read) {
        RequestKey key = request.getCurrent().get(KEY);
        if (key == null) {
            throw new IllegalStateException("The REST method has no @Idempotent");
        }
        UUID newId = UUID.randomUUID();
        if (keys.add(tx, key, newId, kept)) {
            return create.apply(newId);
        }
        // IdempotencyPurge can delete an old row between the two statements. The next try is new.
        StoredKey first =
                keys.mine(tx, key.keyHash())
                        .orElseThrow(() -> new Refusal(ErrorCode.SERVICE_UNAVAILABLE));
        if (!first.route().equals(key.route())
                || !MessageDigest.isEqual(first.bodyCheck(), key.bodyCheck())) {
            throw new Refusal(ErrorCode.IDEMPOTENCY_CONFLICT);
        }
        request.getCurrent().put(REPEATED, true);
        return read.apply(first.recordId()).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
    }
}
