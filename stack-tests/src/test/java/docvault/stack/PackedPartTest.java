package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.Findings.Limits;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import docvault.stack.Report.Reason;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** ZIP, gzip and deflate parts, also inside each other, and the parts that nobody can open. */
@Tag("search")
@Covers({"NFR-03", "NFR-62"})
class PackedPartTest {

    private static final Marker MARKER = Marker.fresh("packed");

    private static final byte[] TEXT = ("TEST " + MARKER.text()).getBytes(UTF_8);

    private static final String PROSE =
            "TEST: a text of some length, so its packed form has a table of its own. It has"
                    + " words, numbers like 0.01 and 1970-01-01, and more than one sentence. Each"
                    + " letter comes again and again, but not in the same order. That is enough.";

    private static final int PAGE = 8192;

    private static final int ROUNDS = 5_000;

    /** Only the first three bytes are not zero. Java wrote such a header until version 15. */
    private static final byte[] ZERO_HEADER = {0x1f, (byte) 0x8b, 8, 0, 0, 0, 0, 0, 0, 0};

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

    /** The end of a number and then zeros are a whole header, and what follows is not packed. */
    @Test
    void aHeaderByChanceIsNoFault() {
        for (int next = 0; next < 256; next++) {
            byte[] page = new byte[PAGE];
            System.arraycopy(ZERO_HEADER, 0, page, 100, ZERO_HEADER.length);
            page[100 + ZERO_HEADER.length] = (byte) next;

            assertEquals(Report.CLEAN, search(page), "the next byte is " + next);
        }
    }

    /**
     * Rows with many random numbers can look packed. Then the search is red without a reason, which
     * is safe. Each of these pages has the header, so the real number is much smaller.
     */
    @Test
    void aHeaderByChanceInRowsOfNumbersIsSeldomAFault() {
        Random random = seeded(4);
        int faults = 0;
        for (int round = 0; round < ROUNDS; round++) {
            byte[] page = databasePage(random);
            int at = random.nextInt(PAGE);
            System.arraycopy(ZERO_HEADER, 0, page, at, ZERO_HEADER.length);
            faults += search(page).faults().size();
        }

        assertTrue(faults * 100 < ROUNDS, faults + " of " + ROUNDS);
    }

    /** Numbers with zeros, times and texts, as a database writes them. */
    private static byte[] databasePage(Random random) {
        ByteBuffer page = ByteBuffer.allocate(PAGE + 300).order(ByteOrder.LITTLE_ENDIAN);
        while (page.remaining() > 60) {
            switch (random.nextInt(4)) {
                case 0 -> page.putInt(random.nextInt()).putInt(0);
                case 1 -> page.putShort((short) random.nextInt(PAGE)).putShort((short) 0x9800);
                case 2 -> page.putLong(random.nextLong(1L << 50)).putLong(random.nextInt(99));
                default -> page.put("TEST-column of a row in the catalog".getBytes(UTF_8));
            }
        }
        return page.array();
    }

    @Test
    void aRealPartThatBreaksAtItsStartIsAFault() {
        assertEquals(0, missedOfTenThousand(PROSE, true));
        assertEquals(0, missedOfTenThousand(PROSE, false));
    }

    /** The packed form has about 45 bytes, so a part of the 64 bytes is not of it. */
    @Test
    void aShortPartThatBreaksAtItsStartIsSeldomMissed() {
        int beforeZeros = missedOfTenThousand("TEST CANARY-packed-", true);
        int beforeRows = missedOfTenThousand("TEST CANARY-packed-", false);

        assertTrue(beforeZeros < 100, beforeZeros + " of 10000 before zeros");
        assertTrue(beforeRows < 400, beforeRows + " of 10000 before rows");
    }

    /** The known gap (docs/spec/10, section 8): so few bytes before zeros can be numbers too. */
    @Test
    void aVeryShortPartBeforeZerosIsNoFault() {
        assertEquals(10_000, missedOfTenThousand("TEST ", true));
    }

    /**
     * Packs this text with 16 fixed random signs after it, 200 times. In each part it changes one
     * of the first bytes, and each time that this stops the unpacking, the search must see it.
     */
    private static int missedOfTenThousand(String text, boolean isBeforeZeros) {
        Random random = seeded(6);
        int broken = 0;
        int missed = 0;
        for (int round = 0; round < 200; round++) {
            String sign = HexFormat.of().toHexDigits(random.nextLong());
            byte[] real = Packed.gzip((text + sign).getBytes(UTF_8));
            byte[] after = isBeforeZeros ? new byte[PAGE] : databasePage(random);
            for (int at = 10; at < Math.min(50, real.length - 8); at++) {
                byte[] changed = Packed.join(changed(real, at, random.nextInt(256)), after);
                if (breaks(changed)) {
                    broken++;
                    missed += reasons(search(changed)).equals(Set.of(Reason.DAMAGED)) ? 0 : 1;
                }
            }
        }
        assertTrue(broken > 500, broken + " parts were broken");
        return missed * 10_000 / broken;
    }

    /** What the unpacker of Java says about the data after a gzip header of 10 bytes. */
    private static boolean breaks(byte[] gzip) {
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(gzip, 10, gzip.length - 10);
            byte[] content = new byte[PAGE];
            while (inflater.inflate(content) > 0) {
                // It goes on until the end or a fault.
            }
            return false;
        } catch (DataFormatException e) {
            return true;
        } finally {
            inflater.end();
        }
    }

    /** Someone who sees this can look at the right place, and no name is in the text. */
    @Test
    void theFaultNamesThePlaceAndTheHeader() {
        byte[] gzip = Packed.gzip(TEXT);
        byte[] cut = Arrays.copyOf(gzip, gzip.length - 12);
        String header = HexFormat.of().formatHex(gzip, 0, 10);

        assertEquals(
                Set.of("GZIP at 20000, header " + header),
                search(Packed.join(new byte[20_000], cut)).faults().stream()
                        .map(Fault::where)
                        .collect(Collectors.toSet()));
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
        seeded(seed).nextBytes(bytes);
        return bytes;
    }

    private static Random seeded(int seed) {
        // nosemgrep: java.lang.security.audit.crypto.weak-random.weak-random only filler of a test
        return new Random(seed);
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
