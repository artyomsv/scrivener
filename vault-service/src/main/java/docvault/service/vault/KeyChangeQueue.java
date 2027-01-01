package docvault.service.vault;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The vaults whose key change has work, each with the time of its next step. A vault is in it at
 * most once. The worker takes a vault out, so one that comes again during its step is not lost.
 */
final class KeyChangeQueue {

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();

    /** By System.nanoTime(), which can be negative. So only differences count. */
    private final Map<VaultId, Long> due = new HashMap<>();

    /** The earlier one of two times counts. */
    void add(VaultId vault, Duration wait) {
        long time = System.nanoTime() + wait.toNanos();
        lock.lock();
        try {
            due.merge(vault, time, (one, other) -> one - other <= 0 ? one : other);
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** Waits for the first vault whose time has come. */
    VaultId take() throws InterruptedException {
        lock.lockInterruptibly();
        try {
            while (true) {
                long now = System.nanoTime();
                Optional<Map.Entry<VaultId, Long>> first =
                        due.entrySet().stream()
                                .min((one, other) ->
                                        Long.signum(one.getValue() - other.getValue()));
                if (first.isEmpty()) {
                    changed.await();
                } else if (first.get().getValue() - now <= 0) {
                    VaultId vault = first.get().getKey();
                    due.remove(vault);
                    return vault;
                } else {
                    changed.awaitNanos(first.get().getValue() - now);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    /** The time until its next step. Empty when it is not here. */
    Optional<Duration> waitOf(VaultId vault) {
        lock.lock();
        try {
            return Optional.ofNullable(due.get(vault))
                    .map(time -> Duration.ofNanos(time - System.nanoTime()));
        } finally {
            lock.unlock();
        }
    }
}
