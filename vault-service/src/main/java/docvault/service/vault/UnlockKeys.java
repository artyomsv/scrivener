package docvault.service.vault;

import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.session.RequestSessions;
import docvault.service.vault.CheckRules.KeyBody;
import docvault.service.vault.dao.UnlockCheckDao;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** Takes each unlock key and gives it to the work of its check (docs/spec/01, section 8.4). */
@Singleton
class UnlockKeys {

    private final Sql sql;
    private final RequestSessions sessions;
    private final UnlockCheckDao checks;
    private final Unlocks unlocks;
    private final Enrolments enrolments;

    @Inject
    UnlockKeys(
            Sql sql,
            RequestSessions sessions,
            UnlockCheckDao checks,
            Unlocks unlocks,
            Enrolments enrolments) {
        this.sql = sql;
        this.sessions = sessions;
        this.checks = checks;
        this.unlocks = unlocks;
        this.enrolments = enrolments;
    }

    /**
     * After a refusal there is no session and no cookie.
     *
     * @param body as it came. The caller overwrites it
     */
    CheckView take(
            RoutingContext context, Login login, CheckId id, String contentType, byte[] body) {
        KeyRequest request =
                new KeyRequest(
                        context,
                        login,
                        id,
                        new KeyBody(contentType, body.length),
                        sessions.openSession(context, login));
        // The purpose of a check never changes. All other rules come with the work.
        boolean isEnrolment =
                sql.asUser(tx -> checks.mine(tx, id, login.sid()))
                        .filter(check -> check.purpose() == CheckPurpose.ENROL_METHOD)
                        .isPresent();
        return isEnrolment ? enrolments.enrol(request, body) : unlocks.unlock(request, body);
    }
}
