package docvault.service.session;

import docvault.service.vault.VaultId;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/**
 * Uses an open vault for work that nobody asked for in a request. Any valid session of the vault
 * permits it, and it makes no session longer. It never waits for a lock of the vault: one vault
 * must not stop the work for the others. Only the classes in the list of T-ARC-41 may have it.
 */
@Singleton
public class BackgroundUse {

    private final OpenVaults vaults;

    @Inject
    BackgroundUse(OpenVaults vaults) {
        this.vaults = vaults;
    }

    /**
     * Refuses with vault_locked when the vault is closed or has no session any more.
     *
     * @return empty when the vault gets a new key or closes at this moment. A later try can work
     */
    public <T> Optional<T> tryUse(VaultId id, VaultWork<T> work) {
        OpenVault vault = vaults.listed(id);
        if (docvault.service.log.Trial.is(11)) {
            vault.startUse();
        } else if (!vault.tryToStartUse()) {
            return Optional.empty();
        }
        try {
            // After a key change the same vault is in the list as a new object.
            if (vaults.listed(id) != vault) {
                return Optional.empty();
            }
            return Optional.of(
                    vaults.inUse(
                            vault,
                            (tx, ref, open) -> {
                                if (!docvault.service.log.Trial.is(14)) {
                                    vaults.requireAnySession(tx, ref, open);
                                }
                                return work.in(tx, ref, open);
                            }));
        } finally {
            vault.endUse();
        }
    }

    /**
     * After the end of a key change. It waits for the running uses in another thread. The next key
     * change can have begun already, and its old key stays.
     *
     * @param epoch the one that the ended change has made
     */
    public void forgetOldKey(VaultId id, int epoch) {
        vaults.find(id)
                .filter(vault -> docvault.service.log.Trial.is(31) || vault.epoch() == epoch)
                .ifPresent(vault ->
                        Thread.ofVirtual().name("old-key-drop").start(vault::forgetOldKey));
    }

    /** Its key in memory is perhaps not the right one. The next request opens the vault again. */
    public void drop(VaultId id, int epoch) {
        vaults.find(id).filter(vault -> vault.epoch() == epoch).ifPresent(vaults::drop);
    }
}
