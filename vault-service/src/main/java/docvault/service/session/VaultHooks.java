package docvault.service.session;

import docvault.service.vault.VaultId;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * What {@link OpenVaults} needs from the service around it. A test gives its own ones.
 *
 * @param mayOpen false when another instance can work soon
 * @param later runs the work in another thread after this time
 */
record VaultHooks(
        BooleanSupplier mayOpen,
        Consumer<VaultId> opened,
        Consumer<VaultId> closed,
        BiConsumer<Duration, Runnable> later) {

    /** The timer of the JDK only starts the thread, so slow work of one vault stops no other. */
    static void runLater(Duration time, Runnable work) {
        CompletableFuture.delayedExecutor(
                        time.toMillis(),
                        TimeUnit.MILLISECONDS,
                        command -> Thread.ofVirtual().name("vault-timer").start(command))
                .execute(work);
    }
}
