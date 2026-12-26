package docvault.service.log;

import java.util.Locale;

/** The kinds of a security alarm (docs/spec/09, section 19.2). The log holds only this code. */
public enum AlarmKind {
    /** A vault cookie came with another "sub" or "sid". */
    SESSION_MISMATCH,

    /** The check value of the method list is wrong, or the locked content does not open. */
    METHOD_LIST_DAMAGED,

    /** The right cookie does not open the locked vault key in the row of its session. */
    SESSION_ROW_DAMAGED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
