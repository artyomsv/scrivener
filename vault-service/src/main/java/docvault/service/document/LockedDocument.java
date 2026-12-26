package docvault.service.document;

import docvault.service.vault.LockedRecord;

/** A document as it is stored, with the upload that it belongs to. */
public record LockedDocument(UploadId uploadId, LockedRecord record) {}
