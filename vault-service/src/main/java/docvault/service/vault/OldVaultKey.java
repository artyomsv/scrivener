package docvault.service.vault;

/** The vault key of the epoch before, locked with the new one, while a key change runs. */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record OldVaultKey(int oldEpoch, int newEpoch, byte[] lockedKey) {}
