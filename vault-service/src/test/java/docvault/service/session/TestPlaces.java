package docvault.service.session;

import docvault.service.ops.InstanceLockLost;
import docvault.service.vault.VaultId;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/** The places for open vaults are few, and all tests of one service share them. */
public final class TestPlaces {

    private TestPlaces() {}

    /** Closes all vaults, so the next test finds a place. The session rows stay. */
    public static void free(OpenVaults vaults) {
        vaults.instanceLockLost(new InstanceLockLost());
    }

    /** Does this work while another thread holds the open vault, as at a change of its key. */
    public static <T> T duringAChange(OpenVaults vaults, VaultId id, Callable<T> work) {
        ReentrantReadWriteLock lock = TestMemory.lockOf(vaults.listed(id));
        CountDownLatch end = new CountDownLatch(1);
        Thread change =
                Thread.ofPlatform()
                        .start(() -> {
                            lock.writeLock().lock();
                            try {
                                end.await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            } finally {
                                lock.writeLock().unlock();
                            }
                        });
        try {
            TestMemory.until(lock::isWriteLocked);
            return work.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            end.countDown();
            TestMemory.until(() -> !change.isAlive());
        }
    }
}
