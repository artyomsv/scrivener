package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.OpenVaults;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;

/**
 * Stores a vault code or a recovery key before it has a key (docs/spec/01, section 9). It opens
 * nothing until a check brings its unlock key.
 */
@Singleton
class NewMethods {

    private final Sql sql;
    private final Idempotency idempotency;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final OpenVaults openVaults;
    private final BrowserSession browser;
    private final MethodLabels labels;

    @Inject
    NewMethods(
            Sql sql,
            Idempotency idempotency,
            VaultDao vaults,
            UnlockMethodDao methods,
            OpenVaults openVaults,
            BrowserSession browser,
            MethodLabels labels) {
        this.sql = sql;
        this.idempotency = idempotency;
        this.vaults = vaults;
        this.methods = methods;
        this.openVaults = openVaults;
        this.browser = browser;
        this.labels = labels;
    }

    /** An UNTESTED method. A repeated request gives the method as it is now. */
    MethodView add(NewMethod wanted) {
        Optional<String> label = wanted.cleanLabel();
        if (label.isPresent()) {
            return addWithLabel(wanted, label.get());
        }
        return sql.asUser(tx ->
                idempotency.once(
                        tx,
                        id -> MethodView.of(add(tx, new MethodId(id), wanted)),
                        id -> find(tx, new MethodId(id)).map(MethodView::of)));
    }

    /** Only the open vault can lock the label. */
    private MethodView addWithLabel(NewMethod wanted, String label) {
        VaultId vault =
                sql.asUser(vaults::mine).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)).id();
        return openVaults.withVault(
                vault,
                browser.open().orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED)),
                (tx, ref, open) ->
                        idempotency.once(
                                tx,
                                id -> {
                                    StoredMethod method = add(tx, new MethodId(id), wanted);
                                    List<StoredMethod> all = methods.all(tx, ref);
                                    return MethodView.of(
                                            method, labels.save(tx, ref, open, method, label, all));
                                },
                                id ->
                                        find(tx, new MethodId(id))
                                                .map(method ->
                                                        MethodView.of(
                                                                method,
                                                                labels.all(tx, ref, open)))));
    }

    private StoredMethod add(Tx tx, MethodId id, NewMethod wanted) {
        // Two requests at the same time must not both see the methods of before.
        VaultRow vault = vaults.lockMyRow(tx).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        if (vault.state() != VaultState.SETUP) {
            // The check for a replacement does not exist yet, so nobody can have a passed one.
            throw new Refusal(ErrorCode.FRESH_CHECK_REQUIRED);
        }
        Optional<MethodId> unfinished = unfinished(tx, vault, wanted);
        unfinished.ifPresent(old -> {
            methods.delete(tx, vault.ref(), old);
            labels.deleteKey(tx, vault.ref(), old);
        });
        methods.add(tx, vault.ref(), id, wanted.kind());
        return find(tx, id).orElseThrow();
    }

    private Optional<MethodId> unfinished(Tx tx, VaultRow vault, NewMethod wanted) {
        Decision<Optional<MethodId>> decision =
                NewMethodRules.unfinished(
                        wanted.kind(),
                        Optional.ofNullable(wanted.replaces()).map(MethodId::new),
                        methods.all(tx, vault.ref()));
        return switch (decision) {
            case Permitted<Optional<MethodId>>(Optional<MethodId> old) -> old;
            case Refused<Optional<MethodId>>(ErrorCode code) -> throw new Refusal(code);
        };
    }

    private Optional<StoredMethod> find(Tx tx, MethodId id) {
        return vaults.mine(tx).stream()
                .flatMap(vault -> methods.all(tx, vault).stream())
                .filter(method -> method.id().equals(id))
                .findFirst();
    }
}
