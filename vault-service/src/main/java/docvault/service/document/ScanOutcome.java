package docvault.service.document;

import docvault.job.contract.FailureCode;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadContentV1.Statement;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** What the end of a {@code SCAN} makes of its upload (part 05, section 5). It stores nothing. */
final class ScanOutcome {

    private final int maxPages;
    private final int maxVaultPages;

    /**
     * @param maxPages L12
     * @param maxVaultPages L16
     */
    ScanOutcome(int maxPages, int maxVaultPages) {
        this.maxPages = maxPages;
        this.maxVaultPages = maxVaultPages;
    }

    /**
     * The upload after a result: still in {@code READING}, because {@code OCR} follows, or failed.
     *
     * @param otherPages the pages of all other uploads of the vault
     */
    UploadContentV1 ofReport(UploadContentV1 upload, ScanReport report, long otherPages) {
        requireReading(upload);
        if (!isPossible(upload, report)) {
            return ofFailure(upload, FailureCode.RESULT_INVALID);
        }
        if (otherPages + report.pageCount() > maxVaultPages) {
            return ofFailure(upload, FailureCode.VAULT_FULL);
        }
        return new UploadContentV1(
                upload.name(),
                upload.mediaType(),
                upload.trueBytes(),
                upload.sha256(),
                upload.objectId(),
                ReadingState.READING,
                Optional.of(report.pageCount()),
                Optional.of(report.pages()),
                Optional.empty(),
                Optional.empty(),
                report.statementFound() ? Optional.of(Statement.FOUND) : Optional.empty(),
                upload.jobIds());
    }

    /** The upload after a job that has no more tries. What an earlier reading found stays. */
    static UploadContentV1 ofFailure(UploadContentV1 upload, FailureCode code) {
        requireReading(upload);
        return new UploadContentV1(
                upload.name(),
                upload.mediaType(),
                upload.trueBytes(),
                upload.sha256(),
                upload.objectId(),
                code == FailureCode.VIRUS_FOUND ? ReadingState.BLOCKED : ReadingState.FAILED,
                upload.pageCount(),
                upload.pages(),
                Optional.of(code.code()),
                upload.unreadablePages(),
                upload.statement(),
                upload.jobIds());
    }

    /** The original never changes, so its type and its number of pages do not change either. */
    private boolean isPossible(UploadContentV1 upload, ScanReport report) {
        int count = report.pageCount();
        List<Integer> numbers = report.pages().stream().map(Page::page).toList();
        return count >= 1
                && count <= maxPages
                && (count == 1 || report.mediaType() == MediaType.PDF)
                && numbers.equals(IntStream.rangeClosed(1, count).boxed().toList())
                && report.mediaType() == upload.mediaType()
                && upload.pageCount().orElse(count) == count;
    }

    /** A blocked upload never gets another state, also not by an old job that ends late. */
    private static void requireReading(UploadContentV1 upload) {
        if (upload.readingState() != ReadingState.READING) {
            throw new IllegalStateException("The upload is not in READING");
        }
    }
}
