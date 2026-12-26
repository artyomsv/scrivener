package docvault.service.document;

import docvault.service.vault.LockedRecord;

/** One version of the values as it is stored, with the document that it belongs to. */
public record LockedValueSet(DocumentId documentId, LockedRecord record) {}
