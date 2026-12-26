package docvault.service.period;

import docvault.service.vault.LockedRecord;
import java.time.Instant;

/** A frozen copy as it is stored, with the return that it belongs to. */
public record LockedFrozenFiling(FilingId filingId, Instant createdAt, LockedRecord record) {}
