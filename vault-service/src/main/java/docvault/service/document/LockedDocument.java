package docvault.service.document;

import docvault.service.vault.LockedRecord;
import java.time.Instant;

/**
 * A document as it is stored, with the upload that it belongs to.
 *
 * @param uploadedAt the time when the upload was announced
 * @param sharesUpload true when the upload has other documents too
 */
public record LockedDocument(
        UploadId uploadId, Instant uploadedAt, boolean sharesUpload, LockedRecord record) {}
