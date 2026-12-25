package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.InstanceLock.Answer;
import docvault.service.log.LogLines;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.eclipse.microprofile.health.HealthCheckResponse.Status;
import org.junit.jupiter.api.Test;

/** T-OPS-01: what the service does with each answer about the instance lock. */
@Covers("NFR-61")
class InstanceGuardTest {

    private static final String WAITS = "instance_lock_waits";
    private static final String TAKEN = "instance_lock_taken null";

    private final Deque<Answer> answers = new ArrayDeque<>();
    private final List<String> calls = new ArrayList<>();
    private final InstanceGuard guard =
            new InstanceGuard(answers::removeFirst, this::drop, () -> calls.add("release"));

    private boolean broken;

    /** Notes if the service still said that it holds the lock. */
    private void drop() {
        calls.add("drop, held " + guard.isHeld());
        if (broken) {
            throw new IllegalStateException("TEST-fault");
        }
    }

    @Test
    void beforeTheFirstAnswerTheServiceIsNotReady() {
        assertFalse(guard.isHeld());
        assertEquals(Status.DOWN, new InstanceReady(guard).call().getStatus());
    }

    @Test
    void aLoneInstanceIsReadyAtOnceAndWritesNoLine() {
        assertEquals(List.of(), linesAfter(Answer.HELD, Answer.HELD));

        assertTrue(guard.isHeld());
        assertEquals(Status.UP, new InstanceReady(guard).call().getStatus());
        assertEquals(List.of(), calls);
    }

    @Test
    void aSecondInstanceWaitsWithOneLineUntilItGetsTheLock() {
        assertEquals(
                List.of(WAITS + " second_instance"),
                linesAfter(Answer.OTHER_INSTANCE, Answer.OTHER_INSTANCE));
        assertFalse(guard.isHeld());

        assertEquals(List.of(TAKEN), linesAfter(Answer.HELD));
        assertTrue(guard.isHeld());
        assertEquals(List.of(), calls);
    }

    @Test
    void aBrokenConnectionDropsTheVaultsOnceAndTheServiceTriesAgain() {
        linesAfter(Answer.HELD);

        assertEquals(
                List.of("instance_lock_lost database_refused"),
                linesAfter(Answer.NO_ANSWER, Answer.NO_ANSWER));
        assertFalse(guard.isHeld());
        assertEquals(List.of("drop, held false"), calls);

        assertEquals(
                List.of(WAITS + " second_instance", TAKEN),
                linesAfter(Answer.OTHER_INSTANCE, Answer.HELD));
        assertTrue(guard.isHeld());
        assertEquals(List.of("drop, held false"), calls);
    }

    /** Else a new lock would hide open vaults that belong to the time before the break. */
    @Test
    void theServiceIsNotReadyBeforeTheVaultsAreDropped() {
        linesAfter(Answer.HELD);
        broken = true;

        assertThrows(IllegalStateException.class, () -> linesAfter(Answer.NO_ANSWER));
        assertThrows(IllegalStateException.class, () -> linesAfter(Answer.HELD));
        assertFalse(guard.isHeld());

        broken = false;
        linesAfter(Answer.HELD);
        assertTrue(guard.isHeld());
        assertEquals(3, calls.size(), calls::toString);
    }

    @Test
    void theEndFreesTheLockAndAsksNoMore() {
        linesAfter(Answer.HELD);

        guard.close();
        guard.ask();

        assertFalse(guard.isHeld());
        assertEquals(List.of("release"), calls);
    }

    /** Asks once for each answer and gives event and code of each line. */
    private List<String> linesAfter(Answer... next) {
        answers.addAll(List.of(next));
        return LogLines.of(
                        () -> {
                            while (!answers.isEmpty()) {
                                guard.ask();
                            }
                        })
                .stream()
                .map(line -> line.getString("event") + " " + line.getString("failureCode"))
                .toList();
    }
}
