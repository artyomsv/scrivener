package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

/** Nobody without a login can make many questions to Keycloak, or stop the question of others. */
@Covers({"FR-01", "NFR-11"})
class SharedQuestionTest {

    private static final int CALLERS = 100;

    /** The questions that have reached the other side. The test answers them. */
    private final List<Promise<String>> asked = new ArrayList<>();

    private final SharedQuestion<String> question = new SharedQuestion<>(this::next);

    private synchronized Future<String> next() {
        Promise<String> answer = Promise.promise();
        asked.add(answer);
        return answer.future();
    }

    @Test
    void allCallersAtTheSameTimeShareOneQuestionAndItsAnswer() throws Exception {
        List<Future<String>> answers = askAtTheSameTime();
        assertEquals(1, asked.size());
        assertTrue(answers.stream().noneMatch(Future::isComplete), "the answer is held");

        asked.getFirst().complete("TEST-1");

        assertEquals(CALLERS, answers.size());
        assertTrue(answers.stream().allMatch(answer -> "TEST-1".equals(answer.result())));
    }

    @Test
    void afterTheEndANewCallAsksAgain() {
        Future<String> first = question.ask();
        asked.getFirst().complete("TEST-1");

        Future<String> second = question.ask();

        assertEquals(2, asked.size());
        assertFalse(second.isComplete());
        asked.getLast().complete("TEST-2");
        assertEquals("TEST-1", first.result());
        assertEquals("TEST-2", second.result());
    }

    @Test
    void afterAFaultANewCallAsksAgain() {
        IllegalStateException fault = new IllegalStateException("TEST");
        Future<String> first = question.ask();
        Future<String> other = question.ask();
        asked.getFirst().fail(fault);
        assertSame(fault, first.cause());
        assertSame(fault, other.cause());

        Future<String> second = question.ask();

        asked.getLast().complete("TEST-2");
        assertEquals("TEST-2", second.result());
    }

    @Test
    void afterAnExceptionANewCallAsksAgain() {
        IllegalStateException fault = new IllegalStateException("TEST");
        List<Integer> calls = new ArrayList<>();
        SharedQuestion<String> broken =
                new SharedQuestion<>(() -> {
                    calls.add(calls.size());
                    if (calls.size() == 1) {
                        throw fault;
                    }
                    return Future.succeededFuture("TEST-2");
                });

        assertSame(fault, broken.ask().cause());

        assertEquals("TEST-2", broken.ask().result());
        assertEquals(2, calls.size());
    }

    private List<Future<String>> askAtTheSameTime() throws Exception {
        CyclicBarrier start = new CyclicBarrier(CALLERS);
        List<Future<String>> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            List<java.util.concurrent.Future<Future<String>>> calls = new ArrayList<>();
            for (int caller = 0; caller < CALLERS; caller++) {
                calls.add(
                        threads.submit(() -> {
                            start.await();
                            return question.ask();
                        }));
            }
            for (java.util.concurrent.Future<Future<String>> call : calls) {
                answers.add(call.get());
            }
        }
        return answers;
    }
}
