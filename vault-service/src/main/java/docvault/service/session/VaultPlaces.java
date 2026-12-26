package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.service.vault.VaultId;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * The places for open vaults. A vault that opens or closes is not in the list, but its key is in
 * memory, so it still has its place. Nobody waits for the use of a vault while holding this lock.
 */
final class VaultPlaces {

    // L04
    static final Duration MOST_WAIT = Duration.ofSeconds(5);

    private final int most;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition freed = lock.newCondition();
    private final Map<VaultId, OpenVault> open = new HashMap<>();
    private final Set<VaultId> changing = new HashSet<>();

    VaultPlaces(int most) {
        this.most = most;
    }

    Set<VaultId> ids() {
        lock.lock();
        try {
            return Set.copyOf(open.keySet());
        } finally {
            lock.unlock();
        }
    }

    List<OpenVault> all() {
        lock.lock();
        try {
            return List.copyOf(open.values());
        } finally {
            lock.unlock();
        }
    }

    Optional<OpenVault> find(VaultId id) {
        lock.lock();
        try {
            return Optional.ofNullable(open.get(id));
        } finally {
            lock.unlock();
        }
    }

    /** False when this object is dropped, also when the same vault is open again. */
    boolean holds(OpenVault vault) {
        return find(vault.id()).filter(found -> found == vault).isPresent();
    }

    /** While this holds the use, nobody overwrites the key of a vault that is in the list. */
    boolean hasOtherKey(OpenVault vault, KeyBytes vaultKey) {
        if (!vault.tryToStartUse()) {
            return false;
        }
        try {
            return holds(vault) && !vault.hasKey(vaultKey);
        } finally {
            vault.endUse();
        }
    }

    /**
     * Takes a place for a vault that opens now. When the same vault opens or closes at this moment,
     * it waits for the end of that.
     *
     * @return false when the vault is open already
     */
    boolean take(OpenVault vault) {
        lock.lock();
        try {
            if (!waitUntil(() -> !changing.contains(vault.id()))) {
                throw new Refusal(ErrorCode.SERVICE_UNAVAILABLE);
            }
            OpenVault other = open.get(vault.id());
            if (other != null) {
                if (other.epoch() != vault.epoch()) {
                    // One of the two keys is old. The next request reads the database again.
                    throw new Refusal(ErrorCode.VAULT_LOCKED);
                }
                return false;
            }
            if (open.size() + changing.size() >= most) {
                throw new Refusal(ErrorCode.VAULT_CAPACITY_REACHED);
            }
            changing.add(vault.id());
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Puts a vault with a place into the list. It asks under the lock if it may, so {@link #all()}
     * after a "no" cannot miss a vault.
     */
    void list(OpenVault vault, BooleanSupplier mayOpen) {
        lock.lock();
        try {
            if (!mayOpen.getAsBoolean()) {
                throw new Refusal(ErrorCode.SERVICE_UNAVAILABLE);
            }
            changing.remove(vault.id());
            open.put(vault.id(), vault);
            freed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** Takes the vault out of the list. Only the first caller gets true and has the work. */
    boolean startClosing(OpenVault vault) {
        lock.lock();
        try {
            if (!open.remove(vault.id(), vault)) {
                return false;
            }
            changing.add(vault.id());
            return true;
        } finally {
            lock.unlock();
        }
    }

    /** A new key for a vault in the list. False when somebody has dropped the old one. */
    boolean replace(OpenVault old, OpenVault next) {
        lock.lock();
        try {
            return open.replace(old.id(), old, next);
        } finally {
            lock.unlock();
        }
    }

    /** The key is overwritten, so another vault can have the place. */
    void free(VaultId id) {
        lock.lock();
        try {
            changing.remove(id);
            freed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** False when a vault is still in memory after {@link #MOST_WAIT}. */
    boolean waitUntilEmpty() {
        lock.lock();
        try {
            return waitUntil(() -> open.isEmpty() && changing.isEmpty());
        } finally {
            lock.unlock();
        }
    }

    private boolean waitUntil(BooleanSupplier ready) {
        long left = MOST_WAIT.toNanos();
        try {
            while (!ready.getAsBoolean()) {
                if (left <= 0) {
                    return false;
                }
                left = freed.awaitNanos(left);
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
