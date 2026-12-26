package docvault.service.session;

import docvault.service.vault.VaultId;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A use in another thread. It has passed the check and stays in its work until the test says go.
 */
final class BlockedUse<T> {

    private static final long LONG_SECONDS = 30;

    private final CountDownLatch inside = new CountDownLatch(1);
    private final CountDownLatch goOn = new CountDownLatch(1);
    private final CompletableFuture<T> result;

    /**
     * @param last what the use does after the go
     */
    BlockedUse(OpenVaults vaults, VaultId id, VaultWork<T> last) {
        result =
                CompletableFuture.supplyAsync(
                        () ->
                                vaults.withVault(
                                        id,
                                        (tx, ref, vault) -> {
                                            inside.countDown();
                                            await(goOn);
                                            return last.in(tx, ref, vault);
                                        }),
                        work -> Thread.ofVirtual().start(work));
        await(inside);
    }

    /** Lets the use go on, and gives its result. */
    T end() {
        goOn.countDown();
        try {
            return result.get(LONG_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(LONG_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("the other thread did not come");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
