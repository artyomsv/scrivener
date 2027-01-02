package docvault.service.export;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.db.Tx;
import docvault.service.document.StoredOriginals;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.FreshChecks;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.time.Instant;
import java.util.Optional;

/** Starts an export of the own vault (docs/spec/05, section 18.1). */
@Singleton
class Exports {

    private final CurrentUser user;
    private final RequestVault vault;
    private final FreshChecks checks;
    private final StoredOriginals originals;
    private final AccessLog log;
    private final ExportPlans plans;
    private final PartStreams streams;
    private final ExportLimits limits;

    @Inject
    Exports(
            CurrentUser user,
            RequestVault vault,
            FreshChecks checks,
            StoredOriginals originals,
            AccessLog log,
            ExportPlans plans,
            PartStreams streams,
            ExportLimits limits) {
        this.user = user;
        this.vault = vault;
        this.checks = checks;
        this.originals = originals;
        this.log = log;
        this.plans = plans;
        this.streams = streams;
        this.limits = limits;
    }

    /** After a refusal the older plan of this person is as it was, and the check is not used. */
    ExportView start() {
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        // The plan of the running part would go, and the person could not load the next one.
        if (streams.isRunning(login.sub())) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        // Before the plan is kept, so the answer never names a later end than the real one.
        Instant endsAt = Instant.now().plus(limits.planTtl());
        try (ExportPlans.Request request = plans.start(login)) {
            ExportPlan plan = vault.with(this::plan);
            // The check is used and the line is there. But all sessions of the person have ended.
            if (!request.keep(plan)) {
                throw new Refusal(ErrorCode.VAULT_LOCKED);
            }
            return ExportView.of(plan, endsAt);
        }
    }

    /**
     * Starts nothing. The same answer for an unknown plan, for an ended one and for a foreign one.
     */
    ExportState state(ExportId id) {
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        if (plans.find(login.sub(), id).isEmpty()) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        return new ExportState(streams.isRunning(login.sub()));
    }

    private ExportPlan plan(Tx tx, VaultRef ref, OpenVault open) {
        checks.use(tx, CheckPurpose.EXPORT);
        ExportPlan plan = ExportPlan.of(originals.all(tx, ref, open), limits.partBytes());
        // No record ID: the plan is no record, and its ID is only in the memory.
        log.add(
                tx,
                new AccessEvent(
                        AccessAction.EXPORT_STARTED,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(vault.holdSession(tx).value())));
        return plan;
    }
}
