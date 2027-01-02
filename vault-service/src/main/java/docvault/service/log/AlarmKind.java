package docvault.service.log;

import java.util.Locale;

/** The kinds of a security alarm (docs/spec/09, section 19.2). The log holds only this code. */
public enum AlarmKind {
    /** A vault cookie came with another "sub" or "sid". */
    SESSION_MISMATCH,

    /** The check value of the method list is wrong, or the locked content does not open. */
    METHOD_LIST_DAMAGED,

    /** The right cookie does not open the locked vault key in the row of its session. */
    SESSION_ROW_DAMAGED,

    /** A locked vault key of an older epoch is there, and no key change needs it. */
    OLD_KEY_LEFT,

    /**
     * A data key does not open with the vault key of its epoch, or this vault key is gone. Its
     * record cannot be opened, or the service could only just save it.
     */
    OLD_ROW_UNREADABLE,

    /** A key change cannot end, or it runs for more than 24 hours. The old vault key stays. */
    KEY_CHANGE_STOPPED,

    /** The vault in memory has another epoch than the database, and no key change runs. */
    VAULT_EPOCH_WRONG,

    /** A stored file does not open, or it has another size than its record says. */
    OBJECT_CHANGED,

    /**
     * An entry of the delete list names something that nobody has deleted. After a restore it would
     * delete it for ever.
     */
    FALSE_DELETE_ENTRY;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
