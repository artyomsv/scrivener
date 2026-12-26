package docvault.service.vault.dao;

import docvault.service.db.RowLocks;
import docvault.service.vault.dao.TestVaults.VaultQuestion;
import docvault.service.vault.dao.TestVaults.VaultWork;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Two transactions of one user at the same time, each on its own connection. */
public final class TwoTransactions implements AutoCloseable {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    private final TestVaults first;
    private final TestVaults second = new TestVaults();

    public TwoTransactions(TestVaults first) {
        this.first = first;
    }

    /**
     * The first work is done, but not committed, when the second one starts. The first transaction
     * ends only when the database says that the second one waits.
     *
     * @return the answer of the second one
     */
    public boolean secondWaits(String user, VaultWork<?> firstWork, VaultQuestion secondWork)
            throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<Boolean> answer =
                    first.with(
                            user,
                            (tx, vault) -> {
                                firstWork.in(tx, vault);
                                Future<Boolean> started =
                                        thread.submit(() -> second.holds(user, secondWork));
                                waitUntilOneWaits();
                                return started;
                            });
            return answer.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        }
    }

    /** Each question runs a program in the container of the database, so this is no busy loop. */
    private static void waitUntilOneWaits() {
        Instant end = Instant.now().plus(LIMIT);
        try {
            while (RowLocks.waiting() == 0) {
                if (Instant.now().isAfter(end)) {
                    throw new IllegalStateException("nobody waits for the first transaction");
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        second.close();
    }
}
