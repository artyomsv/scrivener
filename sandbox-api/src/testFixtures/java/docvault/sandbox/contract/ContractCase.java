package docvault.sandbox.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.sandbox.EndKind;
import docvault.sandbox.SandboxRuntime;
import docvault.sandbox.StopSignal;
import docvault.sandbox.UnitEnd;
import docvault.sandbox.UnitRef;
import docvault.sandbox.UnitSecrets;
import docvault.sandbox.UnitSpec;
import docvault.sandbox.UnitStartException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;

/** The checks of the contract, and the units that one of them used. */
final class ContractCase {

    private static final Duration SHORT = Duration.ofMillis(100);

    private final ArmUnderTest arm;
    private final SandboxRuntime runtime;
    private final List<UnitRef> units = new ArrayList<>();

    ContractCase(ArmUnderTest arm) {
        this.arm = arm;
        this.runtime = arm.newRuntime();
    }

    /** So that a red check of a real arm leaves no container for the next one. */
    void cleanUp() {
        for (UnitRef unit : units) {
            try {
                arm.newRuntime().destroy(unit);
            } catch (RuntimeException ignored) {
                // The checks judge destroy. Here it would hide their answer.
            }
        }
    }

    void aUnitIsFoundUntilItIsDestroyed() throws UnitStartException {
        UnitRef unit = start(newUnit(), Behaviour.RUNS_ON);
        // The control: the look at the host sees a unit that exists.
        assertFalse(arm.partsOf(unit).isEmpty());
        assertTrue(runtime.discover().contains(unit));

        runtime.destroy(unit);

        assertGone(unit);
    }

    void theExitCodeIsReported() throws UnitStartException {
        UnitEnd good = await(start(newUnit(), Behaviour.ENDS_WELL), longTime(), new StopSignal());
        UnitEnd crash = await(start(newUnit(), Behaviour.CRASHES), longTime(), new StopSignal());

        assertEquals(EndKind.EXITED, good.kind());
        assertEquals(OptionalInt.of(0), good.exitCode());
        assertEquals(EndKind.EXITED, crash.kind());
        assertNotEquals(OptionalInt.of(0), crash.exitCode());
    }

    void aStopEndsTheWaiting() throws UnitStartException {
        UnitRef unit = start(newUnit(), Behaviour.RUNS_ON);
        StopSignal stop = new StopSignal();
        Thread.ofVirtual()
                .start(() -> {
                    LockSupport.parkNanos(SHORT.toNanos());
                    stop.set();
                });

        assertEquals(EndKind.STOPPED, await(unit, longTime(), stop).kind());
    }

    void theDeadlineEndsTheWaiting() throws UnitStartException {
        UnitRef unit = start(newUnit(), Behaviour.RUNS_ON);

        assertEquals(EndKind.TIME_OVER, await(unit, SHORT, new StopSignal()).kind());
    }

    void destroyCanBeRepeated() throws UnitStartException {
        UnitRef unit = start(newUnit(), Behaviour.RUNS_ON);
        runtime.destroy(unit);
        runtime.destroy(unit);
        runtime.destroy(newUnit());

        assertGone(unit);
    }

    void destroyEndsOnlyOneAttempt() throws UnitStartException {
        UnitRef first = start(newUnit(), Behaviour.RUNS_ON);
        UnitRef second = start(new UnitRef(first.jobId(), 2), Behaviour.RUNS_ON);
        Set<String> before = arm.partsOf(second);

        runtime.destroy(first);

        assertGone(first);
        assertEquals(before, arm.partsOf(second));
        assertTrue(runtime.discover().contains(second));
    }

    void aNewRunnerFindsAnOldUnit() throws UnitStartException {
        UnitRef unit = start(newUnit(), Behaviour.RUNS_ON);
        SandboxRuntime afterRestart = arm.newRuntime();
        assertTrue(afterRestart.discover().contains(unit));

        afterRestart.destroy(unit);

        assertGone(unit);
    }

    void aFailedStartLeavesNothing() {
        UnitRef unit = newUnit();
        assertThrows(UnitStartException.class, () -> start(unit, Behaviour.DOES_NOT_START));

        assertGone(unit);
    }

    void theSecretsAreCleared() throws UnitStartException {
        UnitSecrets good = arm.newSecrets();
        runtime.start(specOf(newUnit(), Behaviour.RUNS_ON), good);
        assertTrue(good.isCleared());

        UnitSecrets failed = arm.newSecrets();
        UnitSpec spec = specOf(newUnit(), Behaviour.DOES_NOT_START);
        assertThrows(UnitStartException.class, () -> runtime.start(spec, failed));
        assertTrue(failed.isCleared());
    }

    void aLostUnitIsNoticed() throws UnitStartException {
        UnitRef unit = start(newUnit(), Behaviour.RUNS_ON);
        arm.newRuntime().destroy(unit);

        assertEquals(EndKind.LOST, await(unit, SHORT, new StopSignal()).kind());
    }

    /** A report with zeros would look like a run without cost. */
    void aGoneUnitHasNoReport() throws UnitStartException {
        UnitRef unit = start(newUnit(), Behaviour.ENDS_WELL);
        runtime.destroy(unit);

        assertEquals(Optional.empty(), runtime.gatewayReport(unit));
    }

    private static UnitRef newUnit() {
        return new UnitRef(UUID.randomUUID(), 1);
    }

    private UnitRef start(UnitRef unit, Behaviour behaviour) throws UnitStartException {
        assertEquals(unit, runtime.start(specOf(unit, behaviour), arm.newSecrets()));
        return unit;
    }

    private UnitSpec specOf(UnitRef unit, Behaviour behaviour) {
        units.add(unit);
        return arm.spec(unit, behaviour);
    }

    private Duration longTime() {
        return arm.patience().multipliedBy(2);
    }

    private UnitEnd await(UnitRef unit, Duration max, StopSignal stop) {
        return assertTimeoutPreemptively(arm.patience(), () -> runtime.await(unit, max, stop));
    }

    private void assertGone(UnitRef unit) {
        assertEquals(Set.of(), arm.partsOf(unit));
        assertFalse(arm.newRuntime().discover().contains(unit));
    }
}
