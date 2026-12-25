package docvault.service.vault;

import java.util.UUID;

/**
 * A data key as the database holds it, locked with the vault key.
 *
 * @param id the row
 * @param epoch the vault key that opens it
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record LockedDataKey(UUID id, DataKeyName name, int epoch, byte[] lockedKey) {}
