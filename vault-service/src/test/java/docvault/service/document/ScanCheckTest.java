package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;
import docvault.service.document.UploadContentV1.ReadingState;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** A result of a SCAN that cannot be true (05, section 5). */
@Covers("NFR-24")
class ScanCheckTest {

    private static final int MAX_PAGES = 4;
    private static final int MAX_PIXELS = 100;
    private static final ScanCheck CHECK = new ScanCheck(MAX_PAGES, MAX_PIXELS, Duration.ofDays(7));
    private static final Instant START = Instant.parse("1970-01-31T00:00:00Z");
    private static final String MADE = "1970-01-30T00:00:00Z";

    @ParameterizedTest
    @CsvSource({"0, false", "1, true", "4, true", "5, false"})
    void aFileHasOnePageToTheLimit(int count, boolean possible) {
        assertPossible(possible, MediaType.PDF, count, pages(count));
    }

    /** A number that no list can have. It is refused before anybody counts up to it. */
    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, -1, Integer.MAX_VALUE})
    void aNumberOfPagesThatNoFileHasIsRefused(int count) {
        assertPossible(false, MediaType.PDF, count, pages(1));
    }

    /** The parser gives a missing value as null, and a decimal number is never NaN. */
    @Test
    void aPageWithoutASizeCannotExist() {
        assertThrows(NullPointerException.class, () -> new Page(1, false, null, BigDecimal.ONE));
        assertThrows(NullPointerException.class, () -> new Page(1, false, BigDecimal.ONE, null));
    }

    @Test
    void theListHasEachPageInOrder() {
        assertPossible(false, MediaType.PDF, 3, pages(2));
        assertPossible(false, MediaType.PDF, 2, pages(3));
        assertPossible(false, MediaType.PDF, 2, List.of(page(1), page(1)));
        assertPossible(false, MediaType.PDF, 2, List.of(page(2), page(1)));
        assertPossible(false, MediaType.PDF, 2, List.of(page(2), page(3)));
    }

    @ParameterizedTest
    @EnumSource(MediaType.class)
    void theTypeIsThatOfTheUpload(MediaType type) {
        for (MediaType other : MediaType.values()) {
            ScanReport report = new ScanReport(type, 1, List.of(picture("1", "1")), false, MADE);
            boolean possible = CHECK.isPossible(upload(other, Optional.empty()), report, START);
            assertTrue(possible == (type == other), type + " for " + other);
        }
    }

    @ParameterizedTest
    @CsvSource({"2, false", "3, true", "4, false"})
    void theNumberOfPagesIsThatOfTheLastReading(int count, boolean possible) {
        ScanReport report = new ScanReport(MediaType.PDF, count, pages(count), false, MADE);

        assertTrue(
                possible == CHECK.isPossible(upload(MediaType.PDF, Optional.of(3)), report, START));
    }

    @ParameterizedTest
    @EnumSource(
            value = MediaType.class,
            names = {"JPEG", "PNG"})
    void aPictureHasOnePage(MediaType type) {
        Page second = new Page(2, false, BigDecimal.ONE, BigDecimal.ONE);

        assertPossible(true, type, 1, List.of(picture("1", "1")));
        assertPossible(false, type, 2, List.of(picture("1", "1"), second));
    }

    @ParameterizedTest
    @EnumSource(
            value = MediaType.class,
            names = {"JPEG", "PNG"})
    void aPictureHasNoTextLayer(MediaType type) {
        assertPossible(false, type, 1, pages(1));
    }

    @ParameterizedTest
    @EnumSource(
            value = MediaType.class,
            names = {"JPEG", "PNG"})
    void aPictureHasNoStatement(MediaType type) {
        ScanReport report = new ScanReport(type, 1, List.of(picture("1", "1")), true, MADE);

        assertFalse(CHECK.isPossible(upload(type, Optional.empty()), report, START));
    }

    @ParameterizedTest
    @CsvSource({
        "10, 10, true",
        "100, 1, true",
        "1E+2, 1.0, true",
        "101, 1, false",
        "1, 101, false",
        "0.5, 1, false",
        "1, 0.5, false",
        "0, 1, false",
        "1, 0, false",
        "-1, -1, false",
        "1E-1000000000, 1, false",
        "1, 1E+1000000000, false",
        "1E+2147483647, 1E+2147483647, false",
    })
    void aPictureHasWholePixelsToTheLimit(String width, String height, boolean possible) {
        assertPossible(possible, MediaType.PNG, 1, List.of(picture(width, height)));
    }

    /** 14173.238 is what docproc still permits. It also permits 1.0000000133514319E-10. */
    @ParameterizedTest
    @CsvSource({
        "595.2760009765625, true",
        "0.00012345678901234567, true",
        "14173.238, true",
        "14173.25, false",
        "0, false",
        "-1, false",
        "1E-1000000000, false",
        "1E+1000000000, false",
        "1.00000000000000000000, false",
        "1E-21, false",
        "1.0000000133514319E-10, false",
    })
    void aSideOfAPdfPageIsAPlainNumberToTheLimit(BigDecimal side, boolean possible) {
        Page wide = new Page(2, true, side, BigDecimal.ONE);
        Page high = new Page(2, true, BigDecimal.ONE, side);

        assertPossible(possible, MediaType.PDF, 2, List.of(page(1), wide));
        assertPossible(possible, MediaType.PDF, 2, List.of(page(1), high));
    }

    /** Max 7 days before the start of the attempt and one day after it, to the second. */
    @ParameterizedTest
    @CsvSource({
        "1970-01-24T00:00:00Z, true",
        "1970-01-23T23:59:59Z, false",
        "1970-02-01T00:00:00Z, true",
        "1970-02-01T00:00:01Z, false",
        "-1000000000-01-01T00:00:00Z, false",
        "+1000000000-12-31T23:59:59Z, false",
    })
    void theDateOfTheSignaturesFitsTheJob(String made, boolean possible) {
        assertTrue(possible == isPossibleWith(made));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1970-01-32T00:00:00Z", "1970-99-99T99:99:99Z", "", "TEST"})
    void aTextThatIsNoDateIsRefused(String made) {
        assertFalse(isPossibleWith(made));
    }

    private static boolean isPossibleWith(String made) {
        ScanReport report = new ScanReport(MediaType.PDF, 1, pages(1), false, made);
        return CHECK.isPossible(upload(MediaType.PDF, Optional.empty()), report, START);
    }

    private static void assertPossible(
            boolean possible, MediaType type, int count, List<Page> pages) {
        ScanReport report = new ScanReport(type, count, pages, false, MADE);

        assertTrue(possible == CHECK.isPossible(upload(type, Optional.empty()), report, START));
    }

    private static List<Page> pages(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(ScanCheckTest::page).toList();
    }

    private static Page page(int number) {
        return new Page(number, true, BigDecimal.ONE, BigDecimal.ONE);
    }

    private static Page picture(String width, String height) {
        return new Page(1, false, new BigDecimal(width), new BigDecimal(height));
    }

    private static UploadContentV1 upload(MediaType type, Optional<Integer> pageCount) {
        return new UploadContentV1(
                "TEST-file",
                type,
                1,
                Optional.empty(),
                Optional.empty(),
                ReadingState.READING,
                pageCount,
                pageCount.map(ScanCheckTest::pages),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
    }
}
