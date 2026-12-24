package docvault.sandbox.fake;

import docvault.sandbox.EndKind;
import docvault.sandbox.GatewayReport;
import docvault.sandbox.HostNotFitException;
import docvault.sandbox.SandboxRuntime;
import docvault.sandbox.StopSignal;
import docvault.sandbox.UnitEnd;
import docvault.sandbox.UnitRef;
import docvault.sandbox.UnitSecrets;
import docvault.sandbox.UnitSpec;
import docvault.sandbox.UnitStartException;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The fake arm. A {@link FakeHost} holds its units and its planned faults. */
public final class FakeSandboxRuntime implements SandboxRuntime {

    private static final Duration STEP = Duration.ofMillis(10);

    private final FakeHost host;
    private final Set<UnitRef> startedHere = ConcurrentHashMap.newKeySet();

    public FakeSandboxRuntime(FakeHost host) {
        this.host = host;
    }

    @Override
    public void checkHost() {
        Optional<HostNotFitException.Code> notFit = host.notFit();
        if (notFit.isPresent()) {
            throw new HostNotFitException(notFit.get());
        }
    }

    @Override
    public UnitRef start(UnitSpec spec, UnitSecrets secrets) throws UnitStartException {
        UnitRef unit = spec.ref();
        try {
            Optional<UnitStartException.Code> error = host.create(unit).startError();
            if (error.isPresent()) {
                if (!host.breaks(BrokenPromise.KEEPS_REST_OF_FAILED_START)) {
                    host.lose(unit);
                }
                throw new UnitStartException(error.get());
            }
            startedHere.add(unit);
            return unit;
        } finally {
            if (!host.breaks(BrokenPromise.KEEPS_SECRETS)) {
                secrets.clear();
            }
        }
    }

    @Override
    public UnitEnd await(UnitRef unit, Duration max, StopSignal stop) {
        StopSignal seen = host.breaks(BrokenPromise.IGNORES_STOP) ? new StopSignal() : stop;
        long start = System.nanoTime();
        while (true) {
            Optional<UnitEnd> end = endOf(unit);
            if (end.isPresent()) {
                return end.get();
            }
            if (isSetAfterOneStep(seen)) {
                return UnitEnd.without(EndKind.STOPPED, 0);
            }
            if (System.nanoTime() - start >= max.toNanos()
                    && !host.breaks(BrokenPromise.IGNORES_DEADLINE)) {
                return UnitEnd.without(EndKind.TIME_OVER, 0);
            }
        }
    }

    @Override
    public Optional<GatewayReport> gatewayReport(UnitRef unit) {
        Optional<FakeRun> run = host.runOf(unit);
        if (run.isEmpty() && host.breaks(BrokenPromise.REPORTS_GONE_UNIT)) {
            return Optional.of(new GatewayReport(0, 0, 0, 0, true));
        }
        return run.flatMap(FakeRun::report);
    }

    @Override
    public void destroy(UnitRef unit) {
        if (host.takeFailingDestroy()) {
            throw new IllegalStateException("A planned fault of destroy");
        }
        if (host.breaks(BrokenPromise.SECOND_DESTROY_FAILS) && host.partsOf(unit).isEmpty()) {
            throw new IllegalStateException("The unit is gone");
        }
        if (host.breaks(BrokenPromise.DESTROYS_ALL_UNITS)) {
            host.removeAll();
        } else if (host.breaks(BrokenPromise.LEAVES_HIDDEN_NETWORK)) {
            host.keepOnly(unit, FakeHost.NETWORK);
        } else if (!host.breaks(BrokenPromise.LEAVES_UNIT_BEHIND)) {
            host.lose(unit);
        }
    }

    @Override
    public List<UnitRef> discover() {
        return host.units().stream().filter(this::isShown).toList();
    }

    private boolean isShown(UnitRef unit) {
        if (host.breaks(BrokenPromise.LEAVES_HIDDEN_NETWORK)) {
            return host.partsOf(unit).size() > 1;
        }
        return !host.breaks(BrokenPromise.FORGETS_AT_RESTART) || startedHere.contains(unit);
    }

    private Optional<UnitEnd> endOf(UnitRef unit) {
        Optional<FakeRun> run = host.runOf(unit);
        if (run.isEmpty()) {
            return host.breaks(BrokenPromise.MISSES_LOSS)
                    ? Optional.empty()
                    : Optional.of(UnitEnd.without(EndKind.LOST, 0));
        }
        Optional<UnitEnd> end = run.get().end();
        return host.breaks(BrokenPromise.HIDES_CRASH)
                ? end.map(crash -> UnitEnd.exited(0, crash.peakMemoryBytes()))
                : end;
    }

    /** An interrupt counts as stop, and the thread keeps its mark. */
    private static boolean isSetAfterOneStep(StopSignal stop) {
        try {
            return stop.await(STEP);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
    }
}
