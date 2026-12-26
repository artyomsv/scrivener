package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.session.OpenVaults;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;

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
    private final NewMethodRows rows;
    private final MethodsWithNewKey withNewKey;

    @Inject
    NewMethods(
            Sql sql,
            Idempotency idempotency,
            VaultDao vaults,
            UnlockMethodDao methods,
            OpenVaults openVaults,
            BrowserSession browser,
            MethodLabels labels,
            NewMethodRows rows,
            MethodsWithNewKey withNewKey) {
        this.sql = sql;
        this.idempotency = idempotency;
        this.vaults = vaults;
        this.methods = methods;
        this.openVaults = openVaults;
        this.browser = browser;
        this.labels = labels;
        this.rows = rows;
        this.withNewKey = withNewKey;
    }

    /** An UNTESTED method. A repeated request gives the method as it is now. */
    MethodView add(NewMethod wanted) {
        Optional<String> label = wanted.cleanLabel();
        if (sql.asUser(tx -> rows.needNewKey(tx, wanted))) {
            return withNewKey.add(myVault(), wanted);
        }
        if (label.isPresent()) {
            return addWithLabel(wanted, label.get());
        }
        return sql.asUser(tx ->
                idempotency.once(
                        tx,
                        id -> MethodView.of(add(tx, id, wanted)),
                        id -> rows.find(tx, new MethodId(id)).map(MethodView::of)));
    }

    /** Only the open vault can lock the label. */
    private MethodView addWithLabel(NewMethod wanted, String label) {
        return openVaults.withVault(
                myVault(),
                browser.open().orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED)),
                (tx, ref, open) ->
                        idempotency.once(
                                tx,
                                id -> labelled(tx, ref, open, add(tx, id, wanted), label),
                                id ->
                                        rows.find(tx, new MethodId(id))
                                                .map(method ->
                                                        MethodView.of(
                                                                method,
                                                                labels.all(tx, ref, open)))));
    }

    private MethodView labelled(
            Tx tx, VaultRef vault, OpenVault open, StoredMethod method, String label) {
        return MethodView.of(
                method, labels.save(tx, vault, open, method, label, methods.all(tx, vault)));
    }

    private StoredMethod add(Tx tx, UUID id, NewMethod wanted) {
        return rows.add(tx, new MethodId(id), wanted, rows::removeUntested);
    }

    private VaultId myVault() {
        return sql.asUser(vaults::mine).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)).id();
    }
}
