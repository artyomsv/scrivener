package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.service.vault.VaultId;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gives one open vault a new key (docs/spec/01, section 16.1). From before the transaction until
 * the new key is in memory, nobody else uses the vault. So no work reads with one key what the
 * change has locked with the other one.
 */
final class KeyExchange {

    private final OpenVaults vaults;
    private final VaultPlaces places;
    private final SessionCheck sessions;
    private final VaultId id;

    /** From here on, a fault does not say whether the database has the new key. */
    private final AtomicBoolean mayBeCommitted = new AtomicBoolean();

    KeyExchange(OpenVaults vaults, VaultPlaces places, SessionCheck sessions, VaultId id) {
        this.vaults = vaults;
        this.places = places;
        this.sessions = sessions;
        this.id = id;
    }

    <T> T run(SessionName session, NewKeyWork<T> work) {
        Optional<OpenVault> placed = Optional.empty();
        OpenVault old = startChange();
        places.startExchange(id);
        try (KeyBytes key = KeyBytes.random()) {
            OpenVault next = old.withNextKey(key);
            next.startUse();
            try {
                NewKeyWork.Done<T> done = change(session, old, next, work);
                if (done.keepsOldKey()) {
                    next.keepOldKey(old);
                }
                if (done.vault().isPresent() && places.replace(old, next)) {
                    placed = Optional.of(next);
                    old.overwriteKey();
                }
                return done.value();
            } finally {
                next.endUse();
                if (placed.isEmpty()) {
                    next.overwriteKey();
                }
            }
        } finally {
            places.endExchange(id);
            old.endChange();
            // A lock during the change left the vault to us.
            placed.ifPresentOrElse(vaults::check, () -> vaults.timeLeftOrDrop(old));
        }
    }

    /** Another key change can end while this one waits. Then the vault is there as a new object. */
    private OpenVault startChange() {
        while (true) {
            OpenVault vault = vaults.listed(id);
            vault.startChange();
            if (places.holds(vault)) {
                return vault;
            }
            vault.endChange();
        }
    }

    private <T> NewKeyWork.Done<T> change(
            SessionName session, OpenVault old, OpenVault next, NewKeyWork<T> work) {
        try {
            return vaults.inUse(
                    old,
                    (tx, ref, vault) -> {
                        mayBeCommitted.set(false);
                        if (!sessions.isValid(tx, ref, session)) {
                            throw new Refusal(ErrorCode.VAULT_LOCKED);
                        }
                        NewKeyWork.Done<T> done = work.in(tx, ref, vault, next);
                        mayBeCommitted.set(true);
                        return done;
                    });
        } catch (RuntimeException | Error failure) {
            if (mayBeCommitted.get()) {
                // The next unlock reads which key it is (stop C3 of section 16.2).
                vaults.drop(old);
            }
            throw failure;
        }
    }
}
