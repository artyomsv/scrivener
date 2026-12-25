package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/** Makes and shows the vault of the person who is logged in. It opens nothing. */
@Singleton
class MyVault {

    private final Sql sql;
    private final Idempotency idempotency;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final KeyChangeDao keyChanges;
    private final AccessLog log;

    @Inject
    MyVault(
            Sql sql,
            Idempotency idempotency,
            VaultDao vaults,
            UnlockMethodDao methods,
            KeyChangeDao keyChanges,
            AccessLog log) {
        this.sql = sql;
        this.idempotency = idempotency;
        this.vaults = vaults;
        this.methods = methods;
        this.keyChanges = keyChanges;
        this.log = log;
    }

    /** A new vault in SETUP. Its key comes with the first unlock method. */
    VaultView create() {
        return sql.asUser(
                tx ->
                        idempotency.once(
                                tx,
                                id -> create(tx, new VaultId(id)),
                                id -> find(tx, new VaultId(id))));
    }

    /** The vault as it is now. */
    VaultView read() {
        return sql.asUser(tx -> vaults.myRow(tx).map(vault -> view(tx, vault)))
                .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
    }

    private VaultView create(Tx tx, VaultId id) {
        if (!vaults.create(tx, id)) {
            // Without a vault, the user row is missing. GET /api/me makes it after the login.
            throw new Refusal(
                    vaults.mine(tx).isPresent()
                            ? ErrorCode.VAULT_EXISTS
                            : ErrorCode.LOGIN_REQUIRED);
        }
        log.add(tx, AccessEvent.of(AccessAction.VAULT_CREATED, id.value()));
        return find(tx, id).orElseThrow();
    }

    /** Empty when the user has another vault now. */
    private Optional<VaultView> find(Tx tx, VaultId id) {
        return vaults.myRow(tx)
                .filter(vault -> vault.ref().id().equals(id))
                .map(vault -> view(tx, vault));
    }

    private VaultView view(Tx tx, VaultRow vault) {
        return VaultView.of(
                vault,
                methods.all(tx, vault.ref()).stream().map(MethodView::of).toList(),
                keyChanges.newest(tx, vault.ref()).map(KeyChangeView::of).orElse(null));
    }
}
