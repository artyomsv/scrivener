package docvault.service.document;

import docvault.service.vault.LockedRecord;

/**
 * A document as the marks of the copies read it: only its upload and its locked content. What a
 * list shows of the upload costs a question more for each row, and here all documents are read.
 */
public record LockedPaper(UploadId uploadId, LockedRecord record) {}
