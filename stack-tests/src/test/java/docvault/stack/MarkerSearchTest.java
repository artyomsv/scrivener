package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.stack.Place.Kind;
import docvault.stack.Place.Source;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import docvault.stack.Report.Reason;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * T-CAN-04: a search without its control marker is red, and a place that nobody can read is a
 * fault. StackSearchTest has the same with real containers.
 */
@Tag("search")
@Covers({"NFR-03", "NFR-62"})
class MarkerSearchTest {

    private static final Marker MARKER = Marker.fresh("leak");

    private static final Map<Kind, Marker> CONTROLS =
            Map.of(Kind.LOG, Marker.fresh("log"), Kind.VOLUME, Marker.fresh("volume"));

    private static final Place LOG_CONTROL = control(Kind.LOG, Kind.LOG);

    private static final Place VOLUME_CONTROL = control(Kind.VOLUME, Kind.VOLUME);

    private static final Place EMPTY_LOG = place(Kind.LOG, "TEST-log", "");

    @Test
    void nothingFoundCountsWhenEachControlMarkerIsFound() {
        assertEquals(Report.CLEAN, search(CONTROLS, LOG_CONTROL, VOLUME_CONTROL, EMPTY_LOG));
    }

    @Test
    void aSearchWithoutItsControlMarkerIsRed() {
        // Nobody planted the marker.
        assertEquals(missing(Kind.LOG), search(CONTROLS, VOLUME_CONTROL, EMPTY_LOG));
        // No place of this kind was searched.
        assertEquals(missing(Kind.LOG), search(CONTROLS, VOLUME_CONTROL));
        // The marker stands in a place of another kind.
        assertEquals(
                missing(Kind.LOG),
                search(CONTROLS, VOLUME_CONTROL, control(Kind.VOLUME, Kind.LOG), EMPTY_LOG));
        // A new kind of place has no control marker yet.
        assertEquals(
                missing(Kind.LAYER),
                search(
                        CONTROLS,
                        LOG_CONTROL,
                        VOLUME_CONTROL,
                        place(Kind.LAYER, "TEST-layer", "TEST")));
    }

    @Test
    void aLeakIsFoundAndTheReportDoesNotShowTheText() {
        Place leak = place(Kind.LOG, "TEST-log", "TEST " + MARKER.text());

        Report report = search(CONTROLS, LOG_CONTROL, VOLUME_CONTROL, leak);

        assertEquals(
                new Report(
                        Set.of(
                                new Hit(
                                        Kind.LOG,
                                        "TEST-log",
                                        "leak",
                                        "UTF-8, plain, as written, NFC")),
                        Set.of()),
                report);
        assertFalse(report.toString().contains(MARKER.text()), "the report shows the marker");
    }

    @Test
    void aPlaceThatNobodyCanReadIsAFault() {
        Place closed = new Place(Kind.LOG, "TEST-closed", MarkerSearchTest::missing);
        Place broken =
                new Place(
                        Kind.VOLUME,
                        "TEST-broken",
                        () ->
                                new SequenceInputStream(
                                        new ByteArrayInputStream(new byte[] {1, 2, 3}), closed()));

        assertEquals(
                new Report(
                        Set.of(),
                        Set.of(
                                new Fault(Kind.LOG, "TEST-closed", Reason.UNREADABLE),
                                new Fault(Kind.VOLUME, "TEST-broken", Reason.UNREADABLE))),
                search(CONTROLS, LOG_CONTROL, VOLUME_CONTROL, closed, broken));
    }

    @Test
    void aSearchForNothingOrNowhereIsRefused() {
        MarkerSearch search = new MarkerSearch(CONTROLS);
        List<Marker> markers = List.of(MARKER);
        List<Place> places = List.of(LOG_CONTROL);

        assertThrows(IllegalArgumentException.class, () -> search.search(List.of(), markers));
        assertThrows(IllegalArgumentException.class, () -> search.search(places, List.of()));
    }

    private static InputStream missing() throws IOException {
        throw new IOException("TEST");
    }

    /** Each read of it throws. */
    private static InputStream closed() throws IOException {
        InputStream closed = InputStream.nullInputStream();
        closed.close();
        return closed;
    }

    private static Report search(Map<Kind, Marker> controls, Place... places) {
        return new MarkerSearch(controls).search(List.of(places), List.of(MARKER));
    }

    private static Report missing(Kind kind) {
        return new Report(Set.of(), Set.of(new Fault(kind, "all places", Reason.NO_CONTROL)));
    }

    private static Place control(Kind kind, Kind marker) {
        return place(kind, "TEST-control", CONTROLS.get(marker).text());
    }

    private static Place place(Kind kind, String name, String text) {
        Source source = () -> new ByteArrayInputStream(text.getBytes(UTF_8));
        return new Place(kind, name, source);
    }
}
