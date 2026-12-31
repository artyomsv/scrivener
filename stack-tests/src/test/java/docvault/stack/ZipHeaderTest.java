package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import docvault.stack.Report.Reason;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Which four bytes "PK" 3 4 are the start of a ZIP part. In locked files they come by chance, and
 * then the fields after them are not possible (docs/spec/10, section 8).
 */
@Tag("search")
@Covers({"NFR-03", "NFR-62"})
class ZipHeaderTest {

    private static final Marker MARKER = Marker.fresh("zip");

    private static final byte[] ZIP = Packed.zipOfOne(("TEST " + MARKER.text()).getBytes(UTF_8));

    /** The places of the fields in the header. */
    private static final int VERSION = 4;

    private static final int FLAGS = 6;

    private static final int METHOD = 8;

    private static final int HEADERS = 1 << 24;

    /** The start of the header that made a run red on 31.12.2026, in a locked file. */
    @Test
    void theHeaderOfTheRedRunIsNoFinding() {
        byte[] place = random(20_000);
        byte[] header = HexFormat.of().parseHex("504b030491994b87");
        System.arraycopy(header, 0, place, 9000, header.length);

        assertEquals(Set.of(), search(place).faults());
    }

    /**
     * Each one alone is enough. The file has a password, so with possible fields it is a finding.
     */
    @ParameterizedTest
    @CsvSource({"4, 64", "4, 145", "5, 20", "5, 153", "5, 255", "6, 129", "7, 1", "7, 4", "9, 1"})
    void aFieldThatIsNotPossibleMakesNoFinding(int at, int value) {
        byte[] locked = with(ZIP, FLAGS, 0x0001);
        assertEquals(Set.of(Reason.CLOSED), reasons(locked));
        locked[at] = (byte) value;

        assertEquals(Set.of(), reasons(locked));
    }

    /**
     * A password with: nothing else, a sum after the content (a streamed file), strong encryption,
     * a name in UTF-8, hidden fields, and the bits that PKWARE keeps for itself.
     */
    @ParameterizedTest
    @ValueSource(ints = {0x0001, 0x0009, 0x0041, 0x0801, 0x2041, 0x1001, 0x4001, 0x8001, 0x0007})
    void aPartWithAPasswordStaysAFinding(int flags) {
        assertEquals(Set.of(Reason.CLOSED), reasons(with(ZIP, FLAGS, flags)));
    }

    /** Old packings, then BZIP2, LZMA, Zstandard, XZ, AES, and numbers that nobody has yet. */
    @ParameterizedTest
    @ValueSource(ints = {1, 6, 9, 10, 12, 14, 18, 19, 93, 95, 98, 99, 77, 255})
    void aPartWithAnotherMethodStaysAFinding(int method) {
        assertEquals(Set.of(Reason.CLOSED), reasons(with(ZIP, METHOD, method)));
    }

    /** Version 0 and a system in the version come from old writers, 45 is ZIP64, 63 the newest. */
    @ParameterizedTest
    @ValueSource(ints = {0, 10, 20, 45, 51, 63, 0x0314, 0x0a14, 0x132d, 0x1e14})
    void eachPossibleVersionIsOpenedAndAPasswordInItIsSeen(int version) {
        byte[] zip = with(ZIP, VERSION, version);

        assertFound(zip);
        assertEquals(Set.of(Reason.CLOSED), reasons(with(zip, FLAGS, 0x0009)));
        assertEquals(Set.of(Reason.DAMAGED), reasons(Arrays.copyOf(zip, 45)), "a part that is cut");
    }

    /** The sizes stand in an own field behind the name, and the header has only the mark for it. */
    @Test
    void aPartWithSizesOfZip64IsOpened() {
        byte[] name = "TEST".getBytes(UTF_8);
        byte[] sizes = HexFormat.of().parseHex("01001000" + "00".repeat(16));
        byte[] header =
                HexFormat.of()
                        .parseHex(
                                "504b0304"
                                        + "2d00"
                                        + "0800"
                                        + "0800"
                                        + "00000000"
                                        + "00000000"
                                        + "ffffffffffffffff"
                                        + "0400"
                                        + "1400");
        byte[] deflate = Packed.zlib(("TEST " + MARKER.text()).getBytes(UTF_8));
        // Without the two bytes before and the sum behind, it is the content of a ZIP part.
        byte[] content = Arrays.copyOfRange(deflate, 2, deflate.length - 4);
        byte[] zip = Packed.join(header, name, sizes, content, new byte[100]);

        assertFound(zip);
        assertEquals(Set.of(Reason.CLOSED), reasons(with(zip, FLAGS, 0x0001)));
        assertEquals(Set.of(Reason.CLOSED), reasons(with(zip, METHOD, 93)));
    }

    /**
     * So no writer with odd fields can hide a marker: such a part is only no finding when it
     * breaks.
     */
    @Test
    void aPartWithFieldsThatAreNotPossibleIsUnpackedToo() {
        assertAll(
                () -> assertFound(with(ZIP, FLAGS, 0x0108)),
                () -> assertFound(with(ZIP, VERSION, 0xffff)),
                () -> assertFound(with(ZIP, METHOD, 0x0108)),
                () -> assertFound(with(ZIP, METHOD, 0x1234)));
    }

    /** The end of a stream inside of the header: the fields that are there count. */
    @Test
    void aHeaderThatIsCutIsAFindingWhenItsFieldsArePossible() {
        for (int length = 4; length < 30; length++) {
            byte[] cut = Arrays.copyOf(ZIP, length);
            assertEquals(Set.of(Reason.DAMAGED), reasons(cut), length + " bytes");
        }
        byte[] chance = with(ZIP, VERSION, 0x9991);
        assertEquals(Set.of(), reasons(Arrays.copyOf(chance, 20)));
    }

    /**
     * Of the headers with four right bytes and chance bytes after them, 1 of 199,729 has possible
     * fields. So of these 16.8 million it is about 84.
     */
    @Test
    void chanceBytesSeldomLookLikeAHeader() {
        Random random = seeded();
        byte[] header = Arrays.copyOf(ZIP, 30);
        byte[] fields = new byte[6];
        int certain = 0;
        for (int count = 0; count < HEADERS; count++) {
            random.nextBytes(fields);
            System.arraycopy(fields, 0, header, VERSION, fields.length);
            certain += Packing.ZIP.isCertain(header) ? 1 : 0;
        }

        assertTrue(certain > 40 && certain < 140, certain + " of " + HEADERS);
    }

    /** Changes the first header. The number stands with its low byte first. */
    private static byte[] with(byte[] zip, int at, int number) {
        byte[] changed = zip.clone();
        changed[at] = (byte) number;
        changed[at + 1] = (byte) (number >> 8);
        return changed;
    }

    private static byte[] random(int length) {
        byte[] bytes = new byte[length];
        seeded().nextBytes(bytes);
        return bytes;
    }

    private static Random seeded() {
        // nosemgrep: java.lang.security.audit.crypto.weak-random.weak-random only filler of a test
        return new Random(7);
    }

    private static void assertFound(byte[] zip) {
        Report report = search(zip);
        assertEquals(Set.of(), report.faults());
        assertEquals(
                Set.of("zip"), report.hits().stream().map(Hit::marker).collect(Collectors.toSet()));
    }

    private static Set<Reason> reasons(byte[] place) {
        return search(place).faults().stream().map(Fault::reason).collect(Collectors.toSet());
    }

    /** Without the fault of the missing control marker. */
    private static Report search(byte[] bytes) {
        Place place = new Place(Kind.LOG, "TEST", () -> new ByteArrayInputStream(bytes));
        Report report = new MarkerSearch(Map.of()).search(List.of(place), List.of(MARKER));
        return new Report(
                report.hits(),
                report.faults().stream()
                        .filter(fault -> fault.reason() != Reason.NO_CONTROL)
                        .collect(Collectors.toSet()));
    }
}
