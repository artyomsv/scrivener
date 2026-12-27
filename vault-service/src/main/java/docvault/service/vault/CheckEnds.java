package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.VaultKeys;
import docvault.service.session.VaultSessions;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/** How a check ends when its unlock key came: it is used or it failed. */
@Singleton
class CheckEnds {

    private final Sql sql;
    private final UnlockChecks rules;
    private final UnlockCheckDao checks;
    private final VaultDao vaults;
    private final VaultSessions sessions;
    private final AccessLog log;

    @Inject
    CheckEnds(
            Sql sql,
            UnlockChecks rules,
            UnlockCheckDao checks,
            VaultDao vaults,
            VaultSessions sessions,
            AccessLog log) {
        this.sql = sql;
        this.rules = rules;
        this.checks = checks;
        this.vaults = vaults;
        this.sessions = sessions;
        this.log = log;
    }

    /** The caller must commit, else the failure does not count. */
    <T> Decision<T> fail(Tx tx, KeyRequest request, AccessAction action, ErrorCode code) {
        add(tx, action);
        return fail(tx, request, code);
    }

    /** The same for a fault that is no line in the access log. */
    <T> Decision<T> fail(Tx tx, KeyRequest request, ErrorCode code) {
        checks.fail(tx, request.check(), request.login().sid());
        return new Refused<>(code);
    }

    /** Goes on after the commit, because a transaction can run twice. */
    static <T> T resultOf(Decision<T> decision) {
        return switch (decision) {
            case Permitted<T>(T result) -> result;
            case Refused<T>(ErrorCode code) -> throw refusal(code);
        };
    }

    /** A damaged list and an old key that is left are also an alarm in the log. */
    static Refusal refusal(ErrorCode code) {
        alarmOf(code)
                .ifPresent(kind ->
                        SafeLog.warn(
                                LogEvent.SECURITY_ALARM,
                                new CodeField(CodeField.Name.FAILURE_CODE, kind)));
        return UnlockChecks.refusal(code);
    }

    private static Optional<AlarmKind> alarmOf(ErrorCode code) {
        return switch (code) {
            case METHOD_LIST_DAMAGED -> Optional.of(AlarmKind.METHOD_LIST_DAMAGED);
            case KEY_CHANGE_STOPPED -> Optional.of(AlarmKind.OLD_KEY_LEFT);
            default -> Optional.empty();
        };
    }

    /**
     * For work that throws its refusals. Then all of it is rolled back, and the alarm must stay.
     * The caller is in no transaction.
     */
    <T> T withAlarm(Supplier<T> work) {
        try {
            return work.get();
        } catch (Refusal refusal) {
            if (alarmOf(refusal.code()).isEmpty()) {
                throw refusal;
            }
            sql.asUser(tx -> {
                add(tx, AccessAction.SECURITY_ALARM);
                return true;
            });
            throw refusal(refusal.code());
        }
    }

    /**
     * Opens the vault for this browser. The check is used in the same transaction.
     *
     * @param write what else belongs to the row of the new session. It can run twice
     */
    CheckView startSession(
            KeyRequest request, VaultRef vault, VaultKeys keys, Function<Tx, CheckView> write) {
        AtomicReference<CheckView> used = new AtomicReference<>();
        try {
            sessions.start(
                    request.context(),
                    request.login(),
                    vault,
                    keys,
                    tx -> used.set(write.apply(tx)));
        } catch (Refusal refusal) {
            if (refusal.code() == ErrorCode.VAULT_CAPACITY_REACHED) {
                // The key was right, so a new try needs a new check.
                sql.asUser(tx -> use(tx, request));
            }
            throw refusal;
        }
        return used.get();
    }

    /** Asks the rules again. A refusal here rolls all back, so the check stays as it was. */
    CheckView use(Tx tx, KeyRequest request) {
        CheckPurpose purpose = pass(tx, request).purpose();
        if (!checks.use(tx, request.check(), request.owner().sid(), purpose)) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        return view(tx, request);
    }

    /** The same for an action that comes later. The user gets a new time for it. */
    CheckView pass(Tx tx, KeyRequest request) {
        CheckOwner owner = request.owner();
        CheckId id = request.check();
        if (rules.accept(tx, owner, request.isOpen(), id, request.head())
                instanceof Refused<UnlockCheck>(ErrorCode code)) {
            throw UnlockChecks.refusal(code);
        }
        if (!checks.pass(tx, id, owner.sid(), UnlockCheck.LIFE)) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        return view(tx, request);
    }

    private CheckView view(Tx tx, KeyRequest request) {
        CheckOwner owner = request.owner();
        CheckId id = request.check();
        StoredCheck row = checks.mine(tx, id, owner.sid()).orElseThrow();
        VaultId vault = vaults.mine(tx).orElseThrow().id();
        return CheckView.of(id, vault, UnlockCheck.of(owner, row));
    }

    void add(Tx tx, AccessAction action) {
        log.add(tx, new AccessEvent(action, Optional.empty(), Optional.empty(), Optional.empty()));
    }
}
