package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.stack.Findings.Limits;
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
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** ZIP, gzip and deflate parts, also inside each other, and the parts that nobody can open. */
@Tag("search")
@Covers({"NFR-03", "NFR-62"})
class PackedPartTest {

    private static final Marker MARKER = Marker.fresh("packed");

    private static final byte[] TEXT = ("TEST " + MARKER.text()).getBytes(UTF_8);

    private static final int DEEPEST = Limits.USUAL.depth();

    @Test
    void theContentOfPackedPartsIsFound() {
        assertAll(
                () -> assertFound(Packed.gzip(TEXT)),
                () -> assertFound(Packed.zlib(TEXT)),
                () -> assertFound(Packed.zip(TEXT)),
                () -> assertFound(Packed.stored(TEXT)),
                () -> assertFound(Packed.gzip(Packed.zip(Packed.zlib(TEXT)))),
                () -> assertFound(Packed.zip(Packed.gzip(Packed.stored(TEXT)))),
                // Two parts, one after the other
                () -> assertFound(Packed.join(Packed.gzip(new byte[9]), Packed.gzip(TEXT))),
                // Larger than all parts in which the search reads
                () -> assertFound(Packed.gzip(Packed.join(new byte[100_000], TEXT))));
    }

    private static void assertFound(byte[] packed) {
        byte[] random = random(20_000, 1);
        for (byte[] before : List.of(new byte[0], new byte[8190], random)) {
            Report report = search(Packed.join(before, packed, new byte[600]));

            assertEquals(Set.of(), report.faults());
            assertEquals(
                    Set.of("packed"),
                    report.hits().stream().map(Hit::marker).collect(Collectors.toSet()));
        }
    }

    @Test
    void aGzipHeaderWithAllFieldsIsRead() {
        byte[] plain = Packed.gzip(TEXT);
        byte[] fields =
                "\u0003\u0000abcTEST-name\u0000TEST-comment\u0000\u0001\u0002".getBytes(UTF_8);
        byte[] header = Arrays.copyOf(plain, 10);
        header[3] = 4 | 8 | 16 | 2;

        assertFound(Packed.join(header, fields, Arrays.copyOfRange(plain, 10, plain.length)));
    }

    @Test
    void theDepthHasALimit() {
        for (UnaryOperator<byte[]> packing :
                List.<UnaryOperator<byte[]>>of(Packed::gzip, Packed::zlib, Packed::zip)) {
            byte[] packed = TEXT;
            for (int depth = 0; depth < DEEPEST; depth++) {
                packed = packing.apply(packed);
            }
            assertFound(packed);
            assertFault(Reason.TOO_DEEP, packing.apply(packed));
        }
    }

    @Test
    void theSizeHasALimit() {
        byte[] large = Packed.gzip(Packed.join(new byte[200_000], TEXT));

        assertEquals(Set.of(), reasons(search(large, new Limits(DEEPEST, 300_000))));
        assertEquals(
                Set.of(Reason.TOO_LARGE), reasons(search(large, new Limits(DEEPEST, 100_000))));
        // Many small parts count together.
        byte[] many = Packed.join(large, large);
        assertEquals(Set.of(Reason.TOO_LARGE), reasons(search(many, new Limits(DEEPEST, 300_000))));
    }

    @Test
    void aPartThatNobodyCanOpenIsAFault() {
        byte[] gzip = Packed.gzip(TEXT);
        byte[] zip = Packed.zip(TEXT);

        assertAll(
                () -> assertFault(Reason.DAMAGED, Arrays.copyOf(gzip, gzip.length - 12)),
                () -> assertFault(Reason.DAMAGED, Arrays.copyOf(gzip, 10)),
                () -> assertFault(Reason.DAMAGED, changed(gzip, 10, 7)),
                () -> assertFault(Reason.DAMAGED, Arrays.copyOf(zip, 20)),
                () -> assertFault(Reason.DAMAGED, Arrays.copyOf(zip, 45)),
                () -> assertFault(Reason.DAMAGED, Packed.gzip(Arrays.copyOf(zip, 45))),
                // The bit for a password, and the number of another packing
                () -> assertFault(Reason.CLOSED, changed(zip, 6, zip[6] | 1)),
                () -> assertFault(Reason.CLOSED, changed(zip, 8, 12)));
    }

    /** Two bytes are no proof of a packed part, so this is no fault. What it gave is searched. */
    @Test
    void theStartOfADamagedDeflatePartIsSearched() {
        byte[] packed = Packed.zlib(TEXT);

        assertFound(Packed.damagedZlib(TEXT));
        assertFound(Arrays.copyOf(packed, packed.length - 4));
    }

    /** Deflate stores such bytes in blocks as they are, so the inner header is seen twice. */
    @Test
    void aPartInsideOfStoredBlocksIsNotDamaged() {
        byte[] random = random(200_000, 3);
        byte[] inner = Packed.gzip(Packed.join(random, TEXT));

        assertFound(Packed.gzip(inner));
        assertFound(Packed.zip(inner));
        assertFault(Reason.DAMAGED, Packed.gzip(Arrays.copyOf(inner, inner.length - 9)));
    }

    @Test
    void randomBytesAreNoPackedPart() {
        byte[] random = random(1 << 23, 2);

        assertEquals(Report.CLEAN, search(random));
    }

    /** The same bytes in each run. */
    private static byte[] random(int length, int seed) {
        byte[] bytes = new byte[length];
        // nosemgrep: java.lang.security.audit.crypto.weak-random.weak-random only filler of a test
        new Random(seed).nextBytes(bytes);
        return bytes;
    }

    private static byte[] changed(byte[] bytes, int at, int value) {
        byte[] changed = bytes.clone();
        changed[at] = (byte) value;
        return changed;
    }

    private static void assertFault(Reason reason, byte[] place) {
        assertEquals(Set.of(reason), reasons(search(place)));
    }

    private static Set<Reason> reasons(Report report) {
        return report.faults().stream().map(Fault::reason).collect(Collectors.toSet());
    }

    private static Report search(byte[] place) {
        return search(place, Limits.USUAL);
    }

    /** Without the fault of the missing control marker. MarkerSearchTest has it. */
    private static Report search(byte[] bytes, Limits limits) {
        Place place = new Place(Kind.LOG, "TEST", () -> new ByteArrayInputStream(bytes));
        Report report = new MarkerSearch(Map.of(), limits).search(List.of(place), List.of(MARKER));
        Set<Fault> faults =
                report.faults().stream()
                        .filter(fault -> fault.reason() != Reason.NO_CONTROL)
                        .collect(Collectors.toSet());
        return new Report(report.hits(), faults);
    }
}
