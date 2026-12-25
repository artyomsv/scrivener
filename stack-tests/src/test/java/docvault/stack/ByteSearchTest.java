package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_16BE;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.stack.Findings.Limits;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Hit;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("search")
@Covers({"NFR-03", "NFR-62"})
class ByteSearchTest {

    private static final String TEXT = "CANARY-Pr\u00fcfung-0a1b2c3d4e5f6071";

    private static final Marker MARKER = new Marker("test", TEXT);

    private static final int BORDER = 8192;

    @Test
    void eachFormOfAPlantedMarkerIsFound() {
        String composed = Normalizer.normalize(TEXT, Normalizer.Form.NFC);
        String decomposed = Normalizer.normalize(TEXT, Normalizer.Form.NFD);
        byte[] utf8 = composed.getBytes(UTF_8);
        String small = composed.toLowerCase(Locale.ROOT);
        String large = composed.toUpperCase(Locale.ROOT);

        assertAll(
                () -> assertForm("UTF-8, plain, as written, NFC", utf8),
                () -> assertForm("UTF-8, plain, as written, NFD", decomposed.getBytes(UTF_8)),
                () -> assertForm("UTF-8, plain, lower case, NFC", small.getBytes(UTF_8)),
                () -> assertForm("UTF-8, plain, upper case, NFC", large.getBytes(UTF_8)),
                () -> assertForm("UTF-16LE, plain, as written, NFC", composed.getBytes(UTF_16LE)),
                () -> assertForm("UTF-16BE, plain, as written, NFC", composed.getBytes(UTF_16BE)),
                () -> assertForm("UTF-8, hex, as written, NFC", hex(HexFormat.of(), utf8)),
                () ->
                        assertForm(
                                "UTF-8, HEX, as written, NFC",
                                hex(HexFormat.of().withUpperCase(), utf8)),
                () -> assertForm("UTF-8, Base64 0, as written, NFC", base64("", utf8)),
                () -> assertForm("UTF-8, Base64 1, as written, NFC", base64("x", utf8)),
                () -> assertForm("UTF-8, Base64 2, as written, NFC", base64("xy", utf8)),
                () ->
                        assertForm(
                                "UTF-16LE, Base64 1, lower case, NFC",
                                base64("x", small.getBytes(UTF_16LE))));
    }

    private static byte[] hex(HexFormat format, byte[] bytes) {
        return format.formatHex(bytes).getBytes(UTF_8);
    }

    private static byte[] base64(String before, byte[] bytes) {
        return Base64.getEncoder().encode(Packed.join(before.getBytes(UTF_8), bytes));
    }

    private static void assertForm(String name, byte[] planted) {
        byte[] place = Packed.join(filler(100), planted, filler(100));

        assertEquals(Set.of(name), forms(search(place)), name);
        byte[] changed = planted.clone();
        changed[changed.length / 2] ^= 1;
        assertEquals(
                Set.of(),
                forms(search(Packed.join(filler(100), changed, filler(100)))),
                name + " with one changed bit");
    }

    @Test
    void aMarkerOnTheBorderOfTwoPartsIsFound() {
        byte[] marker = TEXT.getBytes(UTF_8);
        for (int start = BORDER - marker.length - 1; start <= BORDER + 1; start++) {
            assertEquals(
                    Set.of("UTF-8, plain, as written, NFC"),
                    forms(search(Packed.join(filler(start), marker, filler(10)))),
                    "at byte " + start);
        }
    }

    @Test
    void theSizeOfTheReadPartsChangesNothing() {
        byte[] place =
                Packed.join(
                        filler(50),
                        TEXT.getBytes(UTF_8),
                        Packed.gzip(Packed.zlib(TEXT.getBytes(UTF_16LE))),
                        filler(50));
        Set<String> expected =
                Set.of("UTF-8, plain, as written, NFC", "UTF-16LE, plain, as written, NFC");

        for (int size = 1; size <= place.length; size++) {
            assertEquals(expected, forms(searchInSteps(place, size)), size + " bytes at once");
        }
    }

    /** The memory of the test has less than these 700 MB. */
    @Test
    void aLargePlaceNeedsLittleMemory() {
        byte[] marker = TEXT.getBytes(UTF_8);
        byte[] step = filler(1 << 20);

        Report report =
                search(
                        search -> {
                            for (int count = 0; count < 700; count++) {
                                search.accept(step, 0, step.length);
                            }
                            search.accept(marker, 0, marker.length);
                        },
                        MARKER);

        assertEquals(Set.of("UTF-8, plain, as written, NFC"), forms(report));
    }

    @Test
    void eachMarkerHasItsOwnHits() {
        Marker other = Marker.fresh("other");
        Marker missing = Marker.fresh("missing");
        byte[] place = (TEXT + " " + other.text()).getBytes(UTF_8);

        Report report =
                search(search -> search.accept(place, 0, place.length), MARKER, other, missing);

        assertEquals(
                Set.of("test", "other"),
                report.hits().stream().map(Hit::marker).collect(Collectors.toSet()));
    }

    interface Bytes {
        void giveTo(ByteSearch search);
    }

    static Report search(byte[] place) {
        return searchInSteps(place, place.length);
    }

    private static Report searchInSteps(byte[] place, int size) {
        return search(
                search -> {
                    for (int from = 0; from < place.length; from += size) {
                        search.accept(place, from, Math.min(size, place.length - from));
                    }
                },
                MARKER);
    }

    private static Report search(Bytes bytes, Marker... markers) {
        Place place = new Place(Kind.LOG, "TEST", InputStream::nullInputStream);
        try (Findings findings = new Findings(place, Limits.USUAL)) {
            ByteSearch search = new ByteSearch(new FormTable(List.of(markers)), findings);
            bytes.giveTo(search);
            search.end();
            return findings.report();
        }
    }

    static Set<String> forms(Report report) {
        assertEquals(Set.of(), report.faults());
        return report.hits().stream().map(Hit::form).collect(Collectors.toSet());
    }

    private static byte[] filler(int length) {
        byte[] bytes = new byte[length];
        Arrays.fill(bytes, (byte) '.');
        return bytes;
    }
}
