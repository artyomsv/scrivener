package docvault.service.period;

import docvault.service.vault.LockedRecord;

/** A return as it is stored, with the period that it belongs to. */
public record LockedFiling(PeriodId periodId, LockedRecord record) {}
