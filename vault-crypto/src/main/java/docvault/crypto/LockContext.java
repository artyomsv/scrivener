package docvault.crypto;

import java.time.Instant;
import java.util.UUID;

/**
 * What a locked value is bound to: one record for each row of part 01, section 4.3. Opening works
 * only with the same values. A caller cannot forget a field, because each record asks for all of
 * them. Record type, record ID and part are fields only where they can differ.
 */
public sealed interface LockContext {

    /**
     * The content of a record, locked with its data key.
     *
     * @param recordType the table without the schema
     */
    record Content(
            UUID vaultId, String recordType, UUID recordId, ContentPart part, int recordVersion)
            implements LockContext {}

    /** A data key, locked with the vault key. All fields but the epoch are those of the content. */
    record DataKey(
            UUID vaultId,
            String recordType,
            UUID recordId,
            ContentPart part,
            int recordVersion,
            int epoch)
            implements LockContext {}

    /** The old vault key during a key change, locked with the new one. */
    record OldVaultKey(UUID vaultId, int oldEpoch, int newEpoch) implements LockContext {}

    /** The result secret of a job, locked with the vault key. */
    record ResultSecret(UUID vaultId, UUID jobId, int epoch) implements LockContext {}

    /**
     * The copy of the vault key in a session row, locked with the session lock key.
     *
     * @param sub the user of the login
     * @param sid the session of the login
     */
    // holds content
    record Session(
            UUID vaultId, UUID sessionId, String sub, String sid, int epoch, Instant totalEndsAt)
            implements LockContext {

        /** Without the two names of the login. */
        @Override
        public String toString() {
            return "Session[" + vaultId + ", " + sessionId + ", epoch " + epoch + "]";
        }
    }
}
