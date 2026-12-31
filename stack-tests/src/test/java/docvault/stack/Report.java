package docvault.stack;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The result of a search. "Nothing found" counts only without a fault. It shows names of places,
 * markers and forms, and the fixed header of a packed part that broke. It shows no other content.
 */
record Report(Set<Hit> hits, Set<Fault> faults) {

    static final Report CLEAN = new Report(Set.of(), Set.of());

    enum Reason {
        /** The place, or a part of it, gave no bytes or not all of them. */
        UNREADABLE,
        /** A packed part has bytes that nobody can unpack, or it ends too early. */
        DAMAGED,
        /** A part of a ZIP file has a password or a packing that the search does not know. */
        CLOSED,
        TOO_DEEP,
        TOO_LARGE,
        /**
         * The search did not find the control marker of this kind of place, so it proves nothing.
         */
        NO_CONTROL
    }

    record Hit(Place.Kind kind, String place, String marker, String form) {}

    /**
     * @param where for a packed part: its packing, its position in the bytes of the place or of the
     *     part around it, the file of the place, and its header
     */
    record Fault(Place.Kind kind, String place, Reason reason, String where) {
        Fault(Place.Kind kind, String place, Reason reason) {
            this(kind, place, reason, "");
        }
    }

    Report {
        hits = Set.copyOf(hits);
        faults = Set.copyOf(faults);
    }

    Report and(Report other) {
        Set<Hit> allHits = new LinkedHashSet<>(hits);
        allHits.addAll(other.hits);
        Set<Fault> allFaults = new LinkedHashSet<>(faults);
        allFaults.addAll(other.faults);
        return new Report(allHits, allFaults);
    }
}
