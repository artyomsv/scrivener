package docvault.service.account;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.account.dao.UserDao;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.AccountTasks;
import docvault.service.session.VaultLock;
import docvault.service.vault.VaultId;
import docvault.service.vault.Vaults;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import docvault.service.web.VaultCookie;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Asks for the deletion of the own account, and cancels it (docs/spec/02, section 14.2). From the
 * request on, the account is CLOSING and has no vault session. The steps of the deletion itself are
 * in the package deletion.
 */
@Singleton
class AccountDeletions {

    /** What stays as it is until the transaction ends. */
    private record Held(Optional<VaultId> vault, UserState state) {}

    private final Sql sql;
    private final Idempotency idempotency;
    private final CurrentUser user;
    private final CurrentVertxRequest request;
    private final UserDao users;
    private final Vaults vaults;
    private final AccountTasks tasks;
    private final DeletionProof proof;
    private final VaultLock lock;
    private final AccessLog log;
    private final MyAccount account;

    @Inject
    AccountDeletions(
            Sql sql,
            Idempotency idempotency,
            CurrentUser user,
            CurrentVertxRequest request,
            UserDao users,
            Vaults vaults,
            AccountTasks tasks,
            DeletionProof proof,
            VaultLock lock,
            AccessLog log,
            MyAccount account) {
        this.sql = sql;
        this.idempotency = idempotency;
        this.user = user;
        this.request = request;
        this.users = users;
        this.vaults = vaults;
        this.tasks = tasks;
        this.proof = proof;
        this.lock = lock;
        this.log = log;
        this.account = account;
    }

    /** With a fresh check the deletion runs from now on. With a fresh login it waits first. */
    AccountView ask() {
        RoutingContext context = request.getCurrent();
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        proof.prepare(context, login);
        AtomicReference<VaultId> closed = new AtomicReference<>();
        AccountView view;
        try {
            view =
                    sql.asUser(tx -> {
                        closed.set(null);
                        return idempotency.once(
                                tx,
                                id -> {
                                    begin(tx, id, context, login).ifPresent(closed::set);
                                    return account.view(tx);
                                },
                                id -> Optional.of(account.view(tx)));
                    });
        } finally {
            // Also after a fault, because a commit can work and still give one.
            Optional.ofNullable(closed.get())
                    .ifPresent(vault -> lock.dropClosing(login.sub(), vault));
        }
        if (closed.get() != null) {
            // Not after a repeated request: the cookie can be of a session after a cancel then.
            VaultCookie.delete(context);
        }
        return view;
    }

    /** Gives the vault that has no session any more. */
    private Optional<VaultId> begin(Tx tx, UUID id, RoutingContext context, Login login) {
        Held held = hold(tx);
        // A repeated request cannot pass this again, so it is inside of "create".
        boolean isAtOnce = proof.permitsAtOnce(tx, context, login);
        if (held.state() == UserState.CLOSING) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        if (isAtOnce) {
            tasks.start(tx, id, held.vault());
        } else {
            tasks.plan(tx, id, held.vault());
        }
        users.setState(tx, UserState.CLOSING, held.vault());
        lock.endAllOfClosing(tx);
        add(tx, AccessAction.ACCOUNT_DELETION_PLANNED);
        return held.vault();
    }

    /**
     * Needs only the login. The person can have lost the vault code and the recovery key, and
     * nobody can unlock the vault now.
     */
    AccountView cancel() {
        return sql.asUser(tx -> {
            Held held = hold(tx);
            if (!tasks.cancel(tx)) {
                throw new Refusal(ErrorCode.STATE_CONFLICT);
            }
            users.setState(tx, UserState.ACTIVE, held.vault());
            add(tx, AccessAction.ACCOUNT_DELETION_CANCELLED);
            return account.view(tx);
        });
    }

    /**
     * Locks the row of the vault and then the row of the user, as each other transaction does. So a
     * session that starts now, and a new vault, come before this or see its result.
     */
    private Held hold(Tx tx) {
        vaults.holdMine(tx);
        UserState state = users.hold(tx).orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        // Until the row of the user was locked, a first or a new vault could come.
        return new Held(vaults.holdMine(tx), state);
    }

    private void add(Tx tx, AccessAction action) {
        log.add(tx, new AccessEvent(action, Optional.empty(), Optional.empty(), Optional.empty()));
    }
}
