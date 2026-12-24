package docvault.sandbox.fake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.sandbox.EndKind;
import docvault.sandbox.GatewayReport;
import docvault.sandbox.HostNotFitException;
import docvault.sandbox.StopSignal;
import docvault.sandbox.UnitEnd;
import docvault.sandbox.UnitRef;
import docvault.sandbox.UnitStartException;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The faults that a test of the runner can plan. */
class FakeSandboxRuntimeTest {

    private static final UnitRef UNIT = new UnitRef(new UUID(0, 1), 1);
    private static final Duration MAX = Duration.ofMinutes(1);

    private final FakeHost host = new FakeHost();
    private final FakeSandboxRuntime runtime = new FakeSandboxRuntime(host);

    @Test
    void aHostThatDoesNotFitGivesItsCode() {
        runtime.checkHost();
        host.planNotFit(HostNotFitException.Code.ENGINE_TOO_OLD);

        HostNotFitException error =
                assertThrows(HostNotFitException.class, () -> runtime.checkHost());

        assertEquals(HostNotFitException.Code.ENGINE_TOO_OLD, error.code());
    }

    @Test
    void aStartErrorHasThePlannedCode() {
        host.plan(UNIT, FakeRun.doesNotStart(UnitStartException.Code.WALL_OPEN));

        UnitStartException error = assertThrows(UnitStartException.class, () -> start());

        assertEquals(UnitStartException.Code.WALL_OPEN, error.code());
    }

    @Test
    void aRunEndsAsPlanned() throws UnitStartException {
        UnitEnd planned = UnitEnd.without(EndKind.OUT_OF_MEMORY, 1);
        host.plan(UNIT, FakeRun.endsWith(planned));
        start();

        assertEquals(planned, runtime.await(UNIT, MAX, new StopSignal()));
    }

    @Test
    void theReportIsThePlannedOne() throws UnitStartException {
        Optional<GatewayReport> planned = Optional.of(new GatewayReport(1, 2, 3, 4, false));
        host.plan(UNIT, FakeRun.exits(0).withReport(planned));
        start();

        assertEquals(planned, runtime.gatewayReport(UNIT));
        host.plan(UNIT, FakeRun.exits(0).withReport(Optional.empty()));
        assertEquals(Optional.empty(), runtime.gatewayReport(UNIT));
    }

    @Test
    void aUnitCanGetLost() throws UnitStartException {
        host.plan(UNIT, FakeRun.runsOn());
        start();
        host.lose(UNIT);

        assertEquals(EndKind.LOST, runtime.await(UNIT, MAX, new StopSignal()).kind());
    }

    @Test
    void destroyFailsAsOftenAsPlanned() throws UnitStartException {
        start();
        host.planFailingDestroys(1);

        assertThrows(IllegalStateException.class, () -> runtime.destroy(UNIT));
        assertEquals(List.of(UNIT), runtime.discover());
        runtime.destroy(UNIT);
        assertEquals(List.of(), runtime.discover());
    }

    @Test
    void anInterruptStopsTheWaiting() throws UnitStartException {
        host.plan(UNIT, FakeRun.runsOn());
        start();
        Thread.currentThread().interrupt();

        EndKind kind = runtime.await(UNIT, MAX, new StopSignal()).kind();

        assertEquals(EndKind.STOPPED, kind);
        assertTrue(Thread.interrupted());
        assertFalse(Thread.currentThread().isInterrupted());
    }

    private void start() throws UnitStartException {
        runtime.start(FakeArm.specOf(UNIT), FakeArm.secrets());
    }
}
