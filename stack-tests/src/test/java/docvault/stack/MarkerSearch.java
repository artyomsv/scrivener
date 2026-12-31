package docvault.stack;

import docvault.stack.Findings.Limits;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Reason;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The search for markers in places (part 10, sections 7 and 8). Each kind of place needs a control
 * marker, which somebody wrote into a place of this kind before. If the search does not find it,
 * the report has a fault, because then "nothing found" means nothing.
 */
final class MarkerSearch {

    private static final int STEP = 1 << 16;

    private final Map<Kind, Marker> controls;

    private final Limits limits;

    MarkerSearch(Map<Kind, Marker> controls) {
        this(controls, Limits.USUAL);
    }

    MarkerSearch(Map<Kind, Marker> controls, Limits limits) {
        this.controls = Map.copyOf(controls);
        this.limits = limits;
    }

    /** The report has no hit for the control markers. */
    Report search(Collection<Place> places, Collection<Marker> markers) {
        if (places.isEmpty() || markers.isEmpty()) {
            throw new IllegalArgumentException("A search needs a place and a marker");
        }
        List<Marker> all = new ArrayList<>(markers);
        all.addAll(controls.values());
        FormTable forms = new FormTable(all);
        Report found = Report.CLEAN;
        for (Place place : places) {
            found = found.and(search(place, forms));
        }
        return withControls(found, places);
    }

    private Report search(Place place, FormTable forms) {
        try (Findings findings = new Findings(place, limits)) {
            ByteSearch search = new ByteSearch(forms, findings);
            try (InputStream bytes = place.source().open()) {
                byte[] step = new byte[STEP];
                TarNames names = new TarNames();
                for (int size = bytes.read(step); size >= 0; size = bytes.read(step)) {
                    for (int from = 0; from < size; ) {
                        int part = names.follow(step, from, size - from);
                        findings.readsFile(names.current());
                        search.accept(step, from, part);
                        from += part;
                    }
                }
            } catch (IOException e) {
                findings.fault(Reason.UNREADABLE);
            }
            search.end();
            return findings.report();
        }
    }

    /** A control marker counts only in its own kind of place. */
    private Report withControls(Report found, Collection<Place> places) {
        Set<Kind> kinds = EnumSet.noneOf(Kind.class);
        kinds.addAll(controls.keySet());
        places.forEach(place -> kinds.add(place.kind()));
        Set<Fault> missing = new HashSet<>();
        for (Kind kind : kinds) {
            Marker control = controls.get(kind);
            boolean seen =
                    control != null
                            && found.hits().stream()
                                    .anyMatch(hit ->
                                            hit.kind() == kind
                                                    && hit.marker().equals(control.name()));
            if (!seen) {
                missing.add(new Fault(kind, "all places", Reason.NO_CONTROL));
            }
        }
        Set<Report.Hit> hits = new HashSet<>(found.hits());
        hits.removeIf(hit ->
                controls.values().stream()
                        .anyMatch(control -> control.name().equals(hit.marker())));
        return new Report(hits, found.faults()).and(new Report(Set.of(), missing));
    }
}
