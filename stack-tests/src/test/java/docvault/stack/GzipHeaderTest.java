package docvault.stack;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import docvault.stack.Report.Reason;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Which bytes after 1f 8b 08 are the header of a gzip part (RFC 1952). A part that breaks is a
 * finding only behind such a header, and each header that the format permits must stay one.
 */
@Tag("search")
@Covers({"NFR-03", "NFR-62"})
class GzipHeaderTest {

    private static final Marker MARKER = Marker.fresh("gzip");

    private static final byte[] GZIP = Packed.gzip(("TEST " + MARKER.text()).getBytes(UTF_8));

    private static final int FLAGS = 3;

    private static final int LEVEL = 8;

    private static final int SYSTEM = 9;

    private static final int HEADERS = 1 << 24;

    /** Two fields of a program: one with three bytes and one with none. */
    private static final byte[] FIELDS = {11, 0, 'T', 'E', 3, 0, 1, 2, 3, 'S', 'T', 0, 0};

    private static final byte[] NAME = "TEST-Übersicht 1.txt\0".getBytes(ISO_8859_1);

    private static final byte[] LONG_NAME = "TEST-ÄÖ-Ł-猫.txt\0".getBytes(UTF_8);

    private static final byte[] COMMENT = "TEST-line 1\nTEST-line 2\0".getBytes(ISO_8859_1);

    /** The mark for a text, each level and each system. The time is any number. */
    @ParameterizedTest
    @CsvSource({
        "0, 0, 0",
        "1, 0, 3",
        "0, 2, 3",
        "0, 4, 10",
        "0, 0, 11",
        "0, 2, 13",
        "0, 0, 255",
        "1, 4, 7"
    })
    void eachPossibleHeaderIsOpenedAndADamageBehindItIsSeen(int flags, int level, int system) {
        byte[] header = header(flags);
        header[LEVEL] = (byte) level;
        header[SYSTEM] = (byte) system;
        Arrays.fill(header, 4, 8, (byte) 0x99);

        assertAPart(header);
    }

    @Test
    void eachFieldOfTheFormatIsRead() {
        assertAPart(Packed.join(header(GzipHeader.NAME), NAME));
        assertAPart(Packed.join(header(GzipHeader.NAME), LONG_NAME));
        assertAPart(Packed.join(header(GzipHeader.NAME), new byte[1]));
        assertAPart(Packed.join(header(GzipHeader.COMMENT), COMMENT));
        assertAPart(Packed.join(header(GzipHeader.FIELDS), FIELDS));
        assertAPart(Packed.join(header(GzipHeader.FIELDS), new byte[2]));
        assertAPart(withSum(header(GzipHeader.SUM)));
        assertAPart(withAll());
    }

    private static byte[] withAll() {
        int flags = 1 | GzipHeader.SUM | GzipHeader.FIELDS | GzipHeader.NAME | GzipHeader.COMMENT;
        return withSum(Packed.join(header(flags), FIELDS, NAME, COMMENT));
    }

    /**
     * What the format forbids: its reserved flags, and a level or a system that it does not name.
     */
    @ParameterizedTest
    @CsvSource({"3, 32", "3, 64", "3, 128", "8, 1", "8, 6", "8, 8", "8, 255", "9, 14", "9, 254"})
    void aValueThatIsNotPossibleMakesNoFinding(int at, int value) {
        byte[] header = header(0);
        header[at] = (byte) value;

        assertNoFinding(header);
    }

    @Test
    void aFieldThatIsNotPossibleMakesNoFinding() {
        byte[] fields = FIELDS.clone();
        fields[4]++;
        byte[] sum = withAll();
        sum[sum.length - 1]++;

        assertNoFinding(Packed.join(header(GzipHeader.FIELDS), fields));
        assertNoFinding(Packed.join(header(GzipHeader.FIELDS), new byte[] {3, 0, 'T', 'E', 0}));
        assertNoFinding(Packed.join(header(GzipHeader.NAME), COMMENT));
        assertNoFinding(Packed.join(header(GzipHeader.COMMENT), new byte[] {'T', 127, 0}));
        assertNoFinding(sum);
    }

    /** The end of a stream inside of the header. Its start is right, so somebody must look. */
    @ParameterizedTest
    @ValueSource(ints = {10, 11, 12, 13, 15, 20, 22, 24, 30, 43, 44, 50, 67, 68})
    void aHeaderThatIsCutIsAFinding(int length) {
        byte[] all = withAll();
        assertEquals(70, all.length);

        assertEquals(Set.of(Reason.DAMAGED), reasons(Arrays.copyOf(all, length)));
    }

    /**
     * Of the headers with three right bytes and chance bytes after them, 1 of 175,438 is possible.
     * So of these 16.8 million it is about 96.
     */
    @Test
    void chanceBytesSeldomLookLikeAHeader() {
        Random random = seeded();
        byte[] fixed = Arrays.copyOf(GZIP, GzipHeader.FIXED);
        byte[] chance = new byte[GzipHeader.FIXED - FLAGS];
        byte[] more = new byte[1 << 17];
        int possible = 0;
        for (int count = 0; count < HEADERS; count++) {
            random.nextBytes(chance);
            System.arraycopy(chance, 0, fixed, FLAGS, chance.length);
            if (GzipHeader.isPossible(fixed)) {
                random.nextBytes(more);
                possible += GzipHeader.isPossible(Packed.join(fixed, more)) ? 1 : 0;
            }
        }

        assertTrue(possible > 50 && possible < 150, possible + " of " + HEADERS);
    }

    String fault() {
        return "";
    }

    @org.junit.jupiter.api.BeforeEach
    void plant() {
        GzipHeader.fault = fault();
    }

    @org.junit.jupiter.api.AfterEach
    void remove() {
        GzipHeader.fault = "";
    }

    private static byte[] header(int flags) {
        byte[] header = Arrays.copyOf(GZIP, GzipHeader.FIXED);
        header[FLAGS] = (byte) flags;
        return header;
    }

    private static byte[] withSum(byte[] header) {
        CRC32 sum = new CRC32();
        sum.update(header);
        byte[] low = {(byte) sum.getValue(), (byte) (sum.getValue() >> 8)};
        return Packed.join(header, low);
    }

    private static byte[] content() {
        return Arrays.copyOfRange(GZIP, GzipHeader.FIXED, GZIP.length);
    }

    /** The marker is found, and the same part with a cut or a wrong first byte is a finding. */
    private static void assertAPart(byte[] header) {
        assertFound(header);
        byte[] content = content();
        assertEquals(
                Set.of(Reason.DAMAGED),
                reasons(Packed.join(header, Arrays.copyOf(content, content.length - 12))));
        content[0] = 7;
        assertEquals(Set.of(Reason.DAMAGED), reasons(Packed.join(header, content)));
    }

    /** It is still unpacked, so no writer with odd values can hide a marker. */
    private static void assertNoFinding(byte[] header) {
        assertFound(header);
        byte[] content = content();
        content[0] = 7;
        assertEquals(Set.of(), reasons(Packed.join(header, content)));
    }

    private static void assertFound(byte[] header) {
        Report report = search(Packed.join(header, content()));
        assertEquals(Set.of(), report.faults());
        assertEquals(
                Set.of("gzip"),
                report.hits().stream().map(Hit::marker).collect(Collectors.toSet()));
    }

    private static Random seeded() {
        // nosemgrep: java.lang.security.audit.crypto.weak-random.weak-random only filler of a test
        return new Random(8);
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
