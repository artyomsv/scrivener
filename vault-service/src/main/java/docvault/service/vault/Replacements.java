package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.ops.Features;
import docvault.service.session.NewKeyWork;
import docvault.service.session.OpenVault;
import docvault.service.session.VaultKeyChange;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * TEST_METHOD for a kind that has an ACTIVE method: the new one takes its place, and the vault gets
 * a new key in the same transaction (docs/spec/01, section 16.1).
 */
@Singleton
class Replacements {

    private final Sql sql;
    private final Features features;
    private final UnlockChecks rules;
    private final UnlockCheckDao checks;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final MethodLists lists;
    private final CheckEnds ends;
    private final VaultKeyChange keyChange;
    private final ActiveRelock relock;
    private final AccessLog log;
    private final KeyChangeRun run;

    @Inject
    Replacements(
            Sql sql,
            Features features,
            UnlockChecks rules,
            UnlockCheckDao checks,
            VaultDao vaults,
            UnlockMethodDao methods,
            MethodLists lists,
            CheckEnds ends,
            VaultKeyChange keyChange,
            ActiveRelock relock,
            AccessLog log,
            KeyChangeRun run) {
        this.sql = sql;
        this.features = features;
        this.rules = rules;
        this.checks = checks;
        this.vaults = vaults;
        this.methods = methods;
        this.lists = lists;
        this.ends = ends;
        this.keyChange = keyChange;
        this.relock = relock;
        this.log = log;
        this.run = run;
    }

    /**
     * True when this test ends a replacement. It only picks the way. All rules come again with the
     * row of the vault locked.
     */
    boolean isMeant(KeyRequest request) {
        return features.isOn(Features.KEY_CHANGE)
                && request.isOpen()
                && sql.asUser(tx -> {
                    Optional<VaultRow> vault =
                            vaults.myRow(tx).filter(row -> row.state() == VaultState.ACTIVE);
                    Optional<MethodId> method =
                            checks.mine(tx, request.check(), request.owner().sid())
                                    .map(StoredCheck::method);
                    return vault.isPresent()
                            && method.isPresent()
                            && replaces(methods.all(tx, vault.get().ref()), method.get());
                });
    }

    private static boolean replaces(List<StoredMethod> all, MethodId id) {
        return all.stream()
                .filter(one -> one.id().equals(id))
                .anyMatch(one ->
                        all.stream()
                                .anyMatch(other ->
                                        other.kind() == one.kind()
                                                && other.state() == MethodState.ACTIVE
                                                && !other.id().equals(id)));
    }

    /**
     * @param body as it came. The caller overwrites it
     */
    CheckView test(KeyRequest request, byte[] body) {
        VaultRef vault =
                sql.asUser(vaults::mine).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        AtomicReference<List<AlarmKind>> alarms = new AtomicReference<>(List.of());
        Decision<CheckView> decision =
                ends.withAlarm(() ->
                        keyChange.run(
                                request.context(),
                                request.login(),
                                vault.id(),
                                (tx, ref, old, next) ->
                                        test(tx, request, body, old, next, alarms)));
        OldKeys.tell(alarms.get());
        run.add(vault.id());
        return CheckEnds.resultOf(decision);
    }

    /** A refused decision is stored and leaves the key. A thrown refusal rolls all back. */
    private NewKeyWork.Done<Decision<CheckView>> test(
            Tx tx,
            KeyRequest request,
            byte[] body,
            OpenVault old,
            OpenVault next,
            AtomicReference<List<AlarmKind>> alarms) {
        alarms.set(List.of());
        Decision<UnlockCheck> accepted =
                rules.accept(
                        tx, request.owner(), request.isOpen(), request.check(), request.head());
        MethodId id;
        switch (accepted) {
            case Refused<UnlockCheck>(ErrorCode code) -> {
                return unchanged(new Refused<>(code));
            }
            case Permitted<UnlockCheck>(UnlockCheck check) -> id = check.method();
        }
        VaultRow vault = vaults.myRow(tx).orElseThrow();
        List<StoredMethod> all = methods.all(tx, vault.ref());
        if (vault.state() != VaultState.ACTIVE || !replaces(all, id)) {
            return unchanged(new Refused<>(ErrorCode.STATE_CONFLICT));
        }
        Optional<ErrorCode> fault = faultOf(tx, vault, all, id, body, old);
        if (fault.isPresent()) {
            return unchanged(
                    fault.get() == ErrorCode.METHOD_LIST_DAMAGED
                            ? ends.fail(tx, request, AccessAction.SECURITY_ALARM, fault.get())
                            : ends.fail(tx, request, fault.get()));
        }
        CheckView used = ends.use(tx, request);
        ActiveRelock.Started started = relock.run(tx, vault, Optional.of(id), old, next);
        requireNewKey(tx, started.vault(), id, body, next);
        log.add(tx, AccessEvent.of(replaced(one(all, id).kind()), id.value()));
        alarms.set(started.alarms());
        return new NewKeyWork.Done<>(new Permitted<>(used), Optional.of(started.vault()), true);
    }

    private static NewKeyWork.Done<Decision<CheckView>> unchanged(Decision<CheckView> decision) {
        return new NewKeyWork.Done<>(decision, Optional.empty());
    }

    /** The unlock key must open the vault key of now, and the list must be ours. */
    private Optional<ErrorCode> faultOf(
            Tx tx,
            VaultRow vault,
            List<StoredMethod> all,
            MethodId id,
            byte[] body,
            OpenVault old) {
        Optional<KeyBytes> found = open(body, vault.ref(), one(all, id));
        if (found.isEmpty()) {
            return Optional.of(ErrorCode.METHOD_TEST_FAILED);
        }
        try (KeyBytes vaultKey = found.get()) {
            return lists.check(tx, vault, all, old).isPresent() && old.hasKey(vaultKey)
                    ? Optional.empty()
                    : Optional.of(ErrorCode.METHOD_LIST_DAMAGED);
        }
    }

    /** Only this method has its secret here. So only for it we can see that it opens the vault. */
    private void requireNewKey(Tx tx, VaultRef vault, MethodId id, byte[] body, OpenVault next) {
        Optional<KeyBytes> found = open(body, vault, one(methods.all(tx, vault), id));
        if (found.isEmpty()) {
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
        try (KeyBytes vaultKey = found.get()) {
            if (!next.hasKey(vaultKey)) {
                throw new Refusal(ErrorCode.INTERNAL_ERROR);
            }
        }
    }

    private static Optional<KeyBytes> open(byte[] body, VaultRef vault, StoredMethod method) {
        try (KeyBytes unlockKey = KeyBytes.copyOf(body)) {
            return VaultKeyTests.open(unlockKey, vault, method);
        }
    }

    private static StoredMethod one(List<StoredMethod> all, MethodId id) {
        return all.stream().filter(one -> one.id().equals(id)).findFirst().orElseThrow();
    }

    private static AccessAction replaced(MethodKind kind) {
        return switch (kind) {
            case VAULT_CODE -> AccessAction.VAULT_CODE_REPLACED;
            case RECOVERY_KEY -> AccessAction.RECOVERY_KEY_REPLACED;
        };
    }
}
