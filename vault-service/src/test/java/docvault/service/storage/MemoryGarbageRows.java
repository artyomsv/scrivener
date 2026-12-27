package docvault.service.storage;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Stands for the rows of the database that {@link UnknownFiles} asks for. */
final class MemoryGarbageRows implements GarbageRows {

    static final Instant NOW = Instant.EPOCH.plus(Duration.ofDays(100));

    final Set<ObjectName> names = new HashSet<>();
    final Map<ObjectName, Instant> since = new HashMap<>();
    Instant now = NOW;
    long withoutRow;
    boolean hasStored = true;
    GarbageState state = new GarbageState(false, 0);
    Instant countedAt = NOW;
    Runnable beforeQuestion = () -> {};
    Runnable beforeStop = () -> {};

    @Override
    public Instant now() {
        return now;
    }

    @Override
    public Set<ObjectName> known(List<ObjectName> asked) {
        beforeQuestion.run();
        return asked.stream().filter(names::contains).collect(Collectors.toSet());
    }

    @Override
    public boolean hasStored() {
        return hasStored;
    }

    @Override
    public GarbageState state() {
        return state;
    }

    @Override
    public void stop() {
        beforeStop.run();
        state = new GarbageState(true, 0);
    }

    @Override
    public void lowerPermission(int permitted) {
        state = new GarbageState(state.isStopped(), Math.min(state.permitted(), permitted));
    }

    @Override
    public Map<ObjectName, Instant> remembered(Duration gap) {
        return isCountLate(gap) ? Map.of() : Map.copyOf(since);
    }

    @Override
    public void setCounted(long number, List<ObjectName> kept, List<ObjectName> fresh) {
        countedAt = now;
        withoutRow = number;
        since.keySet().retainAll(kept);
        fresh.forEach(name -> since.putIfAbsent(name, now));
    }

    @Override
    public boolean isCountLate(Duration age) {
        return countedAt.isBefore(now.minus(age));
    }

    /** As the command "release-garbage" does. */
    void release(int permitted) {
        state = new GarbageState(false, permitted);
    }
}
