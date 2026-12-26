package docvault.service.period;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.account.TestUsers;
import docvault.service.db.RowLocks;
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

/** Requests at the same time, in a known order. */
final class Together {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    private Together() {}

    /** The first work is done, but it is committed only when all requests wait for it. */
    static List<HttpResponse<String>> allWaitFor(
            TestUsers users,
            String sub,
            Work<?> first,
            List<Callable<HttpResponse<String>>> requests)
            throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
            List<Future<HttpResponse<String>>> sent =
                    users.asUser(
                            sub,
                            tx -> {
                                first.in(tx);
                                List<Future<HttpResponse<String>>> started = new ArrayList<>();
                                for (Callable<HttpResponse<String>> request : requests) {
                                    started.add(threads.submit(request));
                                }
                                waitUntilSoManyWait(requests.size());
                                return started;
                            });
            List<HttpResponse<String>> answers = new ArrayList<>();
            for (Future<HttpResponse<String>> answer : sent) {
                answers.add(answer.get());
            }
            return answers;
        }
    }

    /** Each question runs a program in the container of the database, so this is no busy loop. */
    private static void waitUntilSoManyWait(int number) {
        Instant end = Instant.now().plus(LIMIT);
        try {
            while (RowLocks.waiting() < number) {
                assertTrue(Instant.now().isBefore(end), "not all requests wait");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
