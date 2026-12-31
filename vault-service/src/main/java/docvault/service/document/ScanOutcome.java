package docvault.service.document;

import docvault.job.contract.EndCode;
import docvault.job.contract.FailureCode;
import docvault.job.contract.NormalEnd;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadContentV1.Statement;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * What the end of a {@code SCAN} makes of its upload (part 05, section 5). It stores nothing. Part
 * 05 also lists what the caller must do.
 *
 * <p>An empty answer: this end changes nothing of the upload. The job still gets its own end.
 */
final class ScanOutcome {

    private final ScanCheck check;
    private final int maxVaultPages;

    /**
     * @param maxVaultPages L16
     */
    ScanOutcome(ScanCheck check, int maxVaultPages) {
        this.check = check;
        this.maxVaultPages = maxVaultPages;
    }

    /**
     * The upload after a result: still in {@code READING}, because {@code OCR} follows, or failed.
     *
     * @param startedAt the start of the attempt that gave this result
     * @param otherPages the pages of all other uploads of the vault
     */
    Optional<UploadContentV1> ofReport(
            UploadContentV1 upload,
            UUID jobId,
            Instant startedAt,
            ScanReport report,
            long otherPages) {
        if (!isReading(upload, jobId)) {
            return Optional.empty();
        }
        // Not as a sum: a huge number would turn negative and count as an empty vault.
        if (otherPages + report.pageCount() >= maxVaultPages) {
            return ofFailure(upload, jobId, FailureCode.VAULT_FULL);
        }
        if (!check.isPossible(upload, report, startedAt)) {
            return ofFailure(upload, jobId, FailureCode.RESULT_INVALID);
        }
        return Optional.of(
                new UploadContentV1(
                        upload.name(),
                        upload.mediaType(),
                        upload.trueBytes(),
                        upload.sha256(),
                        upload.objectId(),
                        ReadingState.READING,
                        Optional.of(report.pageCount()),
                        Optional.of(report.pages()),
                        upload.problem(),
                        Optional.empty(),
                        report.statementFound() ? Optional.of(Statement.INVALID) : Optional.empty(),
                        upload.jobIds()));
    }

    /**
     * The upload after a job that has no more tries, or that was cancelled. What an earlier reading
     * found stays. Before the caller writes a BLOCKED upload, it calls {@link CopyMarks#moveFrom}
     * with the documents of the upload.
     *
     * @param jobId a job of this upload, also an old one: the file is the same, so its virus counts
     */
    static Optional<UploadContentV1> ofFailure(UploadContentV1 upload, UUID jobId, EndCode code) {
        if (code == NormalEnd.OK) {
            throw new IllegalArgumentException("This is not the last end of a job");
        }
        if (code == FailureCode.VIRUS_FOUND) {
            return canBeBlocked(upload) && upload.jobIds().contains(jobId)
                    ? Optional.of(ended(upload, ReadingState.BLOCKED, code))
                    : Optional.empty();
        }
        return isReading(upload, jobId)
                ? Optional.of(
                        ended(
                                upload,
                                code == FailureCode.FILE_DAMAGED
                                        ? ReadingState.BLOCKED
                                        : ReadingState.FAILED,
                                code))
                : Optional.empty();
    }

    private static UploadContentV1 ended(UploadContentV1 upload, ReadingState state, EndCode code) {
        return new UploadContentV1(
                upload.name(),
                upload.mediaType(),
                upload.trueBytes(),
                upload.sha256(),
                upload.objectId(),
                state,
                upload.pageCount(),
                upload.pages(),
                Optional.of(code.code()),
                Optional.empty(),
                upload.statement(),
                upload.jobIds());
    }

    /** Before the file is there, no job can have scanned it. */
    private static boolean canBeBlocked(UploadContentV1 upload) {
        return upload.readingState() != null;
    }

    /**
     * Not so for a job that ends late: the person has started a new one, or the reading is over.
     */
    private static boolean isReading(UploadContentV1 upload, UUID jobId) {
        return upload.readingState() != null && jobId != null;
    }
}
