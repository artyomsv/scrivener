package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.vault.CheckRules.Caller;
import docvault.service.vault.CheckRules.KeyBody;
import docvault.service.vault.CheckRules.Request;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Starts the unlock checks and says whether an unlock key may come (docs/spec/01, sections 8 and
 * 14). It never sees a key. CheckRules decides, and this class reads and stores. Each time is of
 * the clock of the database.
 */
@Singleton
class UnlockChecks {

    private final Sql sql;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final UnlockCheckDao checks;
    private final RestoredMethods restored;

    @Inject
    UnlockChecks(
            Sql sql,
            VaultDao vaults,
            UnlockMethodDao methods,
            UnlockCheckDao checks,
            RestoredMethods restored) {
        this.sql = sql;
        this.vaults = vaults;
        this.methods = methods;
        this.checks = checks;
        this.restored = restored;
    }

    /**
     * A new check. It ends the older one that waits for the same purpose in this login.
     *
     * @param isOpen the vault is open in this browser. The work of the check asks again
     */
    CheckView start(CheckOwner owner, boolean isOpen, Request request) {
        return sql.asUser(tx -> start(tx, owner, isOpen, request));
    }

    private CheckView start(Tx tx, CheckOwner owner, boolean isOpen, Request request) {
        VaultRow vault = lockedVault(tx);
        List<UnlockMethod> all = methodsOf(tx, vault);
        Decision<UnlockCheck> decision =
                CheckRules.start(
                        caller(tx, owner, isOpen, vault, all), request, all, checks.now(tx));
        UnlockCheck check =
                switch (decision) {
                    case Permitted<UnlockCheck>(UnlockCheck started) -> started;
                    case Refused<UnlockCheck>(ErrorCode code) -> throw refusal(code);
                };
        CheckId id = new CheckId(UUID.randomUUID());
        checks.endStarted(tx, owner.sid(), check.purpose());
        checks.add(
                tx,
                vault.ref(),
                id,
                owner.sid(),
                check.purpose(),
                check.method(),
                UnlockCheck.LIFE);
        return CheckView.of(id, vault.ref().id(), check);
    }

    /**
     * Steps 1 to 5 of docs/spec/01, section 8.3, in the transaction that also takes the key. Until
     * its end, no other request of this user starts or takes a check.
     *
     * <p>UNLOCK_FAILED has made the check FAILED. So the caller ends the transaction, and only then
     * it throws the {@link #refusal}. Else the failure would not count.
     */
    Decision<UnlockCheck> accept(
            Tx tx, CheckOwner owner, boolean isOpen, CheckId id, KeyBody body) {
        VaultRow vault = lockedVault(tx);
        List<UnlockMethod> all = methodsOf(tx, vault);
        Optional<UnlockCheck> found =
                checks.mine(tx, id, owner.sid()).map(row -> UnlockCheck.of(owner, row));
        Optional<UnlockMethod> method =
                found.flatMap(check ->
                        all.stream().filter(one -> one.id().equals(check.method())).findFirst());
        Decision<UnlockCheck> decision =
                CheckRules.acceptKey(
                        caller(tx, owner, isOpen, vault, all), found, body, method, checks.now(tx));
        if (decision instanceof Refused<UnlockCheck>(ErrorCode code)
                && code == ErrorCode.UNLOCK_FAILED) {
            checks.fail(tx, id, owner.sid());
        }
        return decision;
    }

    static Refusal refusal(ErrorCode code) {
        return code == ErrorCode.TOO_MANY_REQUESTS
                ? new Refusal(code, FailureLimit.RETRY_AFTER)
                : new Refusal(code);
    }

    /** NeedsFilter has already refused a user without a vault. This is the second wall. */
    private VaultRow lockedVault(Tx tx) {
        return vaults.lockMyRow(tx).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
    }

    private List<UnlockMethod> methodsOf(Tx tx, VaultRow vault) {
        List<StoredMethod> all = methods.all(tx, vault.ref());
        Map<MethodId, RestoredUse> old = restored.of(tx, vault.ref(), all);
        return all.stream()
                .map(row ->
                        new UnlockMethod(
                                row.id(),
                                row.kind(),
                                row.state(),
                                old.get(row.id()) == RestoredUse.REFUSED))
                .toList();
    }

    private Caller caller(
            Tx tx, CheckOwner owner, boolean isOpen, VaultRow vault, List<UnlockMethod> all) {
        return new Caller(
                owner,
                VaultAccess.of(isOpen, vault.state(), all),
                checks.failedAt(tx, FailureLimit.WINDOW));
    }
}
