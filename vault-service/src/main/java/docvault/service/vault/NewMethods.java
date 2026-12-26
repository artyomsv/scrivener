package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.session.OpenVaults;
import docvault.service.session.SessionName;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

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
        if (sql.asUser(tx -> rows.needNewKey(tx, wanted))) {
            return withNewKey.add(myVault(), wanted);
        }
        Optional<SessionName> session = browser.open();
        if (wanted.cleanLabel().isPresent() && session.isEmpty()) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        if (wanted.hasContent() && session.isPresent()) {
            return addWithContent(wanted, session.get());
        }
        return sql.asUser(tx ->
                idempotency.once(
                        tx,
                        id -> {
                            requireNoNumber(tx, wanted.kind());
                            return MethodView.of(add(tx, new MethodId(id), wanted));
                        },
                        id -> rows.find(tx, new MethodId(id)).map(MethodView::of)));
    }

    /** Only the open vault can lock the label and the number. */
    private MethodView addWithContent(NewMethod wanted, SessionName session) {
        return openVaults.withVault(
                myVault(),
                session,
                (tx, ref, open) ->
                        idempotency.once(
                                tx,
                                id -> addWithContent(tx, ref, open, new MethodId(id), wanted),
                                id ->
                                        rows.find(tx, new MethodId(id))
                                                .map(method ->
                                                        labels.view(tx, ref, open, method))));
    }

    private MethodView addWithContent(
            Tx tx, VaultRef vault, OpenVault open, MethodId id, NewMethod wanted) {
        // The number depends on the methods of before, so nobody else may add one now.
        if (vaults.lockMyRow(tx).isEmpty()) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        Optional<Integer> number =
                labels.nextNumber(tx, vault, open, wanted.kind(), methods.all(tx, vault));
        StoredMethod method = add(tx, id, wanted);
        return MethodView.of(
                method, labels.write(tx, vault, open, id, wanted.cleanLabel(), number));
    }

    /** A closed vault cannot hand on the number of a recovery key to the next one. */
    private void requireNoNumber(Tx tx, MethodKind kind) {
        boolean hasNumber =
                kind == MethodKind.RECOVERY_KEY
                        && vaults.lockMyRow(tx).stream()
                                .filter(vault -> vault.state() == VaultState.SETUP)
                                .flatMap(vault -> methods.all(tx, vault.ref()).stream())
                                .filter(method -> method.kind() == kind)
                                .anyMatch(method -> method.lockedContent().isPresent());
        if (hasNumber) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
    }

    private StoredMethod add(Tx tx, MethodId id, NewMethod wanted) {
        return rows.add(tx, id, wanted, rows::removeUntested);
    }

    private VaultId myVault() {
        return sql.asUser(vaults::mine).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)).id();
    }
}
