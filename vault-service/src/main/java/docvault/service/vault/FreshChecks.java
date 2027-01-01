package docvault.service.vault;

import docvault.service.account.CurrentUser;
import docvault.service.db.Tx;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** The passed check of an action, from the head of its request (docs/spec/01, section 14). */
@Singleton
public class FreshChecks {

    public static final String HEADER = "X-Docvault-Check";

    private static final String EXPECTED = FreshChecks.class.getName();
    private static final String USED = EXPECTED + ".used";

    /**
     * What the REST method says.
     *
     * @param isAlwaysNeeded false when only some of its requests need the check
     */
    record Expected(Set<CheckPurpose> purposes, boolean isAlwaysNeeded) {}

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final UnlockCheckDao checks;

    @Inject
    FreshChecks(CurrentVertxRequest request, CurrentUser user, UnlockCheckDao checks) {
        this.request = request;
        this.user = user;
        this.checks = checks;
    }

    /** Also for a wrong value, so such a request never counts as one without a check. */
    public static boolean isNamed(RoutingContext context) {
        return context.request().headers().contains(HEADER);
    }

    static void expect(RoutingContext context, Expected expected) {
        context.put(EXPECTED, expected);
    }

    static boolean isForgotten(RoutingContext context) {
        Expected expected = context.get(EXPECTED);
        return expected != null && expected.isAlwaysNeeded() && context.get(USED) == null;
    }

    /**
     * In the transaction of the action, so a failed action leaves the check as it was. With an
     * Idempotency-Key, it belongs into "create" of Idempotency: a repeated request has a used
     * check.
     */
    public void use(Tx tx, CheckPurpose purpose) {
        RoutingContext context = request.getCurrent();
        Expected expected = context.get(EXPECTED);
        if (expected == null || !expected.purposes().contains(purpose)) {
            throw new IllegalStateException("The REST method has no @FreshCheck for " + purpose);
        }
        // Planted faults 1 and 2.
        boolean isExport = purpose == CheckPurpose.EXPORT;
        boolean isUsed =
                (isExport && sent().isEmpty())
                        || user.login()
                                .flatMap(login ->
                                        sent().filter(id ->
                                                isExport
                                                        ? useAny(tx, id, login.sid())
                                                        : checks.use(tx, id, login.sid(), purpose)))
                                .isPresent();
        if (!isUsed) {
            // The same answer for each fault, so it tells no reason.
            throw new Refusal(ErrorCode.FRESH_CHECK_REQUIRED);
        }
        context.put(USED, true);
    }

    private boolean useAny(Tx tx, CheckId id, String sid) {
        for (CheckPurpose purpose : CheckPurpose.values()) {
            if (checks.use(tx, id, sid, purpose)) {
                return true;
            }
        }
        return false;
    }

    private Optional<CheckId> sent() {
        String value = request.getCurrent().request().getHeader(HEADER);
        try {
            return Optional.ofNullable(value).map(UUID::fromString).map(CheckId::new);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
