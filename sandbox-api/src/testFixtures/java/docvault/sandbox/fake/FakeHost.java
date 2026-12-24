package docvault.sandbox.fake;

import docvault.sandbox.HostNotFitException;
import docvault.sandbox.UnitRef;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The host of the fake arm: units in memory, and the faults that a test plans. It lives longer than
 * a {@link FakeSandboxRuntime}, like a real host outlives the runner.
 */
public final class FakeHost {

    static final String NETWORK = "network";

    private static final Set<String> PARTS = Set.of(NETWORK, "gateway", "sandbox");

    private final Map<UnitRef, FakeRun> plans = new HashMap<>();
    private final Map<UnitRef, Set<String>> units = new LinkedHashMap<>();
    private final Optional<BrokenPromise> broken;
    private Optional<HostNotFitException.Code> notFit = Optional.empty();
    private int failingDestroys;

    public FakeHost() {
        this(Optional.empty());
    }

    private FakeHost(Optional<BrokenPromise> broken) {
        this.broken = broken;
    }

    static FakeHost breaking(BrokenPromise promise) {
        return new FakeHost(Optional.of(promise));
    }

    /** Without a plan, a unit exits with 0. */
    public synchronized void plan(UnitRef unit, FakeRun run) {
        plans.put(unit, run);
    }

    /** From now on, the check of the host fails. */
    public synchronized void planNotFit(HostNotFitException.Code code) {
        notFit = Optional.of(code);
    }

    /** The next calls of destroy throw an exception and change nothing. */
    public synchronized void planFailingDestroys(int count) {
        failingDestroys = count;
    }

    /** The unit goes away without its runner. */
    public synchronized void lose(UnitRef unit) {
        units.remove(unit);
    }

    /** What exists of this unit. */
    public synchronized Set<String> partsOf(UnitRef unit) {
        return units.getOrDefault(unit, Set.of());
    }

    synchronized Optional<HostNotFitException.Code> notFit() {
        return notFit;
    }

    synchronized boolean takeFailingDestroy() {
        if (failingDestroys == 0) {
            return false;
        }
        failingDestroys--;
        return true;
    }

    boolean breaks(BrokenPromise promise) {
        return broken.equals(Optional.of(promise));
    }

    synchronized FakeRun create(UnitRef unit) {
        if (units.putIfAbsent(unit, PARTS) != null) {
            throw new IllegalStateException("The unit exists already");
        }
        return planOf(unit);
    }

    /** The run of a unit that exists. */
    synchronized Optional<FakeRun> runOf(UnitRef unit) {
        return units.containsKey(unit) ? Optional.of(planOf(unit)) : Optional.empty();
    }

    synchronized void keepOnly(UnitRef unit, String part) {
        units.computeIfPresent(unit, (ref, parts) -> Set.of(part));
    }

    synchronized void removeAll() {
        units.clear();
    }

    synchronized List<UnitRef> units() {
        return List.copyOf(units.keySet());
    }

    private FakeRun planOf(UnitRef unit) {
        return plans.getOrDefault(unit, FakeRun.exits(0));
    }
}
