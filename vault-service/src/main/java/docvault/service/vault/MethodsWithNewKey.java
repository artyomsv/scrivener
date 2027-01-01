package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.NewKeyWork;
import docvault.service.session.OpenVault;
import docvault.service.vault.SetUpRelock.Changed;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.Idempotency;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A new method in place of an enrolled one that nobody has tested (docs/spec/01, section 9.1). Its
 * paper can exist, so the vault gets a new key in the same transaction. After it, the old paper
 * opens nothing.
 */
@Singleton
class MethodsWithNewKey {

    private final Idempotency idempotency;
    private final BrowserSession browser;
    private final NewMethodRows rows;
    private final MethodLabels labels;
    private final FreshChecks checks;
    private final CheckEnds ends;
    private final SetUpRelock relock;

    @Inject
    MethodsWithNewKey(
            Idempotency idempotency,
            BrowserSession browser,
            NewMethodRows rows,
            MethodLabels labels,
            FreshChecks checks,
            CheckEnds ends,
            SetUpRelock relock) {
        this.idempotency = idempotency;
        this.browser = browser;
        this.rows = rows;
        this.labels = labels;
        this.checks = checks;
        this.ends = ends;
        this.relock = relock;
    }

    MethodView add(VaultId vault, NewMethod wanted) {
        return ends.withAlarm(() -> addWithNewKey(vault, wanted));
    }

    private MethodView addWithNewKey(VaultId vault, NewMethod wanted) {
        AtomicReference<Changed> changed = new AtomicReference<>();
        MethodView made =
                browser.withNewKey(
                        vault,
                        (tx, ref, old, next) -> {
                            // This can run twice.
                            changed.set(null);
                            MethodView view =
                                    idempotency.once(
                                            tx,
                                            id ->
                                                    add(
                                                            tx,
                                                            new MethodId(id),
                                                            wanted,
                                                            ref,
                                                            old,
                                                            next,
                                                            changed),
                                            id -> find(tx, new MethodId(id), ref, old));
                            return new NewKeyWork.Done<>(
                                    view, resultOf(changed).map(Changed::vault));
                        });
        resultOf(changed)
                .ifPresent(done ->
                        KeyChangeLog.tellRows(
                                done.alarms(), List.of(), 0, KeyChangeRun.MOST_LINES));
        return made;
    }

    /** Empty when the vault keeps its key. */
    private static Optional<Changed> resultOf(AtomicReference<Changed> changed) {
        return Optional.ofNullable(changed.get());
    }

    private Optional<MethodView> find(Tx tx, MethodId id, VaultRef ref, OpenVault old) {
        return rows.find(tx, id).map(method -> labels.view(tx, ref, old, method));
    }

    /** "changed" gets the result of the key change, when the key changes. */
    private MethodView add(
            Tx tx,
            MethodId id,
            NewMethod wanted,
            VaultRef ref,
            OpenVault old,
            OpenVault next,
            AtomicReference<Changed> changed) {
        // The number depends on the methods of before, so nobody else may add one now.
        rows.lock(tx, ref);
        Optional<Integer> number = labels.nextNumber(tx, ref, old, wanted.kind(), rows.all(tx));
        StoredMethod method =
                rows.add(
                        tx,
                        id,
                        wanted,
                        (same, vault, unfinished) -> {
                            if (!NewMethodRules.needsNewKey(unfinished)) {
                                rows.removeUntested(same, vault, unfinished);
                                return;
                            }
                            checks.use(same, purposeOf(wanted.kind()));
                            changed.set(relock.run(same, vault, old, next));
                        });
        boolean hasNewKey = changed.get() != null;
        VaultRef current = hasNewKey ? changed.get().vault() : ref;
        OpenVault open = hasNewKey ? next : old;
        if (!wanted.hasContent()) {
            return MethodView.of(method);
        }
        return MethodView.of(
                method, labels.write(tx, current, open, id, wanted.cleanLabel(), number));
    }

    private static CheckPurpose purposeOf(MethodKind kind) {
        return switch (kind) {
            case VAULT_CODE -> CheckPurpose.REPLACE_VAULT_CODE;
            case RECOVERY_KEY -> CheckPurpose.REPLACE_RECOVERY_KEY;
        };
    }
}
