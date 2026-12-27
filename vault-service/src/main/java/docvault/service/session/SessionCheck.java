package docvault.service.session;

import docvault.service.db.Tx;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Function;

/** What the database says about an open vault, with its own clock (docs/spec/01, section 11.2). */
@Singleton
class SessionCheck {

    private final Function<Tx, Optional<VaultRef>> vaults;
    private final VaultSessionDao sessions;

    @Inject
    SessionCheck(Vaults vaults, VaultSessionDao sessions) {
        this(vaults::mine, sessions);
    }

    SessionCheck(Function<Tx, Optional<VaultRef>> vaults, VaultSessionDao sessions) {
        this.vaults = vaults;
        this.sessions = sessions;
    }

    /** Empty when the vault is gone, or when its key in memory is not the key of its epoch. */
    Optional<VaultRef> current(Tx tx, OpenVault vault) {
        return vaults.apply(tx)
                .filter(ref -> ref.id().equals(vault.id()) && ref.epoch() == vault.epoch());
    }

    /** True when the vault is there, but its key in memory is not the key of its epoch. */
    boolean hasOtherEpoch(Tx tx, OpenVault vault) {
        return vaults.apply(tx)
                .filter(ref -> ref.id().equals(vault.id()) && ref.epoch() != vault.epoch())
                .isPresent();
    }

    /** Until the last session of the vault ends. Empty when it has none. */
    Optional<Duration> timeLeft(Tx tx, VaultRef vault) {
        return sessions.timeLeft(tx, vault);
    }

    boolean isValid(Tx tx, VaultRef vault, SessionName session) {
        return sessions.valid(tx, session.lookupId(), session.sid())
                .filter(row -> fits(row, vault))
                .isPresent();
    }

    /** The session row names this vault and the epoch of its key. */
    static boolean fits(StoredSession session, VaultRef vault) {
        return session.vault().equals(vault.id()) && session.epoch() == vault.epoch();
    }
}
