package docvault.service.document;

import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Can the result of a {@code SCAN} be true (part 05, section 5)? A hostile file can have taken over
 * the sandbox, so each rule of the sandbox is checked again.
 *
 * @param maxPages L12
 * @param maxPagePixels L47
 * @param maxSignatureAge L40
 */
record ScanCheck(int maxPages, long maxPagePixels, Duration maxSignatureAge) {

    /** 5,000 mm in points, and a little more, because PDFium keeps a size in 32 bits. */
    private static final BigDecimal MAX_POINTS = new BigDecimal("14173.24");

    /**
     * Enough for each page that a person can see. docproc also permits a side far below one point,
     * and such a number can have more digits: then a good result is refused. 1E-1000000000 would
     * fill the memory as a text.
     */
    private static final int MAX_DIGITS = 20;

    /** The day that docproc permits too (part 04, section 20.4). */
    private static final Duration AFTER_START = Duration.ofDays(1);

    /**
     * @param startedAt the start of the attempt that gave this result
     */
    boolean isPossible(UploadContentV1 upload, ScanReport report, Instant startedAt) {
        int count = report.pageCount();
        List<Integer> numbers = report.pages().stream().map(Page::page).toList();
        return count >= 1
                && count <= maxPages
                && numbers.equals(IntStream.rangeClosed(1, count).boxed().toList())
                && report.mediaType() == upload.mediaType()
                && upload.pageCount().orElse(count) == count
                && (report.mediaType() == MediaType.PDF
                        ? report.pages().stream().allMatch(ScanCheck::isPossiblePdfPage)
                        : isPossiblePicture(report))
                && isPossibleDate(report.signaturesAt(), startedAt);
    }

    private static boolean isPossiblePdfPage(Page page) {
        return isPossiblePdfSide(page.width()) && isPossiblePdfSide(page.height());
    }

    private static boolean isPossiblePdfSide(BigDecimal side) {
        return isPlainNumber(side) && side.compareTo(MAX_POINTS) <= 0;
    }

    private boolean isPossiblePicture(ScanReport report) {
        Page page = report.pages().getFirst();
        return report.pageCount() == 1
                && !page.textLayer()
                && !report.statementFound()
                && isPixels(page.width())
                && isPixels(page.height())
                && page.width().multiply(page.height()).compareTo(BigDecimal.valueOf(maxPagePixels))
                        <= 0;
    }

    private static boolean isPixels(BigDecimal side) {
        return isPlainNumber(side) && side.stripTrailingZeros().scale() <= 0;
    }

    private static boolean isPlainNumber(BigDecimal side) {
        return side.signum() > 0
                && side.precision() <= MAX_DIGITS
                && side.scale() <= MAX_DIGITS
                && side.scale() >= -MAX_DIGITS;
    }

    private boolean isPossibleDate(String text, Instant startedAt) {
        try {
            Instant made = Instant.parse(text);
            return !made.isBefore(startedAt.minus(maxSignatureAge))
                    && !made.isAfter(startedAt.plus(AFTER_START));
        } catch (DateTimeParseException noDate) {
            return false;
        }
    }
}
