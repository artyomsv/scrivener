package docvault.service.vault;

import java.util.UUID;

/**
 * One locked row with its locked data key, read in one statement (docs/spec/02, section 5). So the
 * key always belongs to this version, also while somebody else writes the next one.
 *
 * @param lockedKey null when the data key is lost. Only a record that a list shows can come like
 *     this: a label, a year, an upload or a document
 * @param keyEpoch the vault key that opens the data key
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record LockedRecord(
        UUID id, int version, byte[] lockedContent, byte[] lockedKey, int keyEpoch) {

    @Override
    public String toString() {
        return "LockedRecord[" + id + ", v" + version + "]";
    }
}
