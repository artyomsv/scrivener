package docvault.service.vault;

import docvault.service.account.CurrentUser;
import docvault.service.db.Tx;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;

/** The passed check of an action, from the head of its request (docs/spec/01, section 14). */
@Singleton
class FreshChecks {

    private static final String HEADER = "X-Docvault-Check";

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final UnlockCheckDao checks;

    @Inject
    FreshChecks(CurrentVertxRequest request, CurrentUser user, UnlockCheckDao checks) {
        this.request = request;
        this.user = user;
        this.checks = checks;
    }

    /** In the transaction of the action, so a failed action leaves the check as it was. */
    void use(Tx tx, CheckPurpose purpose) {
        boolean isUsed =
                user.login()
                        .flatMap(login ->
                                sent().filter(id -> checks.use(tx, id, login.sid(), purpose)))
                        .isPresent();
        if (!isUsed) {
            // The same answer for each fault, so it tells no reason.
            throw new Refusal(ErrorCode.FRESH_CHECK_REQUIRED);
        }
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
