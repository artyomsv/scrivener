package docvault.stack;

import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import docvault.stack.Report.Reason;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.Inflater;

/** What the search of one place found until now, and how much it may still unpack. */
final class Findings implements AutoCloseable {

    /** How many packed parts may stand inside each other, and how many bytes one place may give. */
    record Limits(int depth, long bytes) {
        static final Limits USUAL = new Limits(6, 1L << 30);
    }

    private final Place place;

    private final Limits limits;

    private final Set<Hit> hits = new LinkedHashSet<>();

    /** The first one of each reason. A broken place could have thousands. */
    private final Map<Reason, Fault> faults = new EnumMap<>(Reason.class);

    /** Random bytes start many parts that end at once, so the next part takes the same inflater. */
    private final Map<Packing, Deque<Inflater>> free = new EnumMap<>(Packing.class);

    private long unpacked;

    private String file = "";

    Findings(Place place, Limits limits) {
        this.place = place;
        this.limits = limits;
        for (Packing packing : Packing.values()) {
            free.put(packing, new ArrayDeque<>());
        }
    }

    /** From here the bytes are those of this file of the place. Empty when it has no files. */
    void readsFile(String name) {
        file = name.isEmpty() ? "" : " in " + name;
    }

    String file() {
        return file;
    }

    void hit(MarkerForm form) {
        hits.add(new Hit(place.kind(), place.name(), form.marker().name(), form.name()));
    }

    void fault(Reason reason) {
        fault(reason, "");
    }

    /**
     * @param where the packing, the position, the file and the header, and no content
     */
    void fault(Reason reason, String where) {
        faults.putIfAbsent(reason, new Fault(place.kind(), place.name(), reason, where));
    }

    boolean isTooDeep(int depth) {
        return depth > limits.depth();
    }

    /** False when the place has unpacked too much. Then nothing more of it is unpacked. */
    boolean mayUnpack(int more) {
        unpacked += more;
        if (unpacked > limits.bytes()) {
            fault(Reason.TOO_LARGE);
        }
        return unpacked <= limits.bytes();
    }

    Inflater inflater(Packing packing) {
        Inflater used = free.get(packing).poll();
        return used == null ? packing.inflater() : used;
    }

    void giveBack(Packing packing, Inflater inflater) {
        inflater.reset();
        free.get(packing).push(inflater);
    }

    Report report() {
        return new Report(hits, Set.copyOf(faults.values()));
    }

    @Override
    public void close() {
        free.values().forEach(inflaters -> inflaters.forEach(Inflater::end));
    }
}
