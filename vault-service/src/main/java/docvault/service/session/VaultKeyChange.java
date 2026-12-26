package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.service.account.Login;
import docvault.service.db.Tx;
import docvault.service.session.dao.SessionKeyDao;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.VaultCookie;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * A new vault key for the open vault of one browser (docs/spec/01, section 16.1). This session goes
 * on with the new key. All other sessions of the vault end, because their rows have the old one.
 */
@Singleton
public class VaultKeyChange {

    private final OpenVaults vaults;
    private final VaultSessionDao sessions;
    private final SessionKeyDao keys;
    private final VaultLock lock;

    @Inject
    VaultKeyChange(
            OpenVaults vaults, VaultSessionDao sessions, SessionKeyDao keys, VaultLock lock) {
        this.vaults = vaults;
        this.sessions = sessions;
        this.keys = keys;
        this.lock = lock;
    }

    /** The caller is in no transaction and in no use of the vault. */
    public <T> T run(RoutingContext context, Login login, VaultId id, NewKeyWork<T> work) {
        SessionName name = SessionName.sentBy(context, login).orElseThrow(VaultKeyChange::locked);
        try (KeyBytes sessionSecret =
                VaultCookie.read(context).orElseThrow(VaultKeyChange::locked)) {
            return vaults.exchangeOf(id)
                    .run(
                            name,
                            (tx, ref, old, next) -> {
                                NewKeyWork.Done<T> done = work.in(tx, ref, old, next);
                                done.vault()
                                        .ifPresent(vault -> {
                                            keep(tx, vault, name, login, sessionSecret, next);
                                            lock.endOthers(tx, vault, name);
                                        });
                                return done;
                            });
        }
    }

    private void keep(
            Tx tx,
            VaultRef vault,
            SessionName name,
            Login login,
            KeyBytes sessionSecret,
            OpenVault next) {
        StoredSession own =
                sessions.valid(tx, name.lookupId(), name.sid()).orElseThrow(VaultKeyChange::locked);
        LockContext.Session bound =
                new LockContext.Session(
                        vault.id().value(),
                        own.id().value(),
                        login.sub(),
                        login.sid(),
                        vault.epoch(),
                        own.ends().totalEndsAt());
        byte[] locked = next.lockForSession(sessionSecret, bound);
        if (!keys.lockAgain(tx, vault, name.lookupId(), name.sid(), locked)) {
            throw locked();
        }
    }

    private static Refusal locked() {
        return new Refusal(ErrorCode.VAULT_LOCKED);
    }
}
