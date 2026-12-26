package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.NewKeyWork;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.Idempotency;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A new method in place of an enrolled one that nobody has tested (docs/spec/01, section 9.1). Its
 * paper can exist, so the vault gets a new key in the same transaction. After it, the old paper
 * opens nothing.
 */
@Singleton
class MethodsWithNewKey {

    /** The vault before the change with both keys. "changed" gets it with its new epoch. */
    private record Keys(
            VaultRef vault, OpenVault old, OpenVault next, AtomicReference<VaultRef> changed) {}

    private final Idempotency idempotency;
    private final BrowserSession browser;
    private final NewMethodRows rows;
    private final MethodLabels labels;
    private final FreshChecks checks;
    private final SetUpRelock relock;

    @Inject
    MethodsWithNewKey(
            Idempotency idempotency,
            BrowserSession browser,
            NewMethodRows rows,
            MethodLabels labels,
            FreshChecks checks,
            SetUpRelock relock) {
        this.idempotency = idempotency;
        this.browser = browser;
        this.rows = rows;
        this.labels = labels;
        this.checks = checks;
        this.relock = relock;
    }

    MethodView add(VaultId vault, NewMethod wanted) {
        return browser.withNewKey(
                vault,
                (tx, ref, old, next) -> {
                    Keys keys = new Keys(ref, old, next, new AtomicReference<>());
                    MethodView view =
                            idempotency.once(
                                    tx,
                                    id -> add(tx, new MethodId(id), wanted, keys),
                                    id -> find(tx, new MethodId(id), keys));
                    return new NewKeyWork.Done<>(view, Optional.ofNullable(keys.changed().get()));
                });
    }

    private Optional<MethodView> find(Tx tx, MethodId id, Keys keys) {
        return rows.find(tx, id)
                .map(method -> MethodView.of(method, labels.all(tx, keys.vault(), keys.old())));
    }

    private MethodView add(Tx tx, MethodId id, NewMethod wanted, Keys keys) {
        Optional<Integer> number =
                labels.nextNumber(tx, keys.vault(), keys.old(), wanted.kind(), rows.all(tx));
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
                            keys.changed().set(relock.run(same, vault, keys.old(), keys.next()));
                        });
        VaultRef changed = keys.changed().get();
        VaultRef current = changed == null ? keys.vault() : changed;
        OpenVault open = changed == null ? keys.old() : keys.next();
        return wanted.cleanLabel()
                .map(label ->
                        MethodView.of(
                                method, labels.save(tx, current, open, method, label, number)))
                .orElseGet(() -> MethodView.of(method));
    }

    private static CheckPurpose purposeOf(MethodKind kind) {
        return switch (kind) {
            case VAULT_CODE -> CheckPurpose.REPLACE_VAULT_CODE;
            case RECOVERY_KEY -> CheckPurpose.REPLACE_RECOVERY_KEY;
        };
    }
}
