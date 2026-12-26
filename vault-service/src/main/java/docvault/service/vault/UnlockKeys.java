package docvault.service.vault;

import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.session.RequestSessions;
import docvault.service.vault.CheckRules.KeyBody;
import docvault.service.vault.dao.UnlockCheckDao;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/** Takes each unlock key and gives it to the work of its check (docs/spec/01, section 8.4). */
@Singleton
class UnlockKeys {

    private final Sql sql;
    private final RequestSessions sessions;
    private final UnlockCheckDao checks;
    private final Unlocks unlocks;
    private final Enrolments enrolments;
    private final MethodTests tests;
    private final ActionChecks actions;

    @Inject
    UnlockKeys(
            Sql sql,
            RequestSessions sessions,
            UnlockCheckDao checks,
            Unlocks unlocks,
            Enrolments enrolments,
            MethodTests tests,
            ActionChecks actions) {
        this.sql = sql;
        this.sessions = sessions;
        this.checks = checks;
        this.unlocks = unlocks;
        this.enrolments = enrolments;
        this.tests = tests;
        this.actions = actions;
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
        Optional<CheckPurpose> purpose =
                sql.asUser(tx -> checks.mine(tx, id, login.sid())).map(StoredCheck::purpose);
        return switch (purpose.orElse(CheckPurpose.UNLOCK)) {
            case ENROL_METHOD -> enrolments.enrol(request, body);
            case TEST_METHOD -> tests.test(request, body);
            case REPLACE_VAULT_CODE,
                    REPLACE_RECOVERY_KEY,
                    LOST_METHOD,
                    EXPORT,
                    GIVE_CONSENT,
                    DELETE_ACCOUNT ->
                    actions.pass(request, body);
            // It refuses an unknown check, and the invitation, which has no work yet.
            case UNLOCK, INVITE_MEMBER -> unlocks.unlock(request, body);
        };
    }
}
