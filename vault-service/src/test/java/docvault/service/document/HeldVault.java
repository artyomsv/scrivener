package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.db.Work;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Requests that come while another transaction holds the row of their vault. */
final class HeldVault {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    /** The lock of the service. */
    private static final String LOCK = "SELECT id::text FROM vault.vault FOR NO KEY UPDATE";

    private HeldVault() {}

    /** What another instance does: a new epoch, and then each data key follows. */
    static int changeTheKey(Tx tx) {
        tx.update("UPDATE vault.vault SET epoch = epoch + 1", Binder.NONE);
        return tx.update("UPDATE vault.data_key SET epoch = epoch + 1", Binder.NONE);
    }

    /**
     * Holds the row of the vault on a second connection and does this work. It commits only when
     * each request waits or has its answer.
     */
    static List<HttpResponse<String>> send(
            TestUsers users,
            String sub,
            Work<Integer> work,
            List<Callable<HttpResponse<String>>> requests)
            throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
            List<Future<HttpResponse<String>>> sent =
                    users.asUser(
                            sub,
                            tx -> {
                                tx.list(LOCK, Binder.NONE, row -> row.getString(1));
                                work.in(tx);
                                List<Future<HttpResponse<String>>> started = new ArrayList<>();
                                requests.forEach(request -> started.add(threads.submit(request)));
                                waitFor(started);
                                return started;
                            });
            List<HttpResponse<String>> answers = new ArrayList<>();
            for (Future<HttpResponse<String>> answer : sent) {
                answers.add(answer.get());
            }
            return answers;
        }
    }

    /**
     * Each question runs a program in the container of the database, so this is no busy loop. A
     * request that does not wait ends, and then its answer shows the fault.
     */
    private static void waitFor(List<Future<HttpResponse<String>>> requests) {
        Instant end = Instant.now().plus(LIMIT);
        try {
            while (RowLocks.waiting() + requests.stream().filter(Future::isDone).count()
                    < requests.size()) {
                assertTrue(Instant.now().isBefore(end), "a request neither waits nor ends");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
