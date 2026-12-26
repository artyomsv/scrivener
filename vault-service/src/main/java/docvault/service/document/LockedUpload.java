package docvault.service.document;

import docvault.service.vault.LockedRecord;
import java.time.Instant;

/** An upload as it is stored, with the time of its announcement. */
public record LockedUpload(Instant createdAt, LockedRecord record) {}
