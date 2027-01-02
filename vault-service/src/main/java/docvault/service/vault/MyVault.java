package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.account.AccountStates;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.Planted;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.session.OpenVaults;
import docvault.service.session.SessionName;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/** Makes and shows the vault of the person who is logged in. */
@Singleton
class MyVault {

    private final Sql sql;
    private final Idempotency idempotency;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final KeyChangeDao keyChanges;
    private final AccessLog log;
    private final OpenVaults openVaults;
    private final BrowserSession browser;
    private final MethodLabels labels;
    private final VaultContents contents;
    private final SetUpRestart restart;
    private final AccountStates accounts;
    private final RestoredMethods restored;

    @Inject
    MyVault(
            Sql sql,
            Idempotency idempotency,
            VaultDao vaults,
            UnlockMethodDao methods,
            KeyChangeDao keyChanges,
            AccessLog log,
            OpenVaults openVaults,
            BrowserSession browser,
            MethodLabels labels,
            VaultContents contents,
            SetUpRestart restart,
            AccountStates accounts,
            RestoredMethods restored) {
        this.sql = sql;
        this.idempotency = idempotency;
        this.vaults = vaults;
        this.methods = methods;
        this.keyChanges = keyChanges;
        this.log = log;
        this.openVaults = openVaults;
        this.browser = browser;
        this.labels = labels;
        this.contents = contents;
        this.restart = restart;
        this.accounts = accounts;
        this.restored = restored;
    }

    /** A new vault in SETUP. Its key comes with the first unlock method. */
    VaultView create() {
        return sql.asUser(tx ->
                idempotency.once(
                        tx, id -> create(tx, new VaultId(id)), id -> find(tx, new VaultId(id))));
    }

    /** The same after the own vault in SETUP is gone. A vault in another state stays. */
    VaultView startAgain() {
        AtomicReference<VaultId> old = new AtomicReference<>();
        VaultView made;
        try {
            made =
                    sql.asUser(tx -> {
                        old.set(null);
                        return idempotency.once(
                                tx,
                                id -> {
                                    restart.deleteOld(tx).ifPresent(old::set);
                                    return create(tx, new VaultId(id));
                                },
                                id -> find(tx, new VaultId(id)));
                    });
        } finally {
            Optional.ofNullable(old.get()).ifPresent(restart::drop);
        }
        if (old.get() != null) {
            // Not after a repeated request: the cookie can be of the new vault then.
            browser.forget();
        }
        return made;
    }

    /** The vault as it is now. With its content, when it is open in this browser. */
    VaultView read() {
        VaultView closed =
                sql.asUser(tx -> vaults.myRow(tx).map(vault -> view(tx, vault)))
                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        return browser.open()
                .flatMap(session -> readOpen(new VaultId(closed.id()), session))
                .orElse(closed);
    }

    /** Empty when the vault was locked in this moment. */
    private Optional<VaultView> readOpen(VaultId id, SessionName session) {
        try {
            return Optional.of(openVaults.withVault(id, session, this::open));
        } catch (Refusal refusal) {
            if (refusal.code() == ErrorCode.VAULT_LOCKED) {
                return Optional.empty();
            }
            throw refusal;
        }
    }

    /**
     * The open vault with its labels, its name and its persons. The version is read first. After a
     * change in between it is too old, and the next change is refused. The other order would
     * overwrite what nobody has seen.
     */
    VaultView open(Tx tx, VaultRef ref, OpenVault open) {
        VaultRow vault = vaults.myRow(tx).orElseThrow();
        VaultView closed = view(tx, vault, labels.all(tx, ref, open));
        return contents.open(tx, ref, open)
                .map(closed::with)
                .orElseGet(() -> {
                    SafeLog.warn(LogEvent.VAULT_CONTENT_DAMAGED);
                    return closed.withDamage();
                });
    }

    private VaultView create(Tx tx, VaultId id) {
        if (!vaults.create(tx, id)) {
            // Without a vault, the user row is missing. GET /api/me makes it after the login.
            throw new Refusal(
                    vaults.mine(tx).isPresent()
                            ? ErrorCode.VAULT_EXISTS
                            : ErrorCode.LOGIN_REQUIRED);
        }
        // The new row waited for a deletion of the account that began before it.
        if (accounts.isClosing(tx)) {
            throw new Refusal(ErrorCode.ACCOUNT_CLOSING);
        }
        // Without the ID of the vault: the delete list keeps it together with the user ID, so it
        // would link the log to a person whose account is gone.
        log.add(
                tx,
                new AccessEvent(
                        AccessAction.VAULT_CREATED,
                        Optional.empty(),
                        Planted.is(Planted.Fault.THE_VAULT_ID_IN_THE_LOG)
                                ? Optional.of(id.value())
                                : Optional.empty(),
                        Optional.empty()));
        return find(tx, id).orElseThrow();
    }

    /** Empty when the user has another vault now. */
    private Optional<VaultView> find(Tx tx, VaultId id) {
        return vaults.myRow(tx)
                .filter(vault -> vault.ref().id().equals(id))
                .map(vault -> view(tx, vault));
    }

    private VaultView view(Tx tx, VaultRow vault) {
        return view(tx, vault, Map.of());
    }

    private VaultView view(
            Tx tx, VaultRow vault, Map<MethodId, OpenedRecord<UnlockMethodContentV1>> known) {
        List<StoredMethod> all = methods.all(tx, vault.ref());
        Map<MethodId, RestoredUse> old = restored.of(tx, vault.ref(), all);
        return VaultView.closed(
                vault,
                all.stream()
                        .map(method -> MethodView.of(method, known).with(old.get(method.id())))
                        .toList(),
                keyChanges.newest(tx, vault.ref()).map(KeyChangeView::of).orElse(null));
    }
}
