package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.session.OpenVaults;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/** Changes the label of an unlock method. It has no version, so the last change wins. */
@Singleton
class LabelChanges {

    private final Sql sql;
    private final OpenVaults openVaults;
    private final BrowserSession browser;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final MethodLabels labels;

    @Inject
    LabelChanges(
            Sql sql,
            OpenVaults openVaults,
            BrowserSession browser,
            VaultDao vaults,
            UnlockMethodDao methods,
            MethodLabels labels) {
        this.sql = sql;
        this.openVaults = openVaults;
        this.browser = browser;
        this.vaults = vaults;
        this.methods = methods;
        this.labels = labels;
    }

    MethodView change(MethodId id, String label) {
        VaultId vault =
                sql.asUser(vaults::mine).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)).id();
        return openVaults.withVault(
                vault,
                browser.open().orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED)),
                (tx, ref, open) -> change(tx, id, label, open));
    }

    private MethodView change(Tx tx, MethodId id, String label, OpenVault open) {
        // One change after the other, so each one sees the key that it must delete.
        VaultRow vault = vaults.lockMyRow(tx).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        List<StoredMethod> all = methods.all(tx, vault.ref());
        StoredMethod method =
                all.stream()
                        .filter(one -> one.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        return MethodView.of(method, labels.save(tx, vault.ref(), open, method, label, all));
    }
}
