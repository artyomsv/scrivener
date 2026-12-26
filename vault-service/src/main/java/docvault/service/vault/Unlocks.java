package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVaults;
import docvault.service.session.VaultSessions;
import docvault.service.vault.CheckRules.KeyBody;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Takes the unlock key of a check with the purpose UNLOCK and opens the vault (docs/spec/01,
 * section 8). There are two transactions. The first one tests the key, and a wrong key is stored
 * there. The second one is that of the session: it asks all rules again and uses the check. So one
 * check gives one session, also when its key comes twice at the same time.
 */
@Singleton
class Unlocks {

    /** What the right key gave. The key is closed at the end of the request. */
    private record Opened(VaultRow vault, StoredMethod method, KeyBytes vaultKey) {}

    /** One request. */
    private record Request(CheckOwner owner, CheckId check, KeyBody head) {}

    private final Sql sql;
    private final UnlockChecks rules;
    private final UnlockCheckDao checks;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final DataKeyDao dataKeys;
    private final OpenVaults openVaults;
    private final VaultSessions sessions;
    private final AccessLog log;

    @Inject
    Unlocks(
            Sql sql,
            UnlockChecks rules,
            UnlockCheckDao checks,
            VaultDao vaults,
            UnlockMethodDao methods,
            DataKeyDao dataKeys,
            OpenVaults openVaults,
            VaultSessions sessions,
            AccessLog log) {
        this.sql = sql;
        this.rules = rules;
        this.checks = checks;
        this.vaults = vaults;
        this.methods = methods;
        this.dataKeys = dataKeys;
        this.openVaults = openVaults;
        this.sessions = sessions;
        this.log = log;
    }

    /**
     * Opens the vault for this browser. After a refusal there is no session and no cookie.
     *
     * @param body as it came. The caller overwrites it
     */
    CheckView unlock(
            RoutingContext context, Login login, CheckId id, String contentType, byte[] body) {
        Request request =
                new Request(
                        new CheckOwner(login.sub(), login.sid()),
                        id,
                        new KeyBody(contentType, body.length));
        // A transaction can run twice, so there can be more than one.
        List<KeyBytes> vaultKeys = new ArrayList<>();
        try {
            Decision<Opened> decision = sql.asUser(tx -> test(tx, request, body, vaultKeys));
            return switch (decision) {
                case Permitted<Opened>(Opened opened) -> start(context, login, request, opened);
                case Refused<Opened>(ErrorCode code) -> throw refusal(code);
            };
        } finally {
            vaultKeys.forEach(KeyBytes::close);
        }
    }

    /** After the commit, because a transaction can run twice. */
    private static Refusal refusal(ErrorCode code) {
        if (code == ErrorCode.METHOD_LIST_DAMAGED) {
            SafeLog.warn(
                    LogEvent.SECURITY_ALARM,
                    new CodeField(CodeField.Name.FAILURE_CODE, AlarmKind.METHOD_LIST_DAMAGED));
        }
        return UnlockChecks.refusal(code);
    }

    /** All steps of section 8.3. UnlockChecks has locked the row of the vault. */
    private Decision<Opened> test(Tx tx, Request request, byte[] body, List<KeyBytes> vaultKeys) {
        boolean isUnlock =
                checks.mine(tx, request.check(), request.owner().sid())
                        .filter(row -> row.purpose() == CheckPurpose.UNLOCK)
                        .isPresent();
        Decision<UnlockCheck> head =
                rules.accept(tx, request.owner(), request.check(), request.head());
        return switch (head) {
            case Refused<UnlockCheck>(ErrorCode code) -> {
                if (isUnlock && code == ErrorCode.UNLOCK_FAILED) {
                    add(tx, AccessAction.VAULT_UNLOCK_FAILED);
                }
                yield new Refused<>(code);
            }
            // The other purposes come with their own tickets. Their check stays as it is.
            case Permitted<UnlockCheck>(UnlockCheck check) ->
                    isUnlock
                            ? testKey(tx, request, check.method(), body, vaultKeys)
                            : new Refused<>(ErrorCode.STATE_CONFLICT);
        };
    }

    private Decision<Opened> testKey(
            Tx tx, Request request, MethodId id, byte[] body, List<KeyBytes> vaultKeys) {
        VaultRow vault = vaults.myRow(tx).orElseThrow();
        List<StoredMethod> all = methods.all(tx, vault.ref());
        StoredMethod method =
                all.stream().filter(one -> one.id().equals(id)).findFirst().orElseThrow();
        Optional<KeyBytes> found;
        try (KeyBytes unlockKey = KeyBytes.copyOf(body)) {
            found = VaultKeyTests.open(unlockKey, vault.ref(), method);
        }
        if (found.isEmpty()) {
            return fail(tx, request, AccessAction.VAULT_UNLOCK_FAILED, ErrorCode.UNLOCK_FAILED);
        }
        KeyBytes vaultKey = found.get();
        vaultKeys.add(vaultKey);
        boolean isRight =
                VaultKeyTests.pass(
                        vaultKey,
                        vault,
                        all,
                        vaults.proof(tx, vault.ref()),
                        dataKeys.one(tx, vault.ref(), VaultKeyTests.contentOf(vault)));
        if (!isRight || openVaults.hasOtherKey(vault.ref(), vaultKey)) {
            return fail(tx, request, AccessAction.SECURITY_ALARM, ErrorCode.METHOD_LIST_DAMAGED);
        }
        return new Permitted<>(new Opened(vault, method, vaultKey));
    }

    private Decision<Opened> fail(Tx tx, Request request, AccessAction action, ErrorCode code) {
        checks.fail(tx, request.check(), request.owner().sid());
        add(tx, action);
        return new Refused<>(code);
    }

    private CheckView start(RoutingContext context, Login login, Request request, Opened opened) {
        AtomicReference<CheckView> used = new AtomicReference<>();
        try {
            sessions.start(
                    context,
                    login,
                    opened.vault().ref(),
                    opened.vaultKey(),
                    tx -> used.set(use(tx, request, opened)));
        } catch (Refusal refusal) {
            if (refusal.code() == ErrorCode.VAULT_CAPACITY_REACHED) {
                // The key was right, so a new try needs a new check.
                sql.asUser(tx -> use(tx, request));
            }
            throw refusal;
        }
        return used.get();
    }

    /** What belongs to the row of the new session. */
    private CheckView use(Tx tx, Request request, Opened opened) {
        CheckView view = use(tx, request);
        methods.used(tx, opened.vault().ref(), opened.method().id());
        if (opened.method().kind() == MethodKind.RECOVERY_KEY) {
            add(tx, AccessAction.RECOVERY_KEY_USED);
        }
        return view;
    }

    /** A refusal here rolls all back, so the check stays as it was. */
    private CheckView use(Tx tx, Request request) {
        CheckOwner owner = request.owner();
        CheckId id = request.check();
        if (rules.accept(tx, owner, id, request.head())
                instanceof Refused<UnlockCheck>(ErrorCode code)) {
            throw UnlockChecks.refusal(code);
        }
        if (!checks.pass(tx, id, owner.sid(), UnlockCheck.LIFE)
                || !checks.use(tx, id, owner.sid(), CheckPurpose.UNLOCK)) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        StoredCheck row = checks.mine(tx, id, owner.sid()).orElseThrow();
        VaultId vault = vaults.mine(tx).orElseThrow().id();
        return CheckView.of(id, vault, UnlockCheck.of(owner, row));
    }

    private void add(Tx tx, AccessAction action) {
        log.add(tx, new AccessEvent(action, Optional.empty(), Optional.empty(), Optional.empty()));
    }
}
