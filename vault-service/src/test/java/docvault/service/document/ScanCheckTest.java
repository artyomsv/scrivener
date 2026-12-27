package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
    void aPictureHasOnePageAndNoText(MediaType type) {
        Page good = picture("1", "1");
        Page second = new Page(2, false, BigDecimal.ONE, BigDecimal.ONE);

        assertPossible(true, type, 1, List.of(good));
        assertPossible(false, type, 2, List.of(good, second));
        assertPossible(false, type, 1, pages(1));
        assertFalse(
                CHECK.isPossible(
                        upload(type, Optional.empty()),
                        new ScanReport(type, 1, List.of(good), true, MADE),
                        START));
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
    })
    void aPictureHasWholePixelsToTheLimit(String width, String height, boolean possible) {
        assertPossible(possible, MediaType.PNG, 1, List.of(picture(width, height)));
    }

    /** 14173.238 is what docproc still permits. */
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
    })
    void aSideOfAPdfPageIsAPlainNumberToTheLimit(BigDecimal side, boolean possible) {
        Page wide = new Page(2, true, side, BigDecimal.ONE);
        Page high = new Page(2, true, BigDecimal.ONE, side);

        assertPossible(possible, MediaType.PDF, 2, List.of(page(1), wide));
        assertPossible(possible, MediaType.PDF, 2, List.of(page(1), high));
    }

    /** Max 7 days before the start of the job and one day after it, and one day for the clocks. */
    @ParameterizedTest
    @CsvSource({
        "1970-01-23T00:00:00Z, true",
        "1970-01-22T23:59:59Z, false",
        "1970-02-02T00:00:00Z, true",
        "1970-02-02T00:00:01Z, false",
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
