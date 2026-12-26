package docvault.service.period;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.VaultId;
import java.util.Arrays;

/**
 * A frozen copy with the same content under a new data key, for "lost or stolen" (docs/spec/01,
 * section 16.3). Only {@link #of} makes one. So nobody can give the DAO another content for a copy.
 */
public final class RelockedCopy {

    private static final Suite1 SUITE = new Suite1();

    private final FrozenFilingId id;
    private final byte[] before;
    private final byte[] after;

    private RelockedCopy(FrozenFilingId id, byte[] before, byte[] after) {
        this.id = id;
        this.before = before;
        this.after = after;
    }

    /**
     * Opens the stored copy and locks the same bytes again.
     *
     * @param stored the row as the DAO gave it
     */
    public static RelockedCopy of(
            VaultId vault, LockedRecord stored, KeyBytes oldKey, KeyBytes newKey)
            throws NotOpened {
        LockContext context =
                new LockContext.Content(
                        vault.value(),
                        FrozenFilingFormat.RECORD_TYPE,
                        stored.id(),
                        ContentPart.CONTENT,
                        stored.version());
        byte[] before = stored.lockedContent().clone();
        byte[] opened = SUITE.open(oldKey, before, context);
        try {
            byte[] after = SUITE.lock(newKey, opened, context);
            return new RelockedCopy(new FrozenFilingId(stored.id()), before, after);
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
    }

    public FrozenFilingId id() {
        return id;
    }

    /** The bytes that must still be in the row. */
    public byte[] before() {
        return before.clone();
    }

    public byte[] after() {
        return after.clone();
    }
}
